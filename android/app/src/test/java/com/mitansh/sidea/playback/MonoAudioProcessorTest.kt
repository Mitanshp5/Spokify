package com.mitansh.sidea.playback

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.Assert.assertEquals
import org.junit.Test

class MonoAudioProcessorTest {
    @Test fun processesStereoAndHandlesEmptyPipelineBuffers() {
        var mono = false
        val processor = MonoAudioProcessor { mono }
        processor.configure(AudioProcessor.AudioFormat(48_000, 2, C.ENCODING_PCM_16BIT))
        processor.flush()
        processor.queueInput(AudioProcessor.EMPTY_BUFFER)
        assertEquals(0, processor.output.remaining())

        fun frame(left: Int, right: Int): Pair<Int, Int> {
            val source = ByteBuffer.allocateDirect(4).order(ByteOrder.nativeOrder())
            source.putShort(left.toShort()).putShort(right.toShort()).flip()
            processor.queueInput(source)
            val output = processor.output.order(ByteOrder.nativeOrder())
            return output.short.toInt() to output.short.toInt()
        }
        assertEquals(2_000 to -1_000, frame(2_000, -1_000))
        mono = true
        assertEquals(500 to 500, frame(2_000, -1_000))
        processor.queueInput(AudioProcessor.EMPTY_BUFFER)
        assertEquals(0, processor.output.remaining())
    }
}
