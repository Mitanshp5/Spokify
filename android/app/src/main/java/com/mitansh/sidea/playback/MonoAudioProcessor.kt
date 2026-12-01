package com.mitansh.sidea.playback

import android.content.Context
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor.AudioFormat
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import java.nio.ByteBuffer
import java.nio.ByteOrder

@UnstableApi
internal fun playbackRenderers(context: Context, monoEnabled: () -> Boolean): DefaultRenderersFactory =
    object : DefaultRenderersFactory(context) {
        override fun buildAudioSink(context: Context, enableFloatOutput: Boolean, enableAudioTrackPlaybackParams: Boolean): AudioSink =
            DefaultAudioSink.Builder(context).setAudioProcessors(arrayOf(MonoAudioProcessor(monoEnabled)))
                .setEnableAudioOutputPlaybackParameters(enableAudioTrackPlaybackParams).build()
    }

@UnstableApi
internal class MonoAudioProcessor(private val enabled: () -> Boolean) : BaseAudioProcessor() {
    override fun onConfigure(inputAudioFormat: AudioFormat): AudioFormat =
        if (inputAudioFormat.channelCount == 2 && inputAudioFormat.encoding == C.ENCODING_PCM_16BIT) inputAudioFormat
        else AudioFormat.NOT_SET

    override fun queueInput(inputBuffer: ByteBuffer) {
        if (!inputBuffer.hasRemaining()) return
        val output = replaceOutputBuffer(inputBuffer.remaining()).order(ByteOrder.nativeOrder())
        if (enabled()) {
            val input = inputBuffer.order(ByteOrder.nativeOrder())
            while (input.remaining() >= 4) {
                val average = ((input.short.toInt() + input.short.toInt()) / 2).toShort()
                output.putShort(average).putShort(average)
            }
        }
        output.put(inputBuffer)
        output.flip()
    }
}
