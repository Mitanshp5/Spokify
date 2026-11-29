package com.mitansh.sidea.data.youtube

import com.mitansh.sidea.playback.sabr.SabrStreamEngine
import com.mitansh.sidea.playback.sabr.SabrStreamSpec
import com.mitansh.sidea.playback.sabr.UmpReader
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.schabi.newpipe.extractor.ServiceList
import org.junit.Assume.assumeTrue
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.TimeUnit

/** Live exercise of the production resolver and the session-aware SABR engine across failures. */
class SabrRecoveryLiveTest {
    @Test fun `re-resolves and resumes a full song across SABR failures`() = runBlocking {
        assumeTrue(System.getenv("SIDEA_SABR_RECOVERY") == "1")
        YouTubeCatalog.initialize()
        val videoId = System.getenv("SIDEA_SABR_VIDEO_ID") ?: "Kf5pXDhx5Vc"
        val durationMs = 159_261L
        val http = OkHttpClient.Builder().callTimeout(45, TimeUnit.SECONDS).build()
        var position = 0L
        var contentLength = 0L
        var sessions = 0

        while (sessions < 3 && (contentLength == 0L || position < contentLength)) {
            sessions++
            // The production lane prefers the complete reel muxed stream; exercise the SABR
            // engine through the extractor lane directly so this recovery path stays covered.
            val audio = runCatching {
                val extractor = ServiceList.YouTube.getStreamExtractor("https://www.youtube.com/watch?v=$videoId")
                extractor.fetchPage()
                AudioStreamSelector.selectForPlayback(extractor.audioStreams, durationMs)
            }.getOrThrow()
            assertTrue("Expected SABR from the extractor lane", audio.sabr)
            val spec = SabrStreamSpec.parse(audio.uri) ?: error("Invalid resolved SABR descriptor")
            contentLength = spec.contentLength
            println("SABR_RECOVERY session=$sessions start=$position/$contentLength itag=${spec.format.itag}")

            val transport = object : SabrStreamEngine.Transport {
                override fun open(endpoint: String, requestNumber: Long, body: ByteArray): UmpReader {
                    val request = Request.Builder()
                        .url(com.mitansh.sidea.playback.sabr.sabrRequestEndpoint(endpoint, requestNumber))
                        .header("Content-Type", "application/x-protobuf")
                        .header("Accept", "*/*")
                        .header("Accept-Encoding", "identity")
                        .header("User-Agent", spec.userAgent)
                        .post(body.toRequestBody("application/x-protobuf".toMediaType()))
                        .build()
                    return http.newCall(request).execute().use { response ->
                        check(response.isSuccessful) { "SABR HTTP ${response.code}" }
                        UmpReader(java.io.ByteArrayInputStream(response.body.bytes()))
                    }
                }
                override fun close() = Unit
            }
            val engine = SabrStreamEngine(
                spec = spec,
                startOffset = position,
                endOffset = contentLength,
                transport = transport,
            )
            val buffer = ByteArray(64 * 1024)
            try {
                while (true) {
                    val count = engine.read(buffer, 0, buffer.size)
                    if (count < 0) break
                    position += count
                }
            } catch (error: Exception) {
                println("SABR_RECOVERY session=$sessions failed: ${error.message}")
            } finally {
                engine.close()
            }
            if (position < contentLength) println("SABR_RECOVERY session=$sessions stalled at $position/$contentLength; retrying with a fresh spec")
        }

        println("SABR_RECOVERY DONE sessions=$sessions position=$position expected=$contentLength")
        assertTrue("Playback retries did not resume through the full source", position >= contentLength)
    }
}
