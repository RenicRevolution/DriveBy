package io.github.renicrevolution.driveby

import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

class DriveApiTest {
    @get:Rule val temporary = TemporaryFolder()
    private lateinit var server: MockWebServer
    private lateinit var api: DriveApi

    @Before fun startServer() {
        server = MockWebServer()
        server.start()
        api = DriveApi(server.url("/"))
    }

    @After fun stopServer() {
        server.shutdown()
    }

    @Test fun findsOrCreatesOnlyTheAppHomeFolder() = runBlocking {
        server.enqueue(json("""{"files":[]}"""))
        server.enqueue(json("""{"id":"home","name":"DriveBy","mimeType":"application/vnd.google-apps.folder"}"""))
        assertEquals("home", api.home("test-token").id)
        val list = request()
        assertTrue(list.requestUrl?.queryParameter("q").orEmpty().contains("'root' in parents"))
        assertTrue(list.requestUrl?.queryParameter("q").orEmpty().contains("drivebyRole"))
        val creation = request()
        assertEquals("POST", creation.method)
        val body = JSONObject(creation.body.readUtf8())
        assertEquals("DriveBy", body.getString("name"))
        assertEquals("root", body.getJSONArray("parents").getString(0))
        assertEquals("home", body.getJSONObject("appProperties").getString("drivebyRole"))
    }

    @Test fun exposesTheNextPageWithoutFetchingItEarly() = runBlocking {
        server.enqueue(json("""{"nextPageToken":"page+2","files":[{"id":"one","name":"One","mimeType":"application/pdf"}]}"""))
        server.enqueue(json("""{"files":[{"id":"two","name":"Two","mimeType":"image/jpeg","size":"200"}]}"""))
        val first = api.childrenPage("test-token", "folder")
        assertEquals(listOf("one"), first.files.map { it.id })
        assertEquals(1, server.requestCount)
        assertEquals(listOf("two"), api.childrenPage("test-token", "folder", first.next).files.map { it.id })
        assertEquals("'folder' in parents and trashed = false", request().requestUrl?.queryParameter("q"))
        assertEquals("page+2", request().requestUrl?.queryParameter("pageToken"))
    }

    @Test fun sendsChunksAndUsesTheServersConfirmedOffsetAfterTimeout() = runBlocking {
        val first = 1024 * 1024
        val file = content(first + 128)
        session()
        server.enqueue(MockResponse().setResponseCode(503))
        server.enqueue(MockResponse().setResponseCode(308).setHeader("Range", "bytes=0-${first - 1}"))
        server.enqueue(uploaded(file))
        val offsets = mutableListOf<Long>()
        assertEquals("generated", send(file) { offsets += it }.id)
        val start = request()
        assertEquals("resumable", start.requestUrl?.queryParameter("uploadType"))
        assertEquals("generated", JSONObject(start.body.readUtf8()).getString("id"))
        assertEquals(file.length().toString(), start.getHeader("X-Upload-Content-Length"))
        assertEquals("bytes 0-${first - 1}/${file.length()}", request().getHeader("Content-Range"))
        assertEquals("bytes */${file.length()}", request().getHeader("Content-Range"))
        val last = request()
        assertEquals("bytes $first-${file.length() - 1}/${file.length()}", last.getHeader("Content-Range"))
        assertEquals(128L, last.bodySize)
        assertEquals(listOf(first.toLong()), offsets)
    }

    @Test fun aRetryWithTheSameIdConfirmsTheExistingFile() = runBlocking {
        val file = content(512)
        server.enqueue(MockResponse().setResponseCode(409))
        server.enqueue(uploaded(file))
        assertEquals("generated", send(file).id)
        val attempt = request()
        assertEquals("POST", attempt.method)
        assertEquals("generated", JSONObject(attempt.body.readUtf8()).getString("id"))
        val check = request()
        assertEquals("/drive/v3/files/generated", check.requestUrl?.encodedPath)
        assertEquals("GET", check.method)
        assertEquals(2, server.requestCount)
    }

    @Test fun refusesUploadRedirectsOutsideGoogleApis() = runBlocking {
        val file = content(8)
        server.enqueue(MockResponse().setHeader("Location", "https://example.com/upload/drive/v3/files?upload_id=other"))
        server.enqueue(MockResponse().setResponseCode(404))
        assertTrue(runCatching { send(file) }.exceptionOrNull() is DriveProtocolException)
        assertEquals("POST", request().method)
        assertEquals("GET", request().method)
        assertEquals(2, server.requestCount)
    }

