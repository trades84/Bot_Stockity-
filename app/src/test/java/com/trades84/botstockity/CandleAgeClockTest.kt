package com.trades84.botstockity

import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.Calendar

class CandleAgeClockTest {
    private fun timestamp(minute: Int, second: Int): Long =
        Calendar.getInstance().apply {
            set(Calendar.YEAR, 2026)
            set(Calendar.MONTH, Calendar.DECEMBER)
            set(Calendar.DAY_OF_MONTH, 9)
            set(Calendar.HOUR_OF_DAY, 19)
            set(Calendar.MINUTE, minute)
            set(Calendar.SECOND, second)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis

    @Test fun m5AgeAtSecondsAcrossAllFiveMinutePositions() {
        for (minute in 0..4) {
            for (second in listOf(1, 30, 45)) {
                assertEquals(minute * 60 + second,
                    CandleAgeClock.ageSeconds(timestamp(minute, second), 300))
            }
        }
    }

    @Test fun m1AgeIsCurrentSecond() {
        for (minute in 0..4) {
            for (second in listOf(1, 30, 45)) {
                assertEquals(second,
                    CandleAgeClock.ageSeconds(timestamp(minute, second), 60))
            }
        }
    }

    @Test fun m5AgeImmediatelyAfterFiveMinuteBoundaryIsSevenSeconds() {
        assertEquals(7, CandleAgeClock.ageSeconds(timestamp(55, 7), 300))
    }

    @Test fun suppliedScanFixtureTime19_49_01Is241SecondsForM5() {
        assertEquals(241, CandleAgeClock.ageSeconds(timestamp(49, 1), 300))
    }

    @Test fun suppliedScanFixtureTime19_49_14Is254SecondsForM5() {
        assertEquals(254, CandleAgeClock.ageSeconds(timestamp(49, 14), 300))
    }
}
