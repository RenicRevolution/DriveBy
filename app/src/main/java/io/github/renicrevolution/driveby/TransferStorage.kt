package io.github.renicrevolution.driveby

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Transaction
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException

internal data class SavedQueue(val account: DriveAccount, val batch: UploadBatch)

@Entity(tableName = "transfer_queue")
internal data class QueueSnapshot(@PrimaryKey val slot: Int = 0, val payload: String)

@Entity(tableName = "transfer_history")
internal data class TransferReceipt(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val destination: String,
    val uploaded: Int,
    val cancelled: Int,
    val finishedAt: Long,
)

@Entity(tableName = "download_queue", primaryKeys = ["accountId", "id"])
internal data class PendingDownload(
    val accountId: String,
    val id: String,
    val name: String,
    val type: String,
    val size: Long,
    val md5: String?,
) {
    fun remote() = DriveFile(id, name, type, size, md5, emptyList())
}

@Dao
internal interface QueueDao {
    @Query("SELECT payload FROM transfer_queue WHERE slot = 0")
    suspend fun read(): String?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun write(snapshot: QueueSnapshot)

    @Query("DELETE FROM transfer_queue WHERE slot = 0")
    suspend fun clear()

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun enqueueDownload(download: PendingDownload)

    @Query("SELECT * FROM download_queue")
    suspend fun pendingDownloads(): List<PendingDownload>

    @Query("DELETE FROM download_queue WHERE accountId = :account AND id = :id")
    suspend fun removeDownload(account: String, id: String)

    @Insert
    suspend fun saveReceipt(receipt: TransferReceipt)

    @Query("SELECT * FROM transfer_history ORDER BY id DESC LIMIT 30")
    suspend fun recent(): List<TransferReceipt>

    @Query("DELETE FROM transfer_history WHERE id NOT IN (SELECT id FROM transfer_history ORDER BY id DESC LIMIT 30)")
    suspend fun trimHistory()

    @Transaction
    suspend fun archive(receipt: TransferReceipt) {
        saveReceipt(receipt)
        clear()
        trimHistory()
    }
}

@Database(entities = [QueueSnapshot::class, TransferReceipt::class, PendingDownload::class], version = 1, exportSchema = false)
internal abstract class TransferDatabase : RoomDatabase() {
    abstract fun queue(): QueueDao
}

internal class TransferJournal(context: Context) {
    private val sessions = SessionEncryption()
    private val storage = Room.databaseBuilder(context, TransferDatabase::class.java, "driveby-transfers.db")
        .build().queue()

    suspend fun read(): SavedQueue? {
        val json = JSONObject(storage.read() ?: return null)
        val account = DriveAccount(json.getString("account"), json.optString("email").ifBlank { null }, null)
        val path = json.getJSONArray("path").objects().map {
            DriveFile(it.getString("id"), it.getString("name"), "application/vnd.google-apps.folder",
                null, null, emptyList())
        }
        require(path.isNotEmpty())
        val items = json.getJSONArray("items").objects().map {
            val size = it.optLong("size", -1).takeIf { n -> n >= 0 }
            val source = Entry(it.getString("uri"), it.getString("name"), size, it.getString("type"))
            UploadItem(source,
                when {
                    it.optBoolean("complete") -> UploadStage.Complete
                    it.optBoolean("cancelled") -> UploadStage.Cancelled
                    else -> UploadStage.Stopped
                },
                remoteId = it.optString("id").ifBlank { null },
                contentMd5 = it.optString("md5").ifBlank { null },
                session = it.optString("session").takeIf(String::isNotBlank)?.let(sessions::decrypt),
                transferId = it.getString("transferId"),
                bytesSent = it.optLong("bytes"), retries = it.optInt("retries"), priority = it.optInt("priority"))
        }
        return SavedQueue(account, UploadBatch(path, items))
    }

