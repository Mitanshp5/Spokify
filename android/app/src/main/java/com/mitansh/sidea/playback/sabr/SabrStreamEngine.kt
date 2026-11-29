// SPDX-License-Identifier: GPL-3.0-or-later
// Adapted SABR transport; see THIRD_PARTY_NOTICES.md for provenance.
package com.mitansh.sidea.playback.sabr

/**
 * The SABR session loop: builds session-aware requests, iterates UMP parts, keeps server-issued
 * session state, and hands out readable media windows. Both [SabrDataSource] and the transport
 * live test drive this class, so the test exercises exactly the production route.
 */
internal class SabrStreamEngine(
    private val spec: SabrStreamSpec,
    startOffset: Long,
    endOffset: Long,
    private val transport: Transport,
) {
    internal interface Transport {
        /** Opens one POST media request; the engine closes it via [close] before the next one. */
        fun open(endpoint: String, requestNumber: Long, body: ByteArray): UmpReader
        fun close()
    }

    private val state = SabrSessionState()
    private val assembler = SabrSegmentAssembler(spec.format.itag)
    private var endpointUrl = spec.endpointUrl
    private var requestNumber = 0L
    private var redirectsUsed = 0
    private var unproductiveRequests = 0
    private var producedReadableBytes = false
    private var umpReader: UmpReader? = null
    private var pendingOffset = 0
    private var pendingRemaining = 0
    private var position = startOffset.coerceIn(0L, spec.contentLength)
    private val limit = endOffset.coerceIn(position, spec.contentLength)

    /** Optional diagnostics sink; production leaves it unset. */
    internal var onEvent: ((String) -> Unit)? = null

    private fun log(message: String) {
        onEvent?.invoke("round=$requestNumber position=$position playerTime=${state.playerTimeMs(spec.format.itag, position, spec.contentLength, spec.durationMs)} $message")
    }

    /** @return bytes copied, or -1 when the requested range is exhausted. */
    fun read(target: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        while (pendingRemaining <= 0) {
            if (position >= limit) return -1
            if (!fillPending()) return -1
        }
        val payload = umpReader?.partPayload ?: return -1
        val count = minOf(length.toLong(), pendingRemaining.toLong(), limit - position).toInt()
        if (count <= 0) return -1
        System.arraycopy(payload, pendingOffset, target, offset, count)
        pendingOffset += count
        pendingRemaining -= count
        position += count
        return count
    }

    fun close() {
        closeResponse()
    }

    /** @return true when more data may follow, false when the stream is done. */
    private fun fillPending(): Boolean {
        val reader = umpReader ?: run {
            openResponse()
            return true
        }
        val hasPart = try {
            reader.next()
        } catch (error: java.io.IOException) {
            closeResponse()
            throw error
        }
        if (!hasPart) {
            closeResponse()
            if (position >= limit) return false
            log("round ended cookie=${state.playbackCookie != null} contexts=${state.activeContexts().size} unproductive=$unproductiveRequests")
            if (!producedReadableBytes) {
                unproductiveRequests++
                if (unproductiveRequests > MAX_UNPRODUCTIVE_REQUESTS) {
                    throw SabrProtocolException("SABR stopped delivering data before end of stream")
                }
            } else {
                unproductiveRequests = 0
            }
            return true
        }
        log("part=${reader.partType} len=${reader.partLength}")
        if (reader.partType !in setOf(
                SabrPart.MEDIA_HEADER, SabrPart.MEDIA, SabrPart.MEDIA_END,
                SabrPart.NEXT_REQUEST_POLICY, SabrPart.FORMAT_INITIALIZATION_METADATA,
            )
        ) {
            log("part ${reader.partType} payload=${reader.partPayload.copyOfRange(0, reader.partLength).joinToString("") { "%02x".format(it) }}")
        }
        when (reader.partType) {
            SabrPart.MEDIA_HEADER -> {
                val header = SabrMessages.parseMediaHeader(reader.partPayload, reader.partLength)
                assembler.onMediaHeader(header)
                state.onMediaHeader(header)
            }
            SabrPart.MEDIA -> {
                val window = assembler.onMedia(
                    headerId = SabrMessages.mediaHeaderId(reader.partPayload, reader.partLength),
                    payloadLength = reader.partLength - SabrSegmentAssembler.MEDIA_PAYLOAD_OFFSET,
                    position = position,
                )
                if (window != null) {
                    pendingOffset = window.offset
                    pendingRemaining = window.length
                    producedReadableBytes = true
                }
            }
            SabrPart.MEDIA_END ->
                if (reader.partLength > 0) assembler.onMediaEnd(reader.partPayload[0].toInt() and 0xFF)
            SabrPart.SABR_REDIRECT -> onRedirect(reader)
            SabrPart.SABR_ERROR -> throw SabrProtocolException("SABR server reported a stream error")
            SabrPart.RELOAD_PLAYER_RESPONSE ->
                throw SabrProtocolException("SABR requires a fresh player response")
            else -> {
                state.ingest(reader.partType, reader.partPayload, reader.partLength)
                if (reader.partType == SabrPart.STREAM_PROTECTION_STATUS &&
                    state.streamProtectionStatus == SabrSessionState.STREAM_PROTECTION_ATTESTATION_REQUIRED
                ) {
                    throw SabrProtocolException("SABR stream protection requires attestation")
                }
            }
        }
        return true
    }

    private fun onRedirect(reader: UmpReader) {
        val target = SabrMessages.parseRedirectUrl(reader.partPayload, reader.partLength)
        if (target == null || !SabrEndpoint.isAllowed(target)) {
            throw SabrProtocolException("SABR redirect rejected")
        }
        if (redirectsUsed >= MAX_REDIRECTS) {
            throw SabrProtocolException("SABR redirect budget exhausted")
        }
        redirectsUsed++
        endpointUrl = target
        closeResponse()
    }

    private fun openResponse() {
        val initialized = requestNumber > 0L || position > 0L
        val body = SabrMessages.playbackRequest(
            ustreamerConfig = spec.ustreamerConfig,
            audioFormat = spec.format,
            clientName = spec.clientName,
            clientVersion = spec.clientVersion,
            state = state,
            // The playback clock, not the buffered end: the server delivers ahead of this, and a
            // buffered-derived value freezes once the server re-delivers the same segments.
            playerTimeMs = sabrPlayerTimeMsFor(spec.contentLength, spec.durationMs, position),
            bufferedRanges = if (initialized) {
                state.bufferedRange(spec.format.itag)?.let { listOf(it) } ?: emptyList()
            } else {
                emptyList()
            },
            initialized = initialized,
        )
        umpReader = transport.open(endpointUrl, requestNumber, body)
        requestNumber++
        producedReadableBytes = false
        pendingOffset = 0
        pendingRemaining = 0
    }

    private fun closeResponse() {
        umpReader = null
        pendingOffset = 0
        pendingRemaining = 0
        transport.close()
    }

    private companion object {
        const val MAX_REDIRECTS = 3
        const val MAX_UNPRODUCTIVE_REQUESTS = 2
    }
}
