// SPDX-License-Identifier: GPL-3.0-or-later
// Adapted SABR transport; see THIRD_PARTY_NOTICES.md for provenance.
package com.mitansh.sidea.playback.sabr

/**
 * Session state carried across SABR media requests for one open stream.
 *
 * The server issues a playback cookie and SABR context updates in each response and expects
 * them echoed back in the next request; skipping that makes follow-up requests look like a
 * brand new session and the server stops delivering media.
 */
internal class SabrSessionState {
    private val formatTimings = HashMap<Int, FormatTiming>()
    private val contiguousSegments = HashMap<Int, Long>()
    private val firstObservedSegments = HashMap<Int, Long>()
    private val aheadOfContiguous = HashMap<Int, HashSet<Long>>()
    private val contexts = LinkedHashMap<Int, ByteArray>()
    private val unsentContextTypes = LinkedHashSet<Int>()
    private val stoppedContextTypes = HashSet<Int>()

    /** Opaque server-issued cookie from NEXT_REQUEST_POLICY; echoed in streamerContext field 3. */
    var playbackCookie: ByteArray? = null
        private set

    /** Server-requested delay hint in ms between rounds; 0 when unset. */
    var backoffTimeMs: Int = 0
        private set

    /** Stream protection status; ATTESTATION_REQUIRED means playback cannot continue without a token. */
    var streamProtectionStatus: Int = 0
        private set

    val hasSessionState: Boolean
        get() = playbackCookie != null || contexts.isNotEmpty() || unsentContextTypes.isNotEmpty()

    fun ingest(partType: Int, payload: ByteArray, length: Int) {
        when (partType) {
            SabrPart.NEXT_REQUEST_POLICY -> ingestNextRequestPolicy(payload, length)
            SabrPart.SABR_CONTEXT_UPDATE -> ingestContextUpdate(payload, length)
            SabrPart.SABR_CONTEXT_SENDING_POLICY -> ingestContextSendingPolicy(payload, length)
            SabrPart.STREAM_PROTECTION_STATUS -> ingestStreamProtectionStatus(payload, length)
            SabrPart.FORMAT_INITIALIZATION_METADATA -> ingestFormatMetadata(payload, length)
            else -> Unit
        }
    }

    fun onMediaHeader(header: SabrMediaHeader) {
        if (header.isInitSegment || header.sequenceNumber <= 0L) return
        val itag = header.itag
        val seq = header.sequenceNumber
        val first = firstObservedSegments[itag]
        if (first == null || seq < first) firstObservedSegments[itag] = seq
        val contiguous = contiguousSegments[itag] ?: 0L
        val ahead = aheadOfContiguous.getOrPut(itag) { HashSet() }
        when {
            seq == contiguous + 1L -> {
                contiguousSegments[itag] = seq
                ahead.remove(seq)
                while (ahead.remove(contiguousSegments[itag]!! + 1L)) {
                    contiguousSegments[itag] = contiguousSegments[itag]!! + 1L
                }
            }
            seq > contiguous + 1L -> if (ahead.size < MAX_AHEAD_SEGMENTS) ahead.add(seq)
            else -> Unit
        }
    }

    /**
     * The playback position the server believes we have buffered up to, in ms of media time.
     * Derived from contiguous segment progress when format timing is known; otherwise estimated
     * from the byte position proportionally to the format's length and duration.
     */
    fun playerTimeMs(itag: Int, position: Long, contentLength: Long, durationMs: Long): Long {
        val contiguous = contiguousSegments[itag]
        if (contiguous != null && contiguous > 0L) {
            val timing = formatTimings[itag]
            val average = timing?.averageSegmentDurationMs?.takeIf { it > 0L }
            if (average != null) {
                return (contiguous * average).coerceIn(0L, durationMs.coerceAtLeast(1L) - 1L)
            }
        }
        if (position <= 0L || contentLength <= 0L || durationMs <= 0L) return 0L
        return (durationMs * position.coerceAtMost(contentLength) / contentLength)
            .coerceIn(0L, (durationMs - 1L).coerceAtLeast(0L))
    }

    /** The range we already hold for [itag], or null before the first observed segment. */
    fun bufferedRange(itag: Int): SabrBufferedRange? {
        val contiguous = contiguousSegments[itag] ?: return null
        if (contiguous <= 0L) return null
        val timing = formatTimings[itag]
        val average = timing?.averageSegmentDurationMs?.takeIf { it > 0L } ?: 0L
        return SabrBufferedRange(
            itag = itag,
            startTimeMs = 0L,
            durationMs = contiguous * average,
            startSegmentIndex = 0,
            endSegmentIndex = contiguous.coerceAtMost(Int.MAX_VALUE.toLong()).toInt(),
        )
    }

