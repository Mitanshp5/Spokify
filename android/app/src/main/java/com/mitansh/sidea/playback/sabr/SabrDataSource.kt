// SPDX-License-Identifier: GPL-3.0-or-later
// Adapted SABR transport; see THIRD_PARTY_NOTICES.md for provenance.
package com.mitansh.sidea.playback.sabr

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource
import okhttp3.HttpUrl.Companion.toHttpUrl
import java.io.IOException
import java.io.InputStream

@UnstableApi
internal class SabrDataSource(
    private val httpDataSourceFactory: HttpDataSource.Factory,
) : BaseDataSource(true) {

    class Factory(
        private val httpDataSourceFactory: HttpDataSource.Factory
    ) : DataSource.Factory {
        override fun createDataSource(): DataSource = SabrDataSource(httpDataSourceFactory)
    }

    private var engine: SabrStreamEngine? = null
    private var uri: Uri? = null
    private var opened = false

    override fun open(dataSpec: DataSpec): Long {
        val parsed = SabrStreamSpec.parse(dataSpec.uri.toString())
            ?: throw SabrProtocolException("unsupported SABR stream descriptor")
        transferInitializing(dataSpec)
        uri = dataSpec.uri
        val available = (parsed.contentLength - dataSpec.position).coerceAtLeast(0L)
        val length = if (dataSpec.length == C.LENGTH_UNSET.toLong()) available else minOf(dataSpec.length, available)
        engine = SabrStreamEngine(
            spec = parsed,
            startOffset = dataSpec.position,
            endOffset = dataSpec.position + length,
            transport = HttpTransport(httpDataSourceFactory, parsed.userAgent),
        )
        opened = true
        transferStarted(dataSpec)
        return length
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        val count = engine?.read(buffer, offset, length) ?: return C.RESULT_END_OF_INPUT
        if (count > 0) bytesTransferred(count)
        return if (count < 0) C.RESULT_END_OF_INPUT else count
    }

    override fun getUri(): Uri? = uri

    override fun close() {
        val wasOpen = opened
        opened = false
        engine?.close()
        engine = null
        uri = null
        if (wasOpen) transferEnded()
    }

    /** Opens one SABR media POST through the factory's HttpDataSource and validates the resolved origin. */
    private class HttpTransport(
        private val factory: HttpDataSource.Factory,
        private val userAgent: String,
    ) : SabrStreamEngine.Transport {
        private var source: HttpDataSource? = null

        override fun open(endpoint: String, requestNumber: Long, body: ByteArray): UmpReader {
            val dataSpec = DataSpec.Builder()
                .setUri(sabrRequestEndpoint(endpoint, requestNumber))
                .setHttpMethod(DataSpec.HTTP_METHOD_POST)
                .setHttpBody(body)
                .setHttpRequestHeaders(
                    buildMap {
                        put("Content-Type", "application/x-protobuf")
                        put("Accept", "*/*")
                        put("Accept-Encoding", "identity")
                        userAgent.takeIf { it.isNotBlank() }?.let { put("User-Agent", it) }
                    }
                )
                .build()
            val dataSource = factory.createDataSource()
            source = dataSource
            dataSource.open(dataSpec)
            val resolvedUri = dataSource.uri?.toString().orEmpty()
            if (!resolvedUri.startsWith("https://") || !SabrEndpoint.isAllowed(resolvedUri)) {
                dataSource.close()
                source = null
                throw SabrProtocolException("SABR HTTP redirect rejected")
            }
            return UmpReader(HttpDataSourceInputStream(dataSource))
        }

        override fun close() {
            val dataSource = source
            source = null
            if (dataSource != null) {
                try {
                    dataSource.close()
                } catch (_: IOException) {
                }
            }
        }

        private class HttpDataSourceInputStream(private val source: HttpDataSource) : InputStream() {
            private val single = ByteArray(1)

            override fun read(): Int {
                val count = read(single, 0, 1)
                return if (count == -1) -1 else single[0].toInt() and 0xFF
            }

            override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
                if (length == 0) return 0
                val count = source.read(buffer, offset, length)
                return if (count == C.RESULT_END_OF_INPUT) -1 else count
            }
        }
    }
}

internal fun sabrRequestEndpoint(endpoint: String, requestNumber: Long): String = endpoint.toHttpUrl()
    .newBuilder()
    .setQueryParameter("rn", requestNumber.toString())
    .build()
    .toString()
