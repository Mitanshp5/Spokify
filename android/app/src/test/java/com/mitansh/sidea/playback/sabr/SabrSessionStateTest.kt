// SPDX-License-Identifier: GPL-3.0-or-later
package com.mitansh.sidea.playback.sabr

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SabrSessionStateTest {
    @Test
    fun nextRequestPolicyCarriesThePlaybackCookieAndBackoff() {
        val state = SabrSessionState()
        val bytes = ProtoWriter().bytes(7, byteArrayOf(1, 2, 3)).varint(4, 250L).toByteArray()
        state.ingest(SabrPart.NEXT_REQUEST_POLICY, bytes, bytes.size)

        assertEquals(listOf(1, 2, 3), state.playbackCookie?.map { it.toInt() })
        assertEquals(250, state.backoffTimeMs)
    }

    @Test
    fun activeContextsAreEchoedAndAckedOnce() {
        val state = SabrSessionState()
        val first = ProtoWriter().varint(1, 7L).bytes(3, byteArrayOf(9, 9)).varint(4, 1L).toByteArray()
        state.ingest(SabrPart.SABR_CONTEXT_UPDATE, first, first.size)

        assertEquals(listOf(7 to listOf(9, 9)), state.activeContexts().map { it.first to it.second.map { b -> b.toInt() } })
        assertEquals(listOf(7), state.unsentTypes())

        state.ingest(SabrPart.SABR_CONTEXT_UPDATE, first, first.size)
        assertEquals(listOf(7), state.unsentTypes())
    }

    @Test
    fun keepExistingWritePolicyDoesNotOverwrite() {
        val state = SabrSessionState()
        val first = ProtoWriter().varint(1, 3L).bytes(3, byteArrayOf(1)).varint(5, 2L).toByteArray()
        state.ingest(SabrPart.SABR_CONTEXT_UPDATE, first, first.size)
        val second = ProtoWriter().varint(1, 3L).bytes(3, byteArrayOf(2)).varint(5, 2L).toByteArray()
        state.ingest(SabrPart.SABR_CONTEXT_UPDATE, second, second.size)

        assertEquals(listOf(3 to listOf(1)), state.activeContexts().map { it.first to it.second.map { b -> b.toInt() } })
    }

    @Test
    fun sendingPolicyStopsAndDiscardsContexts() {
        val state = SabrSessionState()
        val update = ProtoWriter().varint(1, 5L).bytes(3, byteArrayOf(1)).toByteArray()
        state.ingest(SabrPart.SABR_CONTEXT_UPDATE, update, update.size)
        val update6 = ProtoWriter().varint(1, 6L).bytes(3, byteArrayOf(2)).toByteArray()
        state.ingest(SabrPart.SABR_CONTEXT_UPDATE, update6, update6.size)
        val policy = ProtoWriter().bytes(2, ProtoWriter().varint(1, 5L).toByteArray()).toByteArray()
        state.ingest(SabrPart.SABR_CONTEXT_SENDING_POLICY, policy, policy.size)

        assertEquals(listOf(6 to listOf(2)), state.activeContexts().map { it.first to it.second.map { b -> b.toInt() } })
        assertEquals(listOf(6), state.unsentTypes())
    }

    @Test
    fun aNewCookieResumesSendingStoppedContexts() {
        val state = SabrSessionState()
        val update = ProtoWriter().varint(1, 5L).bytes(3, byteArrayOf(1)).toByteArray()
        state.ingest(SabrPart.SABR_CONTEXT_UPDATE, update, update.size)
        val policy = ProtoWriter().bytes(2, ProtoWriter().varint(1, 5L).toByteArray()).toByteArray()
        state.ingest(SabrPart.SABR_CONTEXT_SENDING_POLICY, policy, policy.size)
        val cookie = ProtoWriter().bytes(7, byteArrayOf(1)).toByteArray()
        state.ingest(SabrPart.NEXT_REQUEST_POLICY, cookie, cookie.size)

        assertEquals(listOf(5 to listOf(1)), state.activeContexts().map { it.first to it.second.map { b -> b.toInt() } })
    }

    @Test
    fun attestationRequiredIsSurfacedForTheEngineToFailFast() {
        val state = SabrSessionState()
        val status = ProtoWriter().varint(1, 3L).varint(2, 5L).toByteArray()
        state.ingest(SabrPart.STREAM_PROTECTION_STATUS, status, status.size)

        assertEquals(3, state.streamProtectionStatus)
    }

    @Test
    fun formatMetadataDrivesThePlayerTimeEstimate() {
        val state = SabrSessionState()
        // 10 segments, 2s each: durationUnits=20000, timescale=1000.
        val metadata = ProtoWriter().message(2, ProtoWriter().varint(1, 251L)).varint(4, 10L).varint(9, 20_000L).varint(10, 1_000L).toByteArray()
        state.ingest(SabrPart.FORMAT_INITIALIZATION_METADATA, metadata, metadata.size)
        repeat(4) { seq ->
            state.onMediaHeader(mediaHeader(itag = 251, sequenceNumber = seq + 1L))
        }

        assertEquals(8_000L, state.playerTimeMs(251, position = 0L, contentLength = 1L, durationMs = 20_000L))
    }

    @Test
    fun withoutSegmentProgressThePlayerTimeFallsBackToTheByteEstimate() {
        val state = SabrSessionState()

        assertEquals(5_000L, state.playerTimeMs(251, position = 500L, contentLength = 1_000L, durationMs = 10_000L))
    }

    @Test
    fun bufferedRangeCoversTheContiguousSegments() {
        val state = SabrSessionState()
        val metadata = ProtoWriter().message(2, ProtoWriter().varint(1, 251L)).varint(4, 10L).varint(9, 100_000L).varint(10, 1_000L).toByteArray()
        state.ingest(SabrPart.FORMAT_INITIALIZATION_METADATA, metadata, metadata.size)
        state.onMediaHeader(mediaHeader(itag = 251, sequenceNumber = 1L))
        state.onMediaHeader(mediaHeader(itag = 251, sequenceNumber = 3L))
        state.onMediaHeader(mediaHeader(itag = 251, sequenceNumber = 2L))

        val range = state.bufferedRange(251)!!
        assertEquals(251, range.itag)
        assertEquals(0, range.startSegmentIndex)
        assertEquals(3, range.endSegmentIndex)
        assertEquals(30_000L, range.durationMs)
    }

    @Test
    fun bufferedRangeIsNullBeforeAnySegment() {
        val state = SabrSessionState()

        assertNull(state.bufferedRange(251))
    }

    private fun mediaHeader(itag: Int, sequenceNumber: Long) = SabrMediaHeader(
        headerId = 1,
        itag = itag,
        lastModified = 1L,
        startDataRange = 0L,
        contentLength = 0L,
        sequenceNumber = sequenceNumber,
        durationMs = 0L,
        isInitSegment = false,
    )
}
