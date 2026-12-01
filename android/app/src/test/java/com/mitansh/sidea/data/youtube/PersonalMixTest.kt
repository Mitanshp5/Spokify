package com.mitansh.sidea.data.youtube

import java.time.LocalDateTime
import org.junit.Assert.assertEquals
import org.junit.Test

class PersonalMixTest {
    @Test fun periodBoundariesFollowLocalCalendar() {
        val sunday = LocalDateTime.of(2026, 11, 29, 23, 59)
        assertEquals(sunday.plusMinutes(1), PersonalMix.DISCOVER.window(sunday).second)
        assertEquals(sunday.plusMinutes(1), PersonalMix.DAYPART.window(sunday).second)
        assertEquals(sunday.plusMinutes(1).plusDays(4), PersonalMix.RELEASES.window(sunday).second)
        assertEquals("Evening Mix", PersonalMix.DAYPART.titleAt(sunday))
        assertEquals("Late Night Mix", PersonalMix.DAYPART.titleAt(sunday.plusMinutes(1)))
    }
}
