package io.github.renicrevolution.driveby

import android.accounts.Account
import android.app.Application
import android.app.PendingIntent
import android.content.Intent
import android.net.Uri
import android.os.SystemClock
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.AuthorizationResult
import com.google.android.gms.auth.api.identity.ClearTokenRequest
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.ApiException
import com.google.android.gms.common.api.CommonStatusCodes
import com.google.android.gms.common.api.Scope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlin.random.Random
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.security.MessageDigest

internal enum class UploadStage { Waiting, Network, Preparing, Uploading, Retrying, Complete, Stopped, Failed, Cancelled }

internal data class UploadItem(
    val source: Entry,
    val stage: UploadStage = UploadStage.Waiting,
    val remoteId: String? = null,
    val contentMd5: String? = null,
    val size: Long? = source.size,
    val bytesSent: Long = 0,
    val error: Int? = null,
    val session: String? = null,
    val retries: Int = 0,
    val priority: Int = 0,
    val transferId: String = java.util.UUID.randomUUID().toString(),
)

internal data class UploadBatch(
    val destination: List<DriveFile>,
    val items: List<UploadItem>,
    val running: Boolean = false,
)

internal data class DriveState(
    val account: DriveAccount? = null,
    val connected: Boolean = false,
    val connecting: Boolean = false,
    val loading: Boolean = false,
    val path: List<DriveFile> = emptyList(),
    val files: List<DriveFile> = emptyList(),
    val nextPage: String? = null,
    val destination: List<DriveFile> = emptyList(),
    val error: Int? = null,
    val consent: PendingIntent? = null,
    val batch: UploadBatch? = null,
    val offline: List<OfflineCopy> = emptyList(),
    val transferHistory: List<TransferReceipt> = emptyList(),
    val downloads: List<DriveFile> = emptyList(),
    val pendingDownloads: List<PendingDownload> = emptyList(),
    val offlineError: Int? = null,
    val restoring: Boolean = true,
    val parallelism: Int = 3,
    val workers: Int = 0,
    val offlineLimitGb: Int = 4,
    val autoRetry: Boolean = true,
    val adaptive: Boolean = true,
    val uploadSpeed: Long = 0,
    val downloadSpeed: Long = 0,
) {
    val busy: Boolean get() = connecting || loading || restoring
    val transferring: Boolean get() = batch?.running == true || downloads.isNotEmpty()
}

private class SourceReadException : IOException()
private class SourceChangedException : IOException()
private class QueueStorageException : IOException()

internal class DriveModel(application: Application) : AndroidViewModel(application) {
    private val authorization = Identity.getAuthorizationClient(application)
    private val api = DriveApi()
    private val settings = application.getSharedPreferences("transfer_settings", 0)
    private val maximum = settings.getInt("parallelism", 3).coerceIn(1, 5)
    private val mutableState = MutableStateFlow(DriveState(parallelism = maximum, adaptive = settings.getBoolean("adaptive", true),
        offlineLimitGb = settings.getInt("offline_limit_gb", 4), autoRetry = settings.getBoolean("auto_retry", true)))
    private val pool = TransferPool(maximum)
    private val policy = TransferPolicy(application)
    private var rateLimitedUntil = 0L

    fun setOfflineLimit(gigabytes: Int) {
        settings.edit().putInt("offline_limit_gb", gigabytes).apply()
        mutableState.update { it.copy(offlineLimitGb = gigabytes) }
    }

    fun toggleAutoRetry() {
        val value = !state.value.autoRetry
        settings.edit().putBoolean("auto_retry", value).apply()
        mutableState.update { it.copy(autoRetry = value) }
    }

    fun toggleAdaptive() {
        val enabled = !state.value.adaptive
        settings.edit().putBoolean("adaptive", enabled).apply()
        mutableState.update { it.copy(adaptive = enabled) }
        if (!enabled) pool.resize(state.value.parallelism)
    }

