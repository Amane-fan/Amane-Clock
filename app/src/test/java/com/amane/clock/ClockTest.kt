package com.amane.clock

import org.junit.Assert.*
import org.junit.Test

class ClockTest {
    @Test fun shortCountdownEndsOnce() {
        val timer = countdown("午休", 10000, 500, 100000)
        assertEquals(1000L, timer.left(9500))
        assertEquals(110000L, timer.end)
        val result = timer.tick(10500)
        assertTrue(result.ringing)
        assertEquals(result, result.tick(11000))
    }
}
