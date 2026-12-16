package com.trades84.botstockity

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CandleDetectorInternalFilterTest {
    private fun candle(
        left: Int,
        right: Int,
        top: Int,
        bottom: Int,
        bodyTop: Int,
        bodyBottom: Int,
        temporary: Boolean = false
    ) = DetectedCandle(
        centerX = (left + right) / 2f,
        leftX = left,
        rightX = right,
        direction = "hijau",
        topY = top,
        bottomY = bottom,
        bodyTopY = bodyTop,
        bodyBottomY = bodyBottom,
        openY = bodyBottom,
        closeY = bodyTop,
        confidence = 0.9f,
        clipped = false,
        temporary = temporary
    )

    @Test fun keepsValidCandleAndMarksOriginalLastAsLive() {
        val input = listOf(
            candle(10, 13, 30, 42, 34, 38),
            candle(20, 23, 32, 44, 36, 40),
            candle(30, 33, 31, 43, 35, 39)
        )
        val result = CandleDetector.filterInternalCandidates(input, 100)
        assertEquals(3, result.size)
        assertFalse(result[0].temporary)
        assertFalse(result[1].temporary)
        assertTrue(result[2].temporary)
    }

    @Test fun rejectsNarrowTimerLineSpanningChart() {
        val valid = listOf(
            candle(10, 13, 30, 42, 34, 38),
            candle(20, 23, 32, 44, 36, 40),
            candle(30, 33, 31, 43, 35, 39)
        )
        val timer = candle(40, 40, 5, 90, 5, 90)
        val result = CandleDetector.filterInternalCandidates(valid + timer, 100)
        assertEquals(3, result.size)
    }

    @Test fun rejectsCandidateWithoutBodySupport() {
        val valid = listOf(
            candle(10, 13, 30, 42, 34, 38),
            candle(20, 23, 32, 44, 36, 40),
            candle(30, 33, 31, 43, 35, 39)
        )
        val noBody = candle(40, 43, 32, 44, 32, 32)
        assertEquals(3, CandleDetector.filterInternalCandidates(valid + noBody, 100).size)
    }

    @Test fun rejectsCandidateAboveSixtyPercentChartHeight() {
        val valid = listOf(
            candle(10, 13, 30, 42, 34, 38),
            candle(20, 23, 32, 44, 36, 40),
            candle(30, 33, 31, 43, 35, 39)
        )
        val tall = candle(40, 43, 10, 80, 40, 45)
        assertEquals(3, CandleDetector.filterInternalCandidates(valid + tall, 100).size)
    }

    @Test fun rejectsCandidateOverFourTimesMedianRange() {
        val valid = listOf(
            candle(10, 13, 30, 42, 34, 38),
            candle(20, 23, 32, 44, 36, 40),
            candle(30, 33, 31, 43, 35, 39)
        )
        val outlier = candle(40, 43, 20, 50, 22, 48)
        assertEquals(3, CandleDetector.filterInternalCandidates(valid + outlier, 200).size)
    }

    @Test fun emptyInputAndInvalidChartAreSafe() {
        assertTrue(CandleDetector.filterInternalCandidates(emptyList(), 100).isEmpty())
        assertTrue(CandleDetector.filterInternalCandidates(listOf(candle(1, 3, 2, 8, 3, 6)), 0).isEmpty())
    }
}