    fun activeContexts(): List<Pair<Int, ByteArray>> =
        contexts.filterKeys { it !in stoppedContextTypes }.map { (type, value) -> type to value }

    fun unsentTypes(): List<Int> = unsentContextTypes.filter { it !in stoppedContextTypes }

    private fun ingestNextRequestPolicy(payload: ByteArray, length: Int) {
        val policy = SabrMessages.parseNextRequestPolicy(payload, length) ?: return
        policy.playbackCookie?.takeIf { it.isNotEmpty() }?.let { cookie ->
            if (!playbackCookie.contentEquals(cookie)) {
                // A fresh cookie starts a new sending window; Levyra resumes all stopped contexts.
                stoppedContextTypes.clear()
                playbackCookie = cookie.copyOf(cookie.size)
            }
        }
        if (policy.backoffTimeMs >= 0) backoffTimeMs = policy.backoffTimeMs
    }

    private fun ingestContextUpdate(payload: ByteArray, length: Int) {
        val update = SabrMessages.parseContextUpdate(payload, length) ?: return
        if (update.type < 0 || update.value.isEmpty()) return
        val existing = contexts[update.type]
        if (update.writePolicy == WRITE_POLICY_KEEP_EXISTING && existing != null) return
        contexts[update.type] = update.value.copyOf(update.value.size)
        stoppedContextTypes.remove(update.type)
        unsentContextTypes.add(update.type)
    }

    private fun ingestContextSendingPolicy(payload: ByteArray, length: Int) {
        val policy = SabrMessages.parseContextSendingPolicy(payload, length) ?: return
        policy.stopTypes.forEach { stoppedContextTypes.add(it) }
        policy.discardTypes.forEach { type ->
            stoppedContextTypes.add(type)
            contexts.remove(type)
            unsentContextTypes.remove(type)
        }
        policy.startTypes.forEach { type ->
            stoppedContextTypes.remove(type)
            if (contexts.containsKey(type)) unsentContextTypes.add(type)
        }
    }

    private fun ingestStreamProtectionStatus(payload: ByteArray, length: Int) {
        val status = SabrMessages.parseStreamProtectionStatus(payload, length) ?: return
        if (status > 0) streamProtectionStatus = status
    }

    private fun ingestFormatMetadata(payload: ByteArray, length: Int) {
        val metadata = SabrMessages.parseFormatInitializationMetadata(payload, length) ?: return
        val itag = metadata.itag
        if (itag <= 0) return
        val timing = formatTimings.getOrPut(itag) { FormatTiming() }
        if (metadata.endSegmentNumber > 0L) timing.endSegmentNumber = metadata.endSegmentNumber
        if (metadata.durationUnits > 0L && metadata.durationTimescale > 0L && timing.endSegmentNumber > 0L) {
            val totalMs = metadata.durationUnits * 1000L / metadata.durationTimescale
            timing.averageSegmentDurationMs = (totalMs / timing.endSegmentNumber).coerceAtLeast(1L)
        }
    }

    internal class FormatTiming {
        var endSegmentNumber: Long = 0L
        var averageSegmentDurationMs: Long = 0L
    }

    internal companion object {
        /** Part 58 status value 3: the server demands a proof-of-origin token we cannot mint. */
        const val STREAM_PROTECTION_ATTESTATION_REQUIRED = 3
        private const val MAX_AHEAD_SEGMENTS = 512
        private const val WRITE_POLICY_KEEP_EXISTING = 2
    }
}

/** Buffered range announced to the server so it knows which media we already hold. */
internal data class SabrBufferedRange(
    val itag: Int,
    val startTimeMs: Long,
    val durationMs: Long,
    val startSegmentIndex: Int,
    val endSegmentIndex: Int,
) {
    fun write(): ProtoWriter = ProtoWriter()
        .message(1, ProtoWriter().varint(1, itag.toLong()))
        .varint(2, startTimeMs.coerceAtLeast(0L))
        .varint(3, durationMs.coerceAtLeast(0L))
        .varint(4, startSegmentIndex.toLong())
        .varint(5, endSegmentIndex.toLong())
}
