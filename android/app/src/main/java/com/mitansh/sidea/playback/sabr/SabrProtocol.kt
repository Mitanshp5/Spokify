// SPDX-License-Identifier: GPL-3.0-or-later
// Adapted SABR transport; see THIRD_PARTY_NOTICES.md for provenance.
package com.mitansh.sidea.playback.sabr

internal object SabrPart {
    const val MEDIA_HEADER = 20
    const val MEDIA = 21
    const val MEDIA_END = 22
    const val NEXT_REQUEST_POLICY = 35
    const val FORMAT_INITIALIZATION_METADATA = 42
    const val SABR_REDIRECT = 43
    const val SABR_ERROR = 44
    const val SABR_SEEK = 45
    const val RELOAD_PLAYER_RESPONSE = 46
    const val PLAYBACK_START_POLICY = 47
    const val REQUEST_IDENTIFIER = 52
    const val SABR_CONTEXT_UPDATE = 57
    const val STREAM_PROTECTION_STATUS = 58
    const val SABR_CONTEXT_SENDING_POLICY = 59
}

internal data class SabrFormatId(val itag: Int, val lastModified: Long) {
    fun write(): ProtoWriter = ProtoWriter().varint(1, itag.toLong()).varint(2, lastModified)
}

internal data class SabrMediaHeader(
    val headerId: Int,
    val itag: Int,
    val lastModified: Long,
    val startDataRange: Long,
    val contentLength: Long,
    val sequenceNumber: Long,
    val durationMs: Long,
    val isInitSegment: Boolean
)

internal object SabrMessages {
    const val TRACK_TYPES_AUDIO_ONLY = 1L

    private const val FIELD_CLIENT_ABR_STATE = 1
    private const val FIELD_SELECTED_FORMAT_IDS = 2
    private const val FIELD_USTREAMER_CONFIG = 5
    private const val FIELD_PREFERRED_AUDIO_FORMAT_IDS = 16
    private const val FIELD_STREAMER_CONTEXT = 19

    private const val ABR_FIELD_PLAYER_TIME_MS = 28
    private const val ABR_FIELD_ENABLED_TRACK_TYPES = 40

    private const val CONTEXT_FIELD_CLIENT_INFO = 1
    private const val CONTEXT_FIELD_PLAYBACK_COOKIE = 3
    private const val CONTEXT_FIELD_SABR_CONTEXT = 5
    private const val CONTEXT_FIELD_UNSENT_CONTEXT_TYPES = 6
    private const val CLIENT_INFO_FIELD_NAME = 16
    private const val CLIENT_INFO_FIELD_VERSION = 17

    private const val MEDIA_HEADER_FIELD_ID = 1
    private const val MEDIA_HEADER_FIELD_ITAG = 3
    private const val MEDIA_HEADER_FIELD_LAST_MODIFIED = 4
    private const val MEDIA_HEADER_FIELD_START_DATA_RANGE = 6
    private const val MEDIA_HEADER_FIELD_IS_INIT_SEGMENT = 8
    private const val MEDIA_HEADER_FIELD_SEQUENCE_NUMBER = 9
    private const val MEDIA_HEADER_FIELD_DURATION_MS = 10
    private const val MEDIA_HEADER_FIELD_CONTENT_LENGTH = 14

    private const val REDIRECT_FIELD_URL = 1

    private const val ABR_FIELD_CLIENT_ABR_VISIBILITY = 34
    private const val ABR_FIELD_PLAYBACK_RATE = 35
    private const val ABR_FIELD_BANDWIDTH_ESTIMATE = 23
    private const val FIELD_BUFFERED_RANGES = 3
    private const val DEFAULT_BANDWIDTH_ESTIMATE_BPS = 2_000_000L

    internal data class SabrNextRequestPolicy(
        val playbackCookie: ByteArray?,
        val backoffTimeMs: Int,
    )

    internal data class SabrContextUpdatePayload(
        val type: Int,
        val value: ByteArray,
        val sendByDefault: Boolean,
        val writePolicy: Int,
    )

    internal data class SabrContextSendingPolicy(
        val startTypes: Set<Int>,
        val stopTypes: Set<Int>,
        val discardTypes: Set<Int>,
    )

    internal data class SabrFormatInitMetadata(
        val itag: Int,
        val endSegmentNumber: Long,
        val durationUnits: Long,
        val durationTimescale: Long,
    )

    fun parseNextRequestPolicy(data: ByteArray, length: Int): SabrNextRequestPolicy? = runCatching {
        var cookie: ByteArray? = null
        var backoff = -1
        val reader = ProtoReader(data, 0, length)
        while (reader.next()) {
            when (reader.field) {
                4 -> if (reader.wireType == PROTO_WIRE_VARINT) backoff = reader.readVarintValue().toInt()
                7 -> if (reader.wireType == PROTO_WIRE_LENGTH_DELIMITED) cookie = reader.readBytesValue()
                else -> reader.skipValue()
            }
        }
        SabrNextRequestPolicy(cookie, backoff)
    }.getOrNull()

