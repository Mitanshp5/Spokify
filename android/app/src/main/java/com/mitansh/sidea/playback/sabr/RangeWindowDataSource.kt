// SPDX-License-Identifier: GPL-3.0-or-later
package com.mitansh.sidea.playback.sabr

import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.TransferListener
import java.io.IOException

/**
 * googlevideo's attestation gate 403s any request whose Range has no end or spans more than
 * ~512KiB, so reads are served through sequential half-MiB windows stitched into one stream.
 * shortcut: the window size comes from live probing (512KiB accepted, 1MiB refused); enlarge
 * WINDOW if YouTube ever raises the cap, to cut round-trips.
 */
@UnstableApi
internal class RangeWindowDataSource(private val httpFactory: DataSource.Factory) : DataSource {

    private val listeners = mutableListOf<TransferListener>()
    private var source: DataSource? = null
    private var originalUri: android.net.Uri? = null
    private var position = 0L
    private var remaining = Long.MAX_VALUE
    private var total = -1L
    private var windowRequested = 0L
    private var windowRead = 0L

    override fun addTransferListener(transferListener: TransferListener) {
        listeners += transferListener
        source?.addTransferListener(transferListener)
    }

    override fun open(dataSpec: DataSpec): Long {
        originalUri = dataSpec.uri
        position = dataSpec.position
        remaining = if (dataSpec.length != C.LENGTH_UNSET.toLong()) dataSpec.length else Long.MAX_VALUE
        if (source == null) {
            source = httpFactory.createDataSource().also { created -> listeners.forEach(created::addTransferListener) }
        }
        openWindow()
        return when {
            dataSpec.length != C.LENGTH_UNSET.toLong() -> dataSpec.length
            total >= 0 -> total - position
            else -> C.LENGTH_UNSET.toLong()
        }
    }

    private fun openWindow() {
        val spec = DataSpec.Builder()
            .setUri(originalUri ?: throw IOException("Windowed source opened without a uri"))
            .setPosition(position)
            .setLength(minOf(WINDOW, remaining))
            .build()
        windowRequested = spec.length
        windowRead = 0
        source?.close()
        source?.open(spec)
        total = totalFromContentRange(source?.responseHeaders.orEmpty()) ?: total
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (remaining <= 0) return C.RESULT_END_OF_INPUT
        val read = (source ?: throw IOException("Data source is not open"))
            .read(buffer, offset, length)
        if (read != C.RESULT_END_OF_INPUT) {
            position += read
            remaining -= read
            windowRead += read
            return read
        }
        val fileEnded = (total >= 0 && position >= total) ||
            (total < 0 && windowRead < windowRequested)
        if (fileEnded) return C.RESULT_END_OF_INPUT
        openWindow()
        return read(buffer, offset, length)
    }

    override fun getUri() = source?.uri

    override fun getResponseHeaders() = source?.responseHeaders.orEmpty()

    override fun close() {
        source?.close()
        source = null
    }

    private fun totalFromContentRange(headers: Map<String, List<String>>): Long? =
        headers.entries.firstOrNull { it.key.equals("Content-Range", true) }
            ?.value?.firstOrNull()
            ?.substringAfterLast('/')
            ?.toLongOrNull()

    private companion object {
        const val WINDOW = 512 * 1024L
    }
}
