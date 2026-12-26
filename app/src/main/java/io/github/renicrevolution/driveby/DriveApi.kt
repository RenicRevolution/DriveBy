package io.github.renicrevolution.driveby

import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Headers
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

internal const val DRIVE_SCOPE = "https://www.googleapis.com/auth/drive.file"
private const val FOLDER_MIME = "application/vnd.google-apps.folder"
private const val BINARY_MIME = "application/octet-stream"
private const val FILE_FIELDS = "id,name,mimeType,size,md5Checksum,parents"
private const val CHUNK_BYTES = 1024 * 1024
private val Json = "application/json; charset=utf-8".toMediaType()
private val EmptyBody = byteArrayOf().toRequestBody()

internal data class DriveAccount(val id: String, val email: String?, val name: String?)
internal data class DriveFile(
    val id: String,
    val name: String,
    val mimeType: String,
    val size: Long?,
    val md5: String?,
    val parentIds: List<String>,
) {
    val isFolder: Boolean get() = mimeType == FOLDER_MIME
}

internal class DriveHttpException(val status: Int, val reason: String?) : IOException("Drive HTTP $status")
internal class DriveVerificationException : IOException("Drive could not confirm the uploaded copy")
internal class DriveProtocolException : IOException("Unexpected Drive response")

internal class DriveApi(
    private val apiOrigin: HttpUrl = "https://www.googleapis.com/".toHttpUrl(),
    private val client: OkHttpClient = OkHttpClient.Builder()
        .followRedirects(false)
        .followSslRedirects(false)
        .retryOnConnectionFailure(false)
        .callTimeout(90, TimeUnit.SECONDS)
        .build(),
) {
    private data class Reply(val code: Int, val headers: Headers, val body: String) {
        fun json(): JSONObject = try {
            JSONObject(body)
        } catch (_: JSONException) {
            throw DriveProtocolException()
        }

        fun checked(): Reply {
            if (code in 200..299) return this
            val reason = try {
                json().optJSONObject("error")?.optJSONArray("errors")?.optJSONObject(0)
                    ?.optString("reason")
            } catch (_: DriveProtocolException) {
                null
            }
            throw DriveHttpException(code, reason)
        }
    }

    suspend fun account(token: String): DriveAccount {
        val user = send(request(token, url("drive/v3/about", "fields" to "user(permissionId,emailAddress,displayName)")).build())
            .checked().json().optJSONObject("user") ?: throw DriveProtocolException()
        return DriveAccount(user.required("permissionId"), user.textOrNull("emailAddress"), user.textOrNull("displayName"))
    }

    suspend fun home(token: String): DriveFile {
        val folders = list(token,
            "'root' in parents and trashed = false and mimeType = '$FOLDER_MIME' " +
                "and appProperties has { key='drivebyRole' and value='home' }")
        return folders.minByOrNull { it.id } ?: createFolder(token, "root", "DriveBy", home = true)
    }

    suspend fun children(token: String, folderId: String): List<DriveFile> {
        require(folderId.matches(Regex("[A-Za-z0-9_-]+")))
        return list(token, "'$folderId' in parents and trashed = false")
    }

    private suspend fun list(token: String, filter: String): List<DriveFile> {
        val files = mutableListOf<DriveFile>()
        val seen = mutableSetOf<String>()
        var page: String? = null
        do {
            val u = url("drive/v3/files",
                "q" to filter, "fields" to "nextPageToken,files($FILE_FIELDS)",
                "pageSize" to "100", "orderBy" to "folder,name_natural")
                .newBuilder().apply { if (page != null) addQueryParameter("pageToken", page) }.build()
            val body = send(request(token, u).build()).checked().json()
            val entries = body.optJSONArray("files") ?: JSONArray()
            repeat(entries.length()) { files += parseFile(entries.getJSONObject(it)) }
            page = body.textOrNull("nextPageToken")
            if (page != null && !seen.add(page)) throw DriveProtocolException()
        } while (page != null)
        return files.distinctBy { it.id }
    }

    suspend fun createFolder(token: String, parent: String, name: String, home: Boolean = false): DriveFile {
        val meta = JSONObject().put("name", name).put("mimeType", FOLDER_MIME)
            .put("parents", JSONArray().put(parent))
        if (home) meta.put("appProperties", JSONObject().put("drivebyRole", "home"))
        val u = url("drive/v3/files", "fields" to FILE_FIELDS)
        return parseFile(send(request(token, u).post(meta.toString().toRequestBody(Json)).build()).checked().json())
    }

    suspend fun generateId(token: String): String {
        val u = url("drive/v3/files/generateIds", "count" to "1", "space" to "drive", "type" to "files")
        return send(request(token, u).build()).checked().json().optJSONArray("ids")?.optString(0)
            ?.takeIf { it.isNotBlank() } ?: throw DriveProtocolException()
    }

    /**
     * Uses only files.create with a Drive-generated ID. A retry can confirm an earlier copy
     * with the same ID, including when Drive committed the file before the response was lost.
     */
    suspend fun upload(
        token: String,
        remoteId: String,
        folderId: String,
        source: Entry,
        file: File,
        md5: String,
        progress: (Long) -> Unit,
    ): DriveFile {
        val size = file.length()
        val mime = source.type.takeUnless { it.contains('*') || it.startsWith("application/vnd.google-apps.") }
            ?.toMediaTypeOrNull() ?: BINARY_MIME.toMediaType()
        val metadata = JSONObject().put("id", remoteId).put("name", source.name)
            .put("mimeType", mime.toString()).put("parents", JSONArray().put(folderId))
        try {
            val created = if (size == 0L) {
                val u = url("upload/drive/v3/files", "uploadType" to "multipart", "fields" to FILE_FIELDS)
                val body = MultipartBody.Builder().setType("multipart/related".toMediaType())
                    .addPart(metadata.toString().toRequestBody(Json))
                    .addPart(byteArrayOf().toRequestBody(mime))
                    .build()
                parseFile(send(request(token, u).post(body).build()).checked().json())
            } else {
                uploadInChunks(token, metadata, file, mime, progress)
            }
            return verify(created, remoteId, folderId, size, md5)
        } catch (failure: IOException) {
            if (failure is DriveHttpException && failure.status in 400..499 &&
                failure.status !in listOf(408, 409, 410, 429)
            ) throw failure
            val existing = find(token, remoteId) ?: throw failure
            return verify(existing, remoteId, folderId, size, md5)
        }
    }

    private suspend fun find(token: String, id: String): DriveFile? {
        val u = url("drive/v3/files").newBuilder().addPathSegment(id)
            .addQueryParameter("fields", FILE_FIELDS).build()
        val reply = send(request(token, u).build())
        return if (reply.code == 404) null else parseFile(reply.checked().json())
    }

    private suspend fun uploadInChunks(
        token: String,
        metadata: JSONObject,
        file: File,
        mime: MediaType,
        progress: (Long) -> Unit,
    ): DriveFile {
        val size = file.length()
        val u = url("upload/drive/v3/files", "uploadType" to "resumable", "fields" to FILE_FIELDS)
        val initiation = send(request(token, u)
            .header("X-Upload-Content-Type", mime.toString())
            .header("X-Upload-Content-Length", size.toString())
            .post(metadata.toString().toRequestBody(Json)).build()).checked()
        // Never send a bearer token to an arbitrary Location supplied by a server.
        val session = initiation.headers["Location"]?.let(u::resolve)?.takeIf { candidate ->
            (candidate.scheme == apiOrigin.scheme && candidate.host == apiOrigin.host &&
                candidate.port == apiOrigin.port ||
                apiOrigin.host == "www.googleapis.com" && candidate.isHttps && candidate.port == 443 &&
                candidate.host in listOf("content.googleapis.com", "drive.googleapis.com")) &&
                candidate.encodedPath == "/upload/drive/v3/files" &&
                !candidate.queryParameter("upload_id").isNullOrBlank()
        } ?: throw DriveProtocolException()

        val buffer = ByteArray(CHUNK_BYTES)
        RandomAccessFile(file, "r").use { input ->
            var offset = 0L
            var stalled = 0
            while (offset < size) {
                val end = minOf(offset + buffer.size, size)
                val count = (end - offset).toInt()
                input.seek(offset)
                input.readFully(buffer, 0, count)
                val put = request(token, session).header("Content-Range", "bytes $offset-${end - 1}/$size")
                    .put(buffer.toRequestBody(mime, 0, count)).build()
                val reply = sendChunk(put, token, session, size)
                if (reply.code != 308) return parseFile(reply.checked().json())

                val range = reply.headers["Range"]
                val acknowledged = if (range == null) 0L else
                    Regex("bytes=0-(\\d+)").matchEntire(range)?.groupValues?.get(1)?.toLongOrNull()
                        ?.takeIf { it in 0 until end }?.plus(1) ?: throw DriveProtocolException()
                if (acknowledged < offset) throw DriveProtocolException()
                if (acknowledged == offset) {
                    if (++stalled == 3) throw DriveProtocolException()
                    delay(400L * stalled)
                } else {
                    stalled = 0
                    offset = acknowledged
                    progress(offset)
                }
            }
        }
        throw DriveVerificationException()
    }

    private suspend fun sendChunk(put: Request, token: String, session: HttpUrl, size: Long): Reply {
        val attempted = try {
            send(put)
        } catch (_: IOException) {
            null
        }
        if (attempted != null && attempted.code !in 500..599 && attempted.code !in listOf(408, 429)) return attempted
        delay(600)
        // A timeout can happen after Drive accepted the chunk. Ask what it received before resending.
        return send(request(token, session).header("Content-Range", "bytes */$size").put(EmptyBody).build())
    }

    private fun verify(file: DriveFile, id: String, folderId: String, size: Long, md5: String): DriveFile {
        if (file.id != id || file.size != size || folderId !in file.parentIds ||
            file.md5?.equals(md5, ignoreCase = true) == false
        ) throw DriveVerificationException()
        return file
    }

    private fun parseFile(entry: JSONObject) = DriveFile(
        entry.required("id"), entry.required("name"), entry.required("mimeType"),
        entry.textOrNull("size")?.toLongOrNull(), entry.textOrNull("md5Checksum"),
        entry.optJSONArray("parents")?.let { parents ->
            List(parents.length()) { parents.getString(it) }
        }.orEmpty(),
    )

    private fun JSONObject.required(key: String): String = textOrNull(key) ?: throw DriveProtocolException()
    private fun JSONObject.textOrNull(key: String): String? =
        if (isNull(key)) null else optString(key).takeIf { it.isNotBlank() }

    private fun url(path: String, vararg parameters: Pair<String, String>): HttpUrl =
        checkNotNull(apiOrigin.resolve(path)).newBuilder().apply {
            parameters.forEach { (key, value) -> addQueryParameter(key, value) }
        }.build()

    private fun request(token: String, url: HttpUrl): Request.Builder =
        Request.Builder().url(url).header("Authorization", "Bearer $token")

    private suspend fun send(request: Request): Reply = suspendCancellableCoroutine { continuation ->
        val call = client.newCall(request)
        continuation.invokeOnCancellation { call.cancel() }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) = continuation.resumeWithException(e)
            override fun onResponse(call: Call, response: Response) {
                try {
                    val reply = response.use { Reply(it.code, it.headers, it.body?.string().orEmpty()) }
                    continuation.resume(reply)
                } catch (failure: IOException) {
                    continuation.resumeWithException(failure)
                }
            }
        })
    }
}
