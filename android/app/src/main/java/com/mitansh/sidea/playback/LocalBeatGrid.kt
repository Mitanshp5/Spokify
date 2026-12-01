package com.mitansh.sidea.playback

import android.content.Context
import android.net.Uri
import java.io.DataInputStream
import kotlin.math.abs
import kotlin.math.sqrt

internal data class LocalBeatGrid(val periodMs: Int, val phaseMs: Int)
internal data class BeatTransition(val durationMs: Long, val startAtMs: Long, val tempoRatio: Float)

internal fun beatTransition(outgoing: LocalBeatGrid, incoming: LocalBeatGrid, durationMs: Long): BeatTransition? {
    val ratio = incoming.periodMs.toFloat() / outgoing.periodMs
    if (ratio !in .85f..1.18f) return null
    val period = outgoing.periodMs.toLong()
    val anchor = durationMs - 4 * period - Math.floorMod(durationMs - 4 * period - outgoing.phaseMs, period)
    if (anchor <= 0) return null
    return BeatTransition(durationMs - anchor, incoming.phaseMs.toLong(), ratio)
}

internal fun localWaveBeatGrid(context: Context, uri: Uri): LocalBeatGrid? = runCatching {
    context.contentResolver.openInputStream(uri)?.buffered()?.let { stream ->
        DataInputStream(stream).use { input ->
            fun fourCC() = ByteArray(4).also { input.readFully(it) }.decodeToString()
            fun littleInt() = Integer.reverseBytes(input.readInt())
            fun littleShort() = java.lang.Short.reverseBytes(input.readShort()).toInt()
            if (fourCC() != "RIFF") return null
            littleInt()
            if (fourCC() != "WAVE") return null
            var channels = 0
            var sampleRate = 0
            repeat(40) {
                val type = fourCC()
                val bytes = littleInt()
                if (bytes < 0) return null
                if (type == "fmt " && bytes in 16..4096) {
                    if (littleShort() != 1) return null
                    channels = littleShort()
                    sampleRate = littleInt()
                    littleInt()
                    littleShort()
                    if (littleShort() != 16) return null
                    input.skipBytes(bytes - 16 + bytes % 2)
                } else if (type == "data") {
                    if (channels !in 1..2 || sampleRate !in 8_000..96_000) return null
                    val frameSamples = sampleRate / 100 * channels
                    val count = (bytes / 2 / frameSamples).coerceAtMost(1_600)
                    val energy = DoubleArray(count) {
                        var total = 0.0
                        repeat(frameSamples) { total += abs(littleShort()) }
                        total / frameSamples
                    }
                    return findLocalBeatGrid(energy)
                } else {
                    if (bytes > 4 * 1024 * 1024) return null
                    input.skipBytes(bytes + bytes % 2)
                }
            }
            null
        }
    }
}.getOrNull()

/** Accept a stable onset pattern and leave uncertain material to ordinary transitions. */
internal fun findLocalBeatGrid(energy: DoubleArray): LocalBeatGrid? {
    if (energy.size < 750) return null
    val onsets = DoubleArray(energy.size) { index ->
        if (index == 0) 0.0 else (energy[index] - energy[index - 1]).coerceAtLeast(0.0)
    }
    val strongest = onsets.maxOrNull() ?: return null
    if (strongest < 20) return null
    val hits = onsets.map { if (it >= strongest * .20) it else 0.0 }
    if (hits.count { it > 0.0 } < 8) return null
    fun correlation(lag: Int): Double {
        var left = 0.0
        var right = 0.0
        var overlap = 0.0
        for (index in lag until hits.size) {
            val a = hits[index]
            val b = hits[index - lag]
            left += a * a
            right += b * b
            overlap += a * b
        }
        return overlap / sqrt(left * right).coerceAtLeast(1.0)
    }
    val periods = (30..100).associateWith(::correlation)
    val peak = periods.values.maxOrNull() ?: return null
    if (peak < .62) return null
    val period = periods.entries.first { it.value >= peak * .90 }.key
    val phase = (0 until period).maxBy { offset -> (offset until hits.size step period).sumOf { hits[it] } }
    return LocalBeatGrid(period * 10, phase * 10)
}