    fun parseContextUpdate(data: ByteArray, length: Int): SabrContextUpdatePayload? = runCatching {
        var type = -1
        var value = ByteArray(0)
        var sendByDefault = false
        var writePolicy = -1
        val reader = ProtoReader(data, 0, length)
        while (reader.next()) {
            when (reader.field) {
                1 -> if (reader.wireType == PROTO_WIRE_VARINT) type = reader.readVarintValue().toInt()
                3 -> if (reader.wireType == PROTO_WIRE_LENGTH_DELIMITED) value = reader.readBytesValue()
                4 -> if (reader.wireType == PROTO_WIRE_VARINT) sendByDefault = reader.readVarintValue() != 0L
                5 -> if (reader.wireType == PROTO_WIRE_VARINT) writePolicy = reader.readVarintValue().toInt()
                else -> reader.skipValue()
            }
        }
        SabrContextUpdatePayload(type, value, sendByDefault, writePolicy)
    }.getOrNull()

    fun parseContextSendingPolicy(data: ByteArray, length: Int): SabrContextSendingPolicy? = runCatching {
        val start = LinkedHashSet<Int>()
        val stop = LinkedHashSet<Int>()
        val discard = LinkedHashSet<Int>()
        val reader = ProtoReader(data, 0, length)
        while (reader.next()) {
            if (reader.wireType != PROTO_WIRE_LENGTH_DELIMITED) {
                reader.skipValue()
                continue
            }
            val values = reader.readBytesValue()
            val target = when (reader.field) {
                1 -> start
                2 -> stop
                3 -> discard
                else -> null
            } ?: continue
            val valueReader = ProtoReader(values, 0, values.size)
            while (valueReader.next()) {
                if (valueReader.wireType == PROTO_WIRE_VARINT) {
                    target.add(valueReader.readVarintValue().toInt())
                } else {
                    valueReader.skipValue()
                }
            }
        }
        SabrContextSendingPolicy(start, stop, discard)
    }.getOrNull()

    fun parseStreamProtectionStatus(data: ByteArray, length: Int): Int? = runCatching {
        var status = -1
        val reader = ProtoReader(data, 0, length)
        while (reader.next()) {
            if (reader.field == 1 && reader.wireType == PROTO_WIRE_VARINT) {
                status = reader.readVarintValue().toInt()
            } else {
                reader.skipValue()
            }
        }
        status
    }.getOrNull()

    fun parseFormatInitializationMetadata(data: ByteArray, length: Int): SabrFormatInitMetadata? = runCatching {
        var itag = -1
        var endSegment = -1L
        var durationUnits = -1L
        var durationTimescale = -1L
        val reader = ProtoReader(data, 0, length)
        while (reader.next()) {
            when (reader.field) {
                2 -> if (reader.wireType == PROTO_WIRE_LENGTH_DELIMITED) {
                    val format = reader.readBytesValue()
                    val formatReader = ProtoReader(format, 0, format.size)
                    while (formatReader.next()) {
                        if (formatReader.field == 1 && formatReader.wireType == PROTO_WIRE_VARINT) {
                            itag = formatReader.readVarintValue().toInt()
                        } else {
                            formatReader.skipValue()
                        }
                    }
                }
                4 -> if (reader.wireType == PROTO_WIRE_VARINT) endSegment = reader.readVarintValue()
                9 -> if (reader.wireType == PROTO_WIRE_VARINT) durationUnits = reader.readVarintValue()
                10 -> if (reader.wireType == PROTO_WIRE_VARINT) durationTimescale = reader.readVarintValue()
                else -> reader.skipValue()
            }
        }
        SabrFormatInitMetadata(itag, endSegment, durationUnits, durationTimescale)
    }.getOrNull()

    fun playbackRequest(
        ustreamerConfig: ByteArray,
        playerTimeMs: Long,
        audioFormat: SabrFormatId,
        initializedFormats: List<SabrFormatId>,
        clientName: Int,
        clientVersion: String
    ): ByteArray {
        val request = ProtoWriter()
            .message(
                FIELD_CLIENT_ABR_STATE,
                ProtoWriter()
                    .varint(ABR_FIELD_PLAYER_TIME_MS, playerTimeMs.coerceAtLeast(0L))
                    .varint(ABR_FIELD_ENABLED_TRACK_TYPES, TRACK_TYPES_AUDIO_ONLY)
            )
        initializedFormats.forEach { request.message(FIELD_SELECTED_FORMAT_IDS, it.write()) }
        request.bytes(FIELD_USTREAMER_CONFIG, ustreamerConfig)
        request.message(FIELD_PREFERRED_AUDIO_FORMAT_IDS, audioFormat.write())
        request.message(
            FIELD_STREAMER_CONTEXT,
            ProtoWriter().message(
                CONTEXT_FIELD_CLIENT_INFO,
                ProtoWriter()
                    .varint(CLIENT_INFO_FIELD_NAME, clientName.toLong())
                    .string(CLIENT_INFO_FIELD_VERSION, clientVersion)
            )
        )
        return request.toByteArray()
    }