    private suspend fun monitorTransfers() {
        state.map { it.transferring }.distinctUntilChanged().collectLatest { running ->
            if (!running) {
                mutableState.update { it.copy(uploadSpeed = 0, downloadSpeed = 0) }
                return@collectLatest
            }
            var previous = policy.sample()
            var adjusted = previous.time - 20_000
            var checkpoint = previous.time
            while (true) {
                delay(2_000)
                val current = policy.sample()
                val up = speed(previous.sent, current.sent, current.time - previous.time)
                val down = speed(previous.received, current.received, current.time - previous.time)
                mutableState.update { it.copy(uploadSpeed = up, downloadSpeed = down) }
                if (state.value.adaptive && (current.time - adjusted >= 20_000 ||
                        current.constrained || current.time < rateLimitedUntil)) {
                    pool.resize(adaptiveLimit(state.value.parallelism, current, up + down,
                        current.time < rateLimitedUntil))
                    adjusted = current.time
                }
                val batch = state.value.batch
                if (batch?.running == true && current.time - checkpoint >= 12_000) {
                    saveBatch(batch)
                    checkpoint = current.time
                }
                previous = current
            }
        }
    }

    fun setParallelism(value: Int) {
        val limit = value.coerceIn(1, 5)
        settings.edit().putInt("parallelism", limit).apply()
        pool.resize(limit)
        mutableState.update { it.copy(parallelism = limit) }
    }

    private suspend fun <T> inTransferSlot(work: suspend () -> T): T {
        try {
            return pool.run {
                mutableState.update { it.copy(workers = pool.active) }
                work()
            }
        } finally {
            mutableState.update { it.copy(workers = pool.active) }
        }
    }
    val state = mutableState.asStateFlow()
    private var token: String? = null
    private var transfer: Job? = null
    private val uploadJobs = mutableMapOf<Int, Job>()
    private val downloadJobs = mutableMapOf<String, Job>()
    private val journal = TransferJournal(application)
    private val journalLock = Mutex()
    private val offlineStorage = OfflineStorage(File(application.filesDir, "offline"))

    init {
        viewModelScope.launch { monitorTransfers() }
        viewModelScope.launch {
            val (restored, copies, history) = withContext(Dispatchers.IO) {
                offlineStorage.cleanPending()
                Triple(runCatching { journal.read() }, offlineStorage.list(),
                    runCatching { journal.history() }.getOrDefault(emptyList()))
            }
            val pendingDownloads = runCatching { journal.downloads() }.getOrDefault(emptyList())
                .filterNot { pending ->
                    if (copies.none { it.id == pending.id }) false
                    else {
                        runCatching { journal.removeDownload(pending) }
                        true
                    }
                }
            val queue = restored.getOrNull()
            mutableState.update {
                it.copy(account = queue?.account, batch = queue?.batch, offline = copies, transferHistory = history, pendingDownloads = pendingDownloads, restoring = false,
                    error = if (restored.isFailure) R.string.queue_storage_failed else null)
            }
        }
    }

    private fun startService(): Boolean {
        val app = getApplication<Application>()
        return try {
            ContextCompat.startForegroundService(app, Intent(app, TransferService::class.java))
            true
        } catch (_: IllegalStateException) {
            false
        } catch (_: SecurityException) {
            false
        }
    }

    fun stopDownload(id: String) { downloadJobs[id]?.cancel() }

    fun stopAllTransfers() {
        stop()
        downloadJobs.values.toList().forEach { it.cancel() }
    }

    fun forgetDownload(download: PendingDownload) {
        if (download.id in downloadJobs) return
        viewModelScope.launch {
            try {
                journal.removeDownload(download)
                mutableState.update { it.copy(pendingDownloads = it.pendingDownloads - download) }
            } catch (_: android.database.SQLException) {
                mutableState.update { it.copy(offlineError = R.string.queue_storage_failed) }
            }
        }
    }