    suspend fun write(account: DriveAccount, batch: UploadBatch?) = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
        if (batch == null) {
            storage.clear()
            return@withContext
        }
        val json = JSONObject().put("account", account.id).put("email", account.email)
            .put("path", JSONArray(batch.destination.map { JSONObject().put("id", it.id).put("name", it.name) }))
            .put("items", JSONArray(batch.items.map {
                JSONObject().put("uri", it.source.uri).put("name", it.source.name)
                    .put("type", it.source.type).put("size", it.size)
                    .put("id", it.remoteId).put("md5", it.contentMd5)
                    .put("complete", it.stage == UploadStage.Complete)
                    .put("cancelled", it.stage == UploadStage.Cancelled)
                    .put("session", it.session?.let(sessions::encrypt)).put("bytes", it.bytesSent)
                    .put("transferId", it.transferId)
                    .put("retries", it.retries).put("priority", it.priority)
            }))
        storage.write(QueueSnapshot(payload = json.toString()))
    }

    suspend fun history() = storage.recent()
    suspend fun downloads() = storage.pendingDownloads()
    suspend fun enqueueDownload(download: PendingDownload) = storage.enqueueDownload(download)
    suspend fun removeDownload(download: PendingDownload) = storage.removeDownload(download.accountId, download.id)

    suspend fun archive(batch: UploadBatch): List<TransferReceipt> {
        storage.archive(TransferReceipt(
            destination = batch.destination.joinToString(" / ") { it.name },
            uploaded = batch.items.count { it.stage == UploadStage.Complete },
            cancelled = batch.items.count { it.stage == UploadStage.Cancelled },
            finishedAt = System.currentTimeMillis()
        ))
        return history()
    }

    private fun JSONArray.objects() = List(length()) { getJSONObject(it) }
}

private class SessionEncryption {
    private val key by lazy {
        val alias = "driveby-transfer-sessions"
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(alias, null) as? SecretKey) ?: KeyGenerator.getInstance(
            KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore"
        ).run {
            init(KeyGenParameterSpec.Builder(alias,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .build())
            generateKey()
        }
    }

    fun encrypt(value: String): String {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key)
        return Base64.encodeToString(cipher.iv, Base64.NO_WRAP) + "." +
            Base64.encodeToString(cipher.doFinal(value.encodeToByteArray()), Base64.NO_WRAP)
    }

    fun decrypt(value: String): String? = runCatching {
        val (iv, payload) = value.split('.', limit = 2)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, Base64.decode(iv, Base64.NO_WRAP)))
        cipher.doFinal(Base64.decode(payload, Base64.NO_WRAP)).decodeToString()
    }.getOrNull()
}

internal data class OfflineCopy(val id: String, val name: String, val type: String, val file: File)

internal class OfflineStorage(private val root: File) {
    fun list(): List<OfflineCopy> = root.listFiles().orEmpty()
        .filter { it.isDirectory && !it.name.startsWith(".") }
        .mapNotNull { folder ->
            runCatching {
                val json = JSONObject(folder.resolve("info.json").readText())
                val file = folder.resolve("content")
                if (!file.isFile) return@runCatching null
                OfflineCopy(json.getString("id"), json.getString("name"), json.getString("type"), file)
            }.getOrNull()
        }.sortedByDescending { it.file.lastModified() }

    fun cleanPending() {
        val cutoff = System.currentTimeMillis() - 7 * 24 * 60 * 60 * 1000L
        root.listFiles().orEmpty().filter {
            it.name.startsWith(".pending-") && it.lastModified() < cutoff
        }.forEach { it.deleteRecursively() }
    }

    suspend fun save(remote: DriveFile, download: suspend (File) -> Unit): OfflineCopy {
        if (!root.isDirectory && !root.mkdirs()) throw IOException("Offline directory unavailable")
        val id = java.util.UUID.randomUUID().toString()
        val partialId = remote.md5?.let {
            java.util.UUID.nameUUIDFromBytes("${remote.id}:${remote.size}:$it".encodeToByteArray()).toString()
        } ?: id
        val stage = root.resolve(".pending-$partialId")
        if (!stage.isDirectory && !stage.mkdir()) throw IOException("Could not stage offline copy")
        try {
            download(stage.resolve("content"))
            stage.resolve("info.json").writeText(
                JSONObject().put("id", remote.id).put("name", remote.name).put("type", remote.mimeType).toString()
            )
            val saved = root.resolve(id)
            if (!stage.renameTo(saved)) throw IOException("Could not publish offline copy")
            return OfflineCopy(remote.id, remote.name, remote.mimeType, saved.resolve("content"))
        } finally {
            if (remote.md5 == null) stage.deleteRecursively()
            else stage.setLastModified(System.currentTimeMillis())
        }
    }

    fun remove(copy: OfflineCopy) {
        // Remove only the local payload. Metadata can then be cleaned up without affecting Drive.
        if (!copy.file.delete() && copy.file.exists()) throw IOException("Could not remove offline copy")
        copy.file.parentFile?.deleteRecursively()
    }
}