    /**
     * Session-aware request: echoes the playback cookie and SABR contexts the server issued,
     * announces buffered ranges, and reports the player's ABR state as an official client does.
     */
    fun playbackRequest(
        ustreamerConfig: ByteArray,
        audioFormat: SabrFormatId,
        clientName: Int,
        clientVersion: String,
        state: SabrSessionState,
        playerTimeMs: Long,
        bufferedRanges: List<SabrBufferedRange>,
        initialized: Boolean,
    ): ByteArray {
        val abr = ProtoWriter()
            .varint(ABR_FIELD_PLAYER_TIME_MS, playerTimeMs.coerceAtLeast(0L))
            .varint(ABR_FIELD_CLIENT_ABR_VISIBILITY, 1L)
            .float(ABR_FIELD_PLAYBACK_RATE, 1.0f)
            .varint(ABR_FIELD_ENABLED_TRACK_TYPES, TRACK_TYPES_AUDIO_ONLY)
        if (initialized) abr.varint(ABR_FIELD_BANDWIDTH_ESTIMATE, DEFAULT_BANDWIDTH_ESTIMATE_BPS)
        val request = ProtoWriter().message(FIELD_CLIENT_ABR_STATE, abr)
        if (initialized) request.message(FIELD_SELECTED_FORMAT_IDS, audioFormat.write())
        bufferedRanges.forEach { request.message(FIELD_BUFFERED_RANGES, it.write()) }
        request.bytes(FIELD_USTREAMER_CONFIG, ustreamerConfig)
        request.message(FIELD_PREFERRED_AUDIO_FORMAT_IDS, audioFormat.write())
        val context = ProtoWriter().message(
            CONTEXT_FIELD_CLIENT_INFO,
            ProtoWriter()
                .varint(CLIENT_INFO_FIELD_NAME, clientName.toLong())
                .string(CLIENT_INFO_FIELD_VERSION, clientVersion)
        )
        if (initialized) {
            state.playbackCookie?.let { context.bytes(CONTEXT_FIELD_PLAYBACK_COOKIE, it) }
            state.activeContexts().forEach { (type, value) ->
                context.message(
                    CONTEXT_FIELD_SABR_CONTEXT,
                    ProtoWriter().varint(1, type.toLong()).bytes(2, value),
                )
            }
            state.unsentTypes().forEach { context.varint(CONTEXT_FIELD_UNSENT_CONTEXT_TYPES, it.toLong()) }
        }
        request.message(FIELD_STREAMER_CONTEXT, context)
        return request.toByteArray()
    }

    fun parseMediaHeader(data: ByteArray, length: Int): SabrMediaHeader {
        var headerId = 0
        var itag = 0
        var lastModified = 0L
        var startDataRange = 0L
        var contentLength = 0L
        var sequenceNumber = 0L
        var durationMs = 0L
        var isInitSegment = false
        val reader = ProtoReader(data, 0, length)
        while (reader.next()) {
            if (reader.wireType != PROTO_WIRE_VARINT) {
                reader.skipValue()
                continue
            }
            when (reader.field) {
                MEDIA_HEADER_FIELD_ID -> headerId = reader.readVarintValue().toInt()
                MEDIA_HEADER_FIELD_ITAG -> itag = reader.readVarintValue().toInt()
                MEDIA_HEADER_FIELD_LAST_MODIFIED -> lastModified = reader.readVarintValue()
                MEDIA_HEADER_FIELD_START_DATA_RANGE -> startDataRange = reader.readVarintValue()
                MEDIA_HEADER_FIELD_IS_INIT_SEGMENT -> isInitSegment = reader.readVarintValue() != 0L
                MEDIA_HEADER_FIELD_SEQUENCE_NUMBER -> sequenceNumber = reader.readVarintValue()
                MEDIA_HEADER_FIELD_DURATION_MS -> durationMs = reader.readVarintValue()
                MEDIA_HEADER_FIELD_CONTENT_LENGTH -> contentLength = reader.readVarintValue()
                else -> reader.skipValue()
            }
        }
        if (headerId < 0 || startDataRange < 0L || contentLength < 0L) {
            throw SabrProtocolException("SABR media header out of range")
        }
        return SabrMediaHeader(
            headerId = headerId,
            itag = itag,
            lastModified = lastModified,
            startDataRange = startDataRange,
            contentLength = contentLength,
            sequenceNumber = sequenceNumber,
            durationMs = durationMs,
            isInitSegment = isInitSegment
        )
    }

    fun parseRedirectUrl(data: ByteArray, length: Int): String? {
        val reader = ProtoReader(data, 0, length)
        while (reader.next()) {
            if (reader.field == REDIRECT_FIELD_URL && reader.wireType == PROTO_WIRE_LENGTH_DELIMITED) {
                return reader.readStringValue().takeIf { it.isNotBlank() }
            }
            reader.skipValue()
        }
        return null
    }

    fun mediaHeaderId(data: ByteArray, length: Int): Int {
        if (length <= 0) throw SabrProtocolException("empty SABR media part")
        return data[0].toInt() and 0xFF
    }
}