    fun saveOffline(file: DriveFile) {
        val grant = token ?: return
        val current = state.value
        val account = current.account ?: return
        if (file.isFolder || file.size == null || current.restoring || file.id in downloadJobs ||
            current.offline.any { it.id == file.id }) return
        val projected = current.offline.sumOf { it.file.length() } +
            current.downloads.sumOf { it.size ?: 0 } + file.size
        if (projected > current.offlineLimitGb * 1_000_000_000L) {
            mutableState.update { it.copy(offlineError = R.string.offline_quota) }
            return
        }
        if (!startService()) {
            mutableState.update { it.copy(offlineError = R.string.transfer_start_failed) }
            return
        }
        val pending = PendingDownload(account.id, file.id, file.name, file.mimeType, file.size, file.md5)
        mutableState.update { it.copy(downloads = it.downloads + file, offlineError = null) }
        val job = viewModelScope.launch(start = kotlinx.coroutines.CoroutineStart.LAZY) {
            try {
                journal.enqueueDownload(pending)
                mutableState.update { it.copy(pendingDownloads = it.pendingDownloads.filterNot { old ->
                    old.accountId == pending.accountId && old.id == pending.id
                } + pending) }
                val copy = inTransferSlot {
                    while (!policy.sample().online) delay(2_000)
                    if (token != grant) throw DriveHttpException(401, null)
                    withContext(Dispatchers.IO) {
                        offlineStorage.save(file) { target ->
                            withContext(Dispatchers.Main) {
                                retryNetwork(grant, onRetry = {}) {
                                    withContext(Dispatchers.IO) { api.download(grant, file, target) }
                                }
                            }
                        }
                    }
                }
                mutableState.update { it.copy(offline = listOf(copy) + it.offline.filterNot { saved -> saved.id == copy.id },
                    pendingDownloads = it.pendingDownloads - pending) }
                journal.removeDownload(pending)
            } catch (failure: Exception) {
                if (failure is CancellationException) throw failure
                expireIfNeeded(grant, failure)
                mutableState.update { it.copy(offlineError = messageFor(failure)) }
            } finally {
                downloadJobs.remove(file.id)
                mutableState.update { it.copy(downloads = it.downloads.filterNot { job -> job.id == file.id }) }
            }
        }
        downloadJobs[file.id] = job
        job.start()
    }

