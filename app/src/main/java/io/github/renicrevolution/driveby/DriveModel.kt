package io.github.renicrevolution.driveby

import android.accounts.Account
import android.app.Application
import android.app.PendingIntent
import android.content.Intent
import android.net.Uri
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.security.MessageDigest

internal enum class UploadStage { Waiting, Preparing, Uploading, Complete, Stopped, Failed }

internal data class UploadItem(
    val source: Entry,
    val stage: UploadStage = UploadStage.Waiting,
    val remoteId: String? = null,
    val contentMd5: String? = null,
    val size: Long? = source.size,
    val bytesSent: Long = 0,
    val error: Int? = null,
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
    val destination: List<DriveFile> = emptyList(),
    val error: Int? = null,
    val consent: PendingIntent? = null,
    val batch: UploadBatch? = null,
) {
    val busy: Boolean get() = connecting || loading
}

private class SourceReadException : IOException()
private class SourceChangedException : IOException()

internal class DriveModel(application: Application) : AndroidViewModel(application) {
    private val authorization = Identity.getAuthorizationClient(application)
    private val api = DriveApi()
    private val mutableState = MutableStateFlow(DriveState())
    val state = mutableState.asStateFlow()
    private var token: String? = null
    private var transfer: Job? = null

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
        if (state.value.busy || state.value.batch != null) return
        token = null
        mutableState.value = DriveState()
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

    private fun loadFolder(path: suspend (String) -> List<DriveFile>) {
        val grant = token ?: return
        if (state.value.busy) return
        mutableState.update { it.copy(loading = true, error = null) }
        viewModelScope.launch {
            try {
                val folderPath = path(grant)
                val files = api.children(grant, folderPath.last().id)
                mutableState.update {
                    it.copy(path = folderPath, files = files, destination = it.destination.ifEmpty { folderPath })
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

    fun retry() {
        val current = state.value
        val batch = current.batch ?: return
        if (!current.connected || current.busy || batch.running ||
            batch.items.all { it.stage == UploadStage.Complete }
        ) return
        mutableState.update {
            it.copy(batch = batch.copy(items = batch.items.map { item ->
                if (item.stage == UploadStage.Complete) item
                else item.copy(stage = UploadStage.Waiting, bytesSent = 0, error = null)
            }))
        }
        runBatch()
    }

    fun stop() {
        transfer?.cancel()
    }

    fun dismissBatch() {
        mutableState.update { if (it.batch?.running == true) it else it.copy(batch = null) }
    }

    private fun runBatch() {
        val grant = token ?: return
        val batch = state.value.batch ?: return
        mutableState.update { it.copy(batch = batch.copy(running = true)) }
        transfer = viewModelScope.launch {
            try {
                for ((index, upload) in batch.items.withIndex()) {
                    if (upload.stage == UploadStage.Complete) continue
                    changeItem(index) { it.copy(stage = UploadStage.Preparing) }
                    try {
                        withContext(Dispatchers.IO) { uploadOne(grant, batch, index, upload) }
                        changeItem(index) { it.copy(stage = UploadStage.Complete, bytesSent = it.size ?: 0) }
                    } catch (failure: Exception) {
                        if (failure is CancellationException) throw failure
                        changeItem(index) { it.copy(stage = UploadStage.Failed, error = messageFor(failure)) }
                        if (expireIfNeeded(grant, failure)) break
                    }
                }
            } finally {
                mutableState.update { current ->
                    current.copy(batch = current.batch?.let { currentBatch ->
                        currentBatch.copy(running = false, items = currentBatch.items.map {
                            when (it.stage) {
                                UploadStage.Waiting, UploadStage.Preparing, UploadStage.Uploading ->
                                    it.copy(stage = UploadStage.Stopped)
                                else -> it
                            }
                        })
                    })
                }
                if (token == grant && state.value.path.lastOrNull()?.id == batch.destination.last().id) refresh()
            }
        }
    }

    private suspend fun uploadOne(grant: String, batch: UploadBatch, index: Int, upload: UploadItem) {
        val file = try {
            UploadStaging.newFile(getApplication<Application>().cacheDir)
        } catch (_: IOException) {
            throw SourceReadException()
        }
        try {
            val md5 = stageSource(upload.source, file)
            if (upload.contentMd5 != null && upload.contentMd5 != md5) throw SourceChangedException()
            val id = upload.remoteId ?: api.generateId(grant)
            changeItem(index) {
                it.copy(stage = UploadStage.Uploading, size = file.length(), remoteId = id, contentMd5 = md5)
            }
            api.upload(grant, id, batch.destination.last().id, upload.source, file, md5) { bytes ->
                changeItem(index) { it.copy(bytesSent = bytes) }
            }
        } finally {
            file.delete()
        }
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
