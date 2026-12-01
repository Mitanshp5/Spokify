package com.mitansh.sidea.playback

import android.os.SystemClock
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer

@UnstableApi
internal class PlaybackCrossfade(private val primary: ExoPlayer, private val createPlayer: () -> ExoPlayer) {
    private data class Fade(
        val current: MediaItem, val next: MediaItem, val nextIndex: Int, val outgoingVolume: Float,
        val incoming: ExoPlayer, val fadeMs: Long, val beat: BeatTransition?,
        var started: Boolean = false, var handoffAt: Long = 0,
    )

    private var fade: Fade? = null
    val handingOff get() = (fade?.handoffAt ?: 0) > 0

    fun tick(manualFadeMs: Long, canFade: Boolean, beat: BeatTransition?) {
        val active = fade
        val fadeMs = beat?.durationMs ?: manualFadeMs
        val remaining = primary.duration - primary.currentPosition
        if (!canFade || !primary.playWhenReady) {
            cancel()
            return
        }
        val current = primary.currentMediaItem
        if (active?.handoffAt?.let { it > 0 } == true) {
            if (current == active.next && primary.playbackState == Player.STATE_READY ||
                SystemClock.elapsedRealtime() - active.handoffAt > 1_500) cancel()
            return
        }
        if (fadeMs <= 0) {
            cancel()
            return
        }
        val nextIndex = primary.nextMediaItemIndex
        if (current == null || nextIndex < 0 || primary.duration <= fadeMs * 2 || remaining !in 1..fadeMs + 5_000) {
            cancel()
            return
        }
        val next = primary.getMediaItemAt(nextIndex)
        if (active != null && (active.current != current || active.next != next ||
                active.nextIndex != nextIndex || active.fadeMs != fadeMs || active.beat != beat || active.incoming.playerError != null)) {
            cancel()
            return
        }
        if (active == null) {
            // The main timeline stays authoritative until the second player is ready.
            if (remaining < fadeMs + 400) return
            val incoming = createPlayer()
            fade = Fade(current, next, nextIndex, primary.volume, incoming, fadeMs, beat)
            incoming.volume = 0f
            incoming.setMediaItem(next, beat?.startAtMs ?: 0L)
            incoming.prepare()
            return
        }
        if (!primary.isPlaying || remaining > fadeMs || active.incoming.playbackState != Player.STATE_READY) {
            if (active.started) cancel()
            return
        }
        if (!active.started) {
            active.started = true
            val rate = (primary.playbackParameters.speed * (beat?.tempoRatio ?: 1f)).coerceIn(.5f, 2f)
            active.incoming.playbackParameters = primary.playbackParameters.withSpeed(rate)
            active.incoming.play()
        }
        val progress = (1f - remaining / fadeMs.toFloat()).coerceIn(0f, 1f)
        primary.volume = active.outgoingVolume * (1f - progress)
        active.incoming.volume = active.outgoingVolume * progress
        if (remaining <= 130 && active.incoming.isPlaying) {
            active.handoffAt = SystemClock.elapsedRealtime()
            primary.volume = 0f
            active.incoming.volume = active.outgoingVolume
            primary.seekTo(nextIndex, active.incoming.currentPosition)
        }
    }

    fun cancel() {
        val active = fade ?: return
        fade = null
        primary.volume = active.outgoingVolume
        active.incoming.release()
    }
}