    @Test fun verifiesChecksumAndDestinationBeforeReportingSuccess() = runBlocking {
        val file = content(8)
        session()
        server.enqueue(uploaded(file, parent = "wrong"))
        server.enqueue(uploaded(file, parent = "wrong"))
        assertTrue(runCatching { send(file) }.exceptionOrNull() is DriveVerificationException)
        request()
        request()
        assertEquals("GET", request().method)
    }

    @Test fun createsEmptyFilesWithMultipartUpload() = runBlocking {
        val file = content(0)
        server.enqueue(uploaded(file))
        assertEquals(0L, send(file).size)
        val upload = request()
        assertEquals("multipart", upload.requestUrl?.queryParameter("uploadType"))
        assertTrue(upload.getHeader("Content-Type").orEmpty().startsWith("multipart/related"))
        assertNull(upload.getHeader("Content-Range"))
    }

    @Test fun reportsExpiredAuthorizationWithoutRetrying() = runBlocking {
        val file = content(32)
        server.enqueue(MockResponse().setResponseCode(401))
        val failure = runCatching { send(file) }.exceptionOrNull() as DriveHttpException
        assertEquals(401, failure.status)
        assertEquals(1, server.requestCount)
        assertFalse(failure.message.orEmpty().contains("test-token"))
    }

    @Test fun restoresUploadSessionAndUsesServerOffset() = runBlocking {
        val chunk = 1024 * 1024
        val file = content(chunk + 16)
        val session = server.url("/upload/drive/v3/files?upload_id=previous")
        server.enqueue(MockResponse().setResponseCode(308).setHeader("Range", "bytes=0-${chunk - 1}"))
        server.enqueue(uploaded(file))
        val item = Entry("content://sample", "A.pdf", file.length(), "application/pdf")
        val progress = mutableListOf<Long>()
        api.upload("test-token", "generated", "home", item, file, checksum(file),
            previousSession = session.toString()) { progress += it }
        assertEquals("bytes */${file.length()}", request().getHeader("Content-Range"))
        val remainder = request()
        assertEquals(16L, remainder.bodySize)
        assertEquals(listOf(chunk.toLong()), progress)
    }

    @Test fun resumesAnOfflineDownloadUsingRangeAndVerifiesTheFullCopy() = runBlocking {
        val complete = content(9)
        val expected = complete.readBytes()
        val partial = temporary.newFile().apply { writeBytes(expected.copyOfRange(0, 4)) }
        val item = DriveFile("generated", "A.pdf", "application/pdf", 9, checksum(complete), listOf("home"))
        server.enqueue(MockResponse().setResponseCode(206).setHeader("Content-Range", "bytes 4-8/9")
            .setBody(okio.Buffer().write(expected.copyOfRange(4, 9))))
        api.download("test-token", item, partial)
        assertEquals("bytes=4-", request().getHeader("Range"))
        assertTrue(expected.contentEquals(partial.readBytes()))
    }

    @Test fun replacesPartialBytesWhenServerIgnoresRange() = runBlocking {
        val complete = content(9)
        val expected = complete.readBytes()
        val partial = temporary.newFile().apply { writeBytes(byteArrayOf(100)) }
        val item = DriveFile("generated", "A.pdf", "application/pdf", 9, checksum(complete), listOf("home"))
        server.enqueue(MockResponse().setBody(okio.Buffer().write(expected)))
        api.download("test-token", item, partial)
        assertEquals("bytes=1-", request().getHeader("Range"))
        assertTrue(expected.contentEquals(partial.readBytes()))
    }

    private suspend fun send(file: File, progress: (Long) -> Unit = {}) = api.upload(
        "test-token", "generated", "home", Entry("content://sample", "A.pdf", file.length(), "application/pdf"),
        file, checksum(file), progress = progress,
    )

    private fun content(size: Int) = temporary.newFile().apply {
        writeBytes(ByteArray(size) { (it % 131).toByte() })
    }

    private fun checksum(file: File) =
        MessageDigest.getInstance("MD5").digest(file.readBytes()).joinToString("") { "%02x".format(it) }

    private fun uploaded(file: File, parent: String = "home") = json(
        """{"id":"generated","name":"A.pdf","mimeType":"application/pdf","size":"${file.length()}","md5Checksum":"${checksum(file)}","parents":["$parent"]}"""
    )

    private fun session() {
        val location = server.url("/upload/drive/v3/files?uploadType=resumable&upload_id=sample-session")
        server.enqueue(MockResponse().setHeader("Location", location))
    }

    private fun json(text: String) = MockResponse().setHeader("Content-Type", "application/json").setBody(text)

    private fun request(): RecordedRequest =
        checkNotNull(server.takeRequest(2, TimeUnit.SECONDS)).also {
            assertEquals("Bearer test-token", it.getHeader("Authorization"))
        }
}
