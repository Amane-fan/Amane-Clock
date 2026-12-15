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
    @Test fun duplicateDeliveryIsIgnored() {
        val task = countdown("午休", 1000, 0, 500)
        val alert = task.deliver(task.token, 1000)!!
        assertNull(alert.deliver(task.token, 1001))
    }
    @Test fun silentMediaForcesVibration() {
        assertEquals(Output.VIBRATE, countdown("午休", 1000, 0, 0).output(0, true))
    }
    @Test fun privateTimerNeverChoosesSpeaker() {
        val t = countdown("午休", 1000, 0, 0).copy(privateOnly = true)
        assertEquals(Output.VIBRATE, t.output(5, false))
        assertEquals(Output.HEADSET, t.output(5, true))
    }
    @Test fun selectionSurvivesDelivery() {
        val task = countdown("午休", 1, 0, 1).copy(tone = "content://music/1")
        assertEquals("content://music/1", task.deliver(task.token, 1)!!.tone)
    }
    @Test fun snoozeRejectsOldDismissal() {
        val t = countdown("午休", 1000, 0, 0).tick(1000)
        val later = t.snooze(1200, 1500)
        assertEquals(300000L, later.left(1200))
        assertNotEquals(t.token, later.token)
        assertFalse(later.ringing)
    }
}