    fun removeOffline(copy: OfflineCopy) {
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) { offlineStorage.remove(copy) }
                mutableState.update { it.copy(offline = it.offline.filterNot { saved -> saved == copy }) }
            } catch (_: IOException) {
                mutableState.update { it.copy(offlineError = R.string.offline_remove_failed) }
            }
        }
    }


    fun connect() {
        val current = state.value
        if (current.busy || current.connected || current.batch?.running == true) return
        val request = AuthorizationRequest.builder().setRequestedScopes(listOf(Scope(DRIVE_SCOPE)))
            .setOptOutIncludingGrantedScopes(true)
            .apply { current.account?.email?.let { setAccount(Account(it, "com.google")) } }
            .build()
        mutableState.update { it.copy(connecting = true, error = null) }
        viewModelScope.launch {
            try {
                handleConsent(authorization.authorize(request).await())
            } catch (failure: Exception) {
                if (failure is CancellationException) throw failure
                authError(failure)
            }
        }
    }

    fun consumeConsent() = mutableState.update { it.copy(consent = null) }

    fun consentResult(data: Intent?) {
        if (data == null) {
            mutableState.update { it.copy(connecting = false, consent = null) }
            return
        }
        viewModelScope.launch {
            try {
                handleConsent(authorization.getAuthorizationResultFromIntent(data))
            } catch (failure: Exception) {
                if (failure is CancellationException) throw failure
                authError(failure)
            }
        }
    }

    private suspend fun handleConsent(result: AuthorizationResult) {
        if (result.hasResolution()) {
            val pending = result.pendingIntent ?: throw DriveProtocolException()
            mutableState.update { it.copy(consent = pending) }
            return
        }
        val grant = result.accessToken
        if (grant.isNullOrBlank() || DRIVE_SCOPE !in result.grantedScopes) {
            mutableState.update { it.copy(connecting = false, error = R.string.drive_scope_missing) }
            return
        }
        val account = try {
            api.account(grant)
        } catch (failure: DriveHttpException) {
            if (failure.status == 401) clearCachedToken(grant)
            throw failure
        }
        if (state.value.account?.id?.let { it != account.id } == true) {
            mutableState.update { it.copy(connecting = false, error = R.string.drive_wrong_account) }
            return
        }
        token = grant
        mutableState.update { it.copy(account = account, connected = true, connecting = false, error = null) }
        refresh()
    }

    private fun authError(failure: Exception) {
        val message = when (failure) {
            is ApiException -> when (failure.statusCode) {
                CommonStatusCodes.DEVELOPER_ERROR -> R.string.drive_auth_config
                CommonStatusCodes.CANCELED, 12501 -> null
                else -> R.string.drive_auth_failed
            }
            else -> messageFor(failure)
        }
        mutableState.update { it.copy(connecting = false, consent = null, error = message) }
    }

    fun consentLaunchFailed() = mutableState.update {
        it.copy(connecting = false, consent = null, error = R.string.drive_auth_failed)
    }

    fun disconnect() {
        if (state.value.busy || state.value.batch != null || state.value.transferring) return
        token = null
        mutableState.value = DriveState(offline = state.value.offline, transferHistory = state.value.transferHistory,
            pendingDownloads = state.value.pendingDownloads, restoring = false,
            parallelism = state.value.parallelism, adaptive = state.value.adaptive,
            offlineLimitGb = state.value.offlineLimitGb, autoRetry = state.value.autoRetry)
    }

    fun refresh() = loadFolder { grant ->
        state.value.path.ifEmpty { listOf(api.home(grant)) }
    }

    fun open(folder: DriveFile) = loadFolder { state.value.path + folder }

    fun up() {
        if (state.value.path.size > 1) loadFolder { state.value.path.dropLast(1) }
    }

    fun createFolder(name: String) {
        val current = state.value.path
        if (current.isEmpty() || name.isBlank()) return
        loadFolder { grant ->
            api.createFolder(grant, current.last().id, name.trim())
            current
        }
    }

    fun chooseCurrentFolder() {
        if (state.value.path.isNotEmpty() && !state.value.busy) {
            mutableState.update { it.copy(destination = it.path) }
        }
    }

    fun loadMore() {
        val cursor = state.value.nextPage ?: return
        loadFolder(cursor) { state.value.path }
    }

    private fun loadFolder(cursor: String? = null, path: suspend (String) -> List<DriveFile>) {
        val grant = token ?: return
        if (state.value.busy) return
        mutableState.update { it.copy(loading = true, error = null) }
        viewModelScope.launch {
            try {
                val folderPath = path(grant)
                val page = api.childrenPage(grant, folderPath.last().id, cursor)
                if (cursor != null && page.next == cursor) throw DriveProtocolException()
                mutableState.update {
                    val files = if (cursor == null) page.files else (it.files + page.files).distinctBy(DriveFile::id)
                    it.copy(path = folderPath, files = files, nextPage = page.next,
                        destination = it.destination.ifEmpty { folderPath })
                }
            } catch (failure: Exception) {
                if (failure is CancellationException) throw failure
                expireIfNeeded(grant, failure)
                mutableState.update { it.copy(error = messageFor(failure)) }
            } finally {
                mutableState.update { it.copy(loading = false) }
            }
        }
    }

    fun start(sources: List<Entry>): Boolean {
        val current = state.value
        if (!current.connected || current.busy || current.batch != null ||
            current.destination.isEmpty() || sources.isEmpty()
        ) return false
        val batch = UploadBatch(current.destination, sources.map { UploadItem(it) })
        mutableState.update { it.copy(batch = batch) }
        runBatch()
        return true
    }

    fun retry(only: Int? = null) {
        val current = state.value
        val batch = current.batch ?: return
        if (!current.connected || current.busy || batch.running ||
            batch.items.all { it.stage in listOf(UploadStage.Complete, UploadStage.Cancelled) }
        ) return
        mutableState.update {
            it.copy(batch = batch.copy(items = batch.items.mapIndexed { index, item ->
                if ((only != null && index != only) || item.stage in listOf(UploadStage.Complete, UploadStage.Cancelled)) item
                else item.copy(stage = UploadStage.Waiting, error = null)
            }))
        }
        runBatch(only)
    }

    fun changePriority(index: Int) {
        val batch = state.value.batch ?: return
        if (batch.running) return
        changeItem(index) { it.copy(priority = (it.priority + 1) % 3) }
        viewModelScope.launch { saveBatch(state.value.batch) }
    }

    fun pauseOne(index: Int) {
        val job = uploadJobs[index] ?: return
        changeItem(index) { it.copy(stage = UploadStage.Stopped) }
        job.cancel()
    }

    fun cancelUploads(index: Int? = null) {
        val batch = state.value.batch ?: return
        val cancelled = batch.copy(items = batch.items.mapIndexed { i, item ->
            if ((index == null || i == index) && item.stage != UploadStage.Complete) {
                item.copy(stage = UploadStage.Cancelled, session = null)
            } else item
        })
        mutableState.update { it.copy(batch = cancelled) }
        viewModelScope.launch { saveBatch(cancelled) }
        if (index != null) uploadJobs[index]?.cancel() else stop()
    }

    fun stop() {
        transfer?.cancel()
    }

    fun dismissBatch() {
        val batch = state.value.batch ?: return
        if (batch.running || state.value.busy ||
            batch.items.any { it.stage !in listOf(UploadStage.Complete, UploadStage.Cancelled) }
        ) return
        mutableState.update { it.copy(restoring = true) }
        viewModelScope.launch {
            try {
                val history = journalLock.withLock { journal.archive(batch) }
                mutableState.update { it.copy(batch = null, transferHistory = history) }
            } catch (failure: Exception) {
                if (failure is CancellationException) throw failure
                mutableState.update { it.copy(error = R.string.queue_storage_failed) }
            } finally {
                mutableState.update { it.copy(restoring = false) }
            }
        }
    }

    private suspend fun saveBatch(batch: UploadBatch?): Boolean {
        val account = state.value.account ?: return false
        return try {
            journalLock.withLock { journal.write(account, batch) }
            true
        } catch (failure: Exception) {
            if (failure is CancellationException) throw failure
            mutableState.update { it.copy(error = R.string.queue_storage_failed) }
            false
        }
    }

    private fun runBatch(only: Int? = null) {
        val grant = token ?: return
        val batch = state.value.batch ?: return
        if (!startService()) {
            mutableState.update { it.copy(error = R.string.transfer_start_failed) }
            viewModelScope.launch { saveBatch(state.value.batch) }
            return
        }
        mutableState.update { it.copy(batch = batch.copy(running = true)) }
        transfer = viewModelScope.launch {
            try {
                if (!saveBatch(state.value.batch)) return@launch
                coroutineScope {
                    for ((index, upload) in batch.items.withIndex().sortedByDescending { it.value.priority }) {
                        if ((only != null && index != only) ||
                            upload.stage in listOf(UploadStage.Complete, UploadStage.Cancelled)
                        ) continue
                        val job = launch(start = kotlinx.coroutines.CoroutineStart.LAZY) {
                            inTransferSlot {
                                if (token != grant) return@inTransferSlot
                                changeItem(index) { it.copy(stage = UploadStage.Preparing) }
                                try {
                                    uploadWithRetry(grant, batch, index)
                                    changeItem(index) { it.copy(stage = UploadStage.Complete, bytesSent = it.size ?: 0, session = null) }
                                    saveBatch(state.value.batch)
                                } catch (failure: Exception) {
                                    if (failure is CancellationException) throw failure
                                    changeItem(index) { it.copy(stage = UploadStage.Failed, error = messageFor(failure)) }
                                    expireIfNeeded(grant, failure)
                                }
                            }
                        }
                        uploadJobs[index] = job
                        job.start()
                    }
                }
            } finally {
                uploadJobs.clear()
                mutableState.update { current ->
                    current.copy(batch = current.batch?.let { currentBatch ->
                        currentBatch.copy(running = false, items = currentBatch.items.map {
                            when (it.stage) {
                                UploadStage.Waiting, UploadStage.Network, UploadStage.Preparing, UploadStage.Uploading, UploadStage.Retrying ->
                                    it.copy(stage = UploadStage.Stopped)
                                else -> it
                            }
                        })
                    })
                }
                withContext(NonCancellable) { saveBatch(state.value.batch) }
                if (token == grant && state.value.path.lastOrNull()?.id == batch.destination.last().id) refresh()
            }
        }
    }

    private suspend fun uploadWithRetry(grant: String, batch: UploadBatch, index: Int) {
        val item = checkNotNull(state.value.batch).items[index]
        waitForNetwork(grant, index)
        withContext(Dispatchers.IO) {
            val file = try {
                UploadStaging.newFile(getApplication<Application>().cacheDir)
            } catch (_: IOException) {
                throw SourceReadException()
            }
            try {
                val md5 = stageSource(item.source, file)
                if (item.contentMd5 != null && item.contentMd5 != md5) throw SourceChangedException()
                withContext(Dispatchers.Main) {
                    retryNetwork(grant, onRetry = {
                        changeItem(index) { it.copy(stage = UploadStage.Retrying, retries = it.retries + 1) }
                        if (!saveBatch(state.value.batch)) throw QueueStorageException()
                    }) {
                        waitForNetwork(grant, index)
                        val current = checkNotNull(state.value.batch).items[index]
                        withContext(Dispatchers.IO) { uploadOne(grant, batch, index, current, file, md5) }
                    }
                }
            } finally {
                file.delete()
            }
        }
    }

    private suspend fun waitForNetwork(grant: String, index: Int) {
        while (token == grant && !policy.sample().online) {
            changeItem(index) { it.copy(stage = UploadStage.Network) }
            delay(2_000)
        }
        if (token != grant) throw DriveHttpException(401, null)
        changeItem(index) { it.copy(stage = UploadStage.Preparing) }
    }

    private suspend fun retryNetwork(grant: String, onRetry: suspend () -> Unit, action: suspend () -> Unit) {
        repeat(4) { attempt ->
            try {
                action()
                return
            } catch (failure: IOException) {
                val transient = when (failure) {
                    is DriveHttpException -> failure.status in 500..599 || failure.status == 408 || failure.rateLimited
                    is SourceReadException, is SourceChangedException, is QueueStorageException,
                    is DriveProtocolException, is DriveVerificationException -> false
                    else -> true
                }
                val serverDelay = (failure as? DriveHttpException)?.retryAfterMs ?: 0
                if (failure is DriveHttpException && failure.rateLimited) {
                    rateLimitedUntil = SystemClock.elapsedRealtime() + maxOf(30_000L, serverDelay)
                    if (state.value.adaptive) pool.resize(1)
                }
                if (!transient || attempt == 3 || token != grant || !state.value.autoRetry) throw failure
                onRetry()
                delay(maxOf(serverDelay, (1_000L shl attempt) + Random.nextLong(500L)))
            }
        }
    }

    private suspend fun uploadOne(
        grant: String,
        batch: UploadBatch,
        index: Int,
        upload: UploadItem,
        file: File,
        md5: String,
    ) {
        val id = upload.remoteId ?: api.generateId(grant)
        withContext(Dispatchers.Main) {
            if (token != grant) throw DriveHttpException(401, null)
            changeItem(index) {
                it.copy(stage = UploadStage.Uploading, size = file.length(), remoteId = id, contentMd5 = md5)
            }
            if (!saveBatch(state.value.batch)) throw QueueStorageException()
        }
        api.upload(grant, id, batch.destination.last().id, upload.source, file, md5,
            previousSession = upload.session,
            saveSession = { session ->
                withContext(Dispatchers.Main) {
                    changeItem(index) { it.copy(session = session, bytesSent = 0) }
                    if (!saveBatch(state.value.batch)) throw QueueStorageException()
                }
            }
        ) { bytes -> changeItem(index) { item ->
            if (item.stage == UploadStage.Uploading) item.copy(bytesSent = bytes) else item
        } }
    }

    private suspend fun stageSource(source: Entry, file: File): String {
        val md5 = MessageDigest.getInstance("MD5")
        val buffer = ByteArray(DEFAULT_BUFFER_SIZE * 4)
        try {
            val resolver = getApplication<Application>().contentResolver
            val uri = Uri.parse(source.uri)
            val input = resolver.openInputStream(uri) ?: throw SourceReadException()
            input.use {
                file.outputStream().use { destination ->
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val count = input.read(buffer)
                        if (count < 0) break
                        destination.write(buffer, 0, count)
                        md5.update(buffer, 0, count)
                    }
                }
            }
        } catch (_: IOException) {
            throw SourceReadException()
        } catch (_: SecurityException) {
            throw SourceReadException()
        }
        return md5.digest().joinToString("") { "%02x".format(it) }
    }

    private fun changeItem(index: Int, transform: (UploadItem) -> UploadItem) {
        mutableState.update { current ->
            val batch = current.batch ?: return@update current
            val items = batch.items.toMutableList()
            items[index] = transform(items[index])
            current.copy(batch = batch.copy(items = items))
        }
    }

    private suspend fun expireIfNeeded(grant: String, failure: Exception): Boolean {
        if (failure !is DriveHttpException || failure.status != 401) return false
        if (token == grant) {
            token = null
            mutableState.update { it.copy(connected = false, connecting = true, error = R.string.drive_reconnect) }
            try {
                clearCachedToken(grant)
            } finally {
                mutableState.update { it.copy(connecting = false) }
            }
        }
        return true
    }

    private suspend fun clearCachedToken(grant: String) {
        try {
            authorization.clearToken(ClearTokenRequest.builder().setToken(grant).build()).await()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            // Reconnection is still available if Play Services cannot clear its cache.
        }
    }

    private fun messageFor(failure: Exception): Int = when (failure) {
        is QueueStorageException -> R.string.queue_storage_failed
        is SourceReadException -> R.string.drive_source_failed
        is SourceChangedException -> R.string.drive_source_changed
        is DriveVerificationException -> R.string.drive_verify_failed
        is DriveProtocolException -> R.string.drive_response_failed
        is DriveHttpException -> when {
            failure.status == 401 -> R.string.drive_reconnect
            failure.reason == "storageQuotaExceeded" -> R.string.drive_quota
            failure.reason in listOf("accessNotConfigured", "serviceDisabled") -> R.string.drive_api_disabled
            failure.status == 403 -> R.string.drive_denied
            failure.status == 404 || failure.status == 410 -> R.string.drive_unavailable
            else -> R.string.drive_network
        }
        else -> R.string.drive_network
    }
}

private object UploadStaging {
    private var initialized = false

    @Synchronized
    fun newFile(cache: File): File {
        val folder = File(cache, "driveby-uploads")
        if (!initialized) {
            folder.listFiles()?.filter { it.name.startsWith("driveby-upload-") && it.isFile }
                ?.forEach(File::delete)
            initialized = true
        }
        if (!folder.isDirectory && !folder.mkdir()) throw IOException("Could not create staging directory")
        return File.createTempFile("driveby-upload-", ".tmp", folder)
    }
}
