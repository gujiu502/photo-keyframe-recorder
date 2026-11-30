package com.eva.recorderapp

import android.media.MediaMetadataRetriever
import android.net.Uri
import androidx.test.platform.app.InstrumentationRegistry
import com.eva.cloud.PrivateGitHub
import com.eva.cloud.sha256
import com.eva.database.*
import com.eva.database.entity.RecordingSessionEntity
import com.eva.transcription.FinalCaption
import com.eva.transcription.LocalLectureInterpreter
import java.io.*
import java.net.*
import java.security.MessageDigest
import java.util.UUID
import java.util.zip.ZipFile
import kotlin.concurrent.thread
import kotlinx.coroutines.*
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test

class PrivateLectureFixtureTest {
    @Test fun synthetic125MinuteBackupMockUploadAndRestore() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val fixture = File(context.filesDir, "pkr-fixtures/synthetic-lecture-125min.m4a")
        assertTrue("Place the generated synthetic fixture in the isolated evaluator", fixture.isFile)
        fun duration(file: File) = MediaMetadataRetriever().use { it.setDataSource(file.absolutePath); it.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)!!.toLong() }
        assertTrue(kotlin.math.abs(duration(fixture) - 7_500_000) < 1500)
        assertTrue(fixture.length() in 80_000_000..180_000_000)
        val db = RecorderDataBase.createInMemoryDatabase(context); val sessions = SessionStore(context, db)
        val id = UUID.randomUUID().toString()
        val zip = File.createTempFile("pkr-backup-test", ".zip", context.cacheDir)
        val restored = File.createTempFile("pkr-restored-test", ".m4a", context.cacheDir)
        try {
            db.sessionDao().insertSession(RecordingSessionEntity(id, 1, status="COMPLETE", audioPath=fixture.absolutePath, recordingId=42, positionMs=7_500_000, mimeType="audio/mp4", exportUri=Uri.fromFile(fixture).toString(), courseName="SYNTHETIC ONLY"))
            LectureExporter(context, sessions).exportStream(zip.outputStream(), Uri.fromFile(fixture), 42, id, "SYNTHETIC ONLY")
            val zipHash = sha256 { zip.inputStream() }; val sourceHash = sha256 { fixture.inputStream() }
            var received = 0L; val digest = MessageDigest.getInstance("SHA-256")
            val client = PrivateGitHub("fixture/private-backup", "synthetic-no-real-token") { url ->
                object : HttpURLConnection(url) {
                    override fun connect() {}; override fun disconnect() {}; override fun usingProxy() = false
                    override fun getOutputStream(): OutputStream = object : OutputStream() {
                        override fun write(b: Int) { digest.update(b.toByte()); received++ }
                        override fun write(b: ByteArray, off: Int, len: Int) { digest.update(b, off, len); received += len }
                    }
                    override fun getResponseCode() = 201
                    override fun getInputStream(): InputStream = JSONObject().put("state", "uploaded").put("size", received)
                        .put("digest", "sha256:" + digest.digest().joinToString("") { "%02x".format(it) }).toString().byteInputStream()
                }
            }
            val before = System.nanoTime(); val asset = client.upload(42, "synthetic-lecture.zip", zip) { true }; val uploadMs = (System.nanoTime() - before) / 1_000_000
            assertEquals(zip.length(), received)
            assertTrue(PrivateGitHub.matchesBackupAsset(asset.getString("state"), asset.getLong("size"), zip.length(), asset.getString("digest"), "sha256:$zipHash"))
            ZipFile(zip).use { archive ->
                val manifest = JSONObject(archive.getInputStream(archive.getEntry("manifest.json")).bufferedReader().readText())
                assertEquals(id, manifest.getString("sessionId")); assertEquals(7_500_000L, manifest.getLong("durationMs")); assertNotNull(archive.getEntry("timeline.json"))
                archive.getInputStream(archive.getEntry(manifest.getString("audioPath"))).use { source -> restored.outputStream().use { source.copyTo(it) } }
            }
            assertEquals(sourceHash, sha256 { restored.inputStream() }); assertEquals(fixture.length(), restored.length()); assertEquals(duration(fixture), duration(restored))
            println("125-MIN synthetic audio=${fixture.length()} bytes ZIP=${zip.length()} bytes mock-upload=$received bytes ${uploadMs}ms; SHA and restored media duration=${duration(restored)}ms match")
        } finally { db.close(); zip.delete(); restored.delete() }
    }
    @Test fun localModelHttpEndToEndWithSyntheticCaption() = runBlocking {
        val server = ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")); server.soTimeout = 6000
        val result = CompletableDeferred<String>()
        val worker = thread(name="local-model-fixture", isDaemon=true) {
            try { server.accept().use { socket ->
                socket.soTimeout = 6000
                val input = BufferedInputStream(socket.getInputStream())
                fun line(): String { val out = ByteArrayOutputStream(); while (true) { val c = input.read(); if (c < 0 || c == 10) break; if (c != 13) out.write(c) }; return out.toString("UTF-8") }
                check(line().startsWith("POST /v1/chat/completions ")); var size = 0
                while(true) { val header=line(); if (header.isEmpty()) break; check(!header.startsWith("Authorization:", true)); if(header.startsWith("Content-Length:",true)) size=header.substringAfter(':').trim().toInt() }
                check(size in 1..8192); val content=ByteArray(size); DataInputStream(input).readFully(content)
                result.complete(content.toString(Charsets.UTF_8))
                val reply="{\"choices\":[{\"message\":{\"content\":\"AI 模擬：力與加速度的關係\"}}]}".toByteArray(Charsets.UTF_8)
                socket.getOutputStream().apply { write("HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nContent-Length: ${reply.size}\r\nConnection: close\r\n\r\n".toByteArray()); write(reply); flush() }
            } } catch(e: Exception) { result.completeExceptionally(e) } finally { server.close() }
        }
        try {
            val endpoint = "http://127.0.0.1:${server.localPort}/v1/chat/completions"
            val provider = LocalLectureInterpreter(endpoint, "fixture-model")
            val answer = withContext(Dispatchers.IO) { provider.explain(listOf(FinalCaption(1000, 2500, "牛頓第二定律 F=ma"))) }
            assertTrue(answer.contains("AI 模擬"))
            val request = withTimeout(6000) { result.await() }
            assertTrue(request.contains("牛頓第二定律")); assertTrue(request.contains("fixture-model"))
            assertFalse(LocalLectureInterpreter.isAllowed("https://example.com:443/v1/chat/completions")); assertFalse(LocalLectureInterpreter.isAllowed("http://192.168.1.5:8080/v1/chat/completions"))
            println("Local interpreter HTTP mock completed using loopback and synthetic finalized caption only")
        } finally { server.close(); worker.join(1000) }
    }
}
