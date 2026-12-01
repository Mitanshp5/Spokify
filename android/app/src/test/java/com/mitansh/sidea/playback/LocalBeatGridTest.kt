package com.mitansh.sidea.playback

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LocalBeatGridTest {
    @Test fun stablePulseGetsARealGrid() {
        val energy = DoubleArray(1_600) { i -> if (i % 50 == 12) 500.0 else 0.0 }
        assertEquals(LocalBeatGrid(500, 120), findLocalBeatGrid(energy))
        assertNull(findLocalBeatGrid(DoubleArray(1_600) { 500.0 }))
    }

    @Test fun matchingTempoGetsAnAlignedFade() {
        assertEquals(BeatTransition(2_280, 60, 1.1f),
            beatTransition(LocalBeatGrid(500, 120), LocalBeatGrid(550, 60), 24_400))
        assertNull(beatTransition(LocalBeatGrid(500, 120), LocalBeatGrid(750, 60), 24_400))
    }
}
