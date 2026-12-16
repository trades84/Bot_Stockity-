package com.trades84.botstockity

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CandleDetectorInternalFilterTest {
    private fun candle(left: Int, right: Int, top: Int, bottom: Int, bodyTop: Int, bodyBottom: Int,
        bodyMarkerWidthPx: Int = (right - left + 1), temporary: Boolean = false) = DetectedCandle(
        centerX = (left + right) / 2f, leftX = left, rightX = right, direction = "hijau",
        topY = top, bottomY = bottom, bodyTopY = bodyTop, bodyBottomY = bodyBottom,
        openY = bodyBottom, closeY = bodyTop, confidence = 0.9f, clipped = false, temporary = temporary,
        bodyMarkerWidthPx = bodyMarkerWidthPx
    )

    @Test fun countdownCircleMaskRejectsNumberGlyphsButNotNearbyRealCandle() {
        assertTrue(CandleDetector.isInsideCountdownMask(100f, 40, 48, 100, 50, 12, 5))
        assertFalse(CandleDetector.isInsideCountdownMask(82f, 48, 55, 100, 50, 12, 5))
        assertFalse(CandleDetector.isInsideCountdownMask(130f, 48, 55, 100, 50, 12, 5))
        assertFalse(CandleDetector.isInsideCountdownMask(100f, 80, 90, 100, 50, 12, 5))
        // A real candle whose top edge touches the countdown ring must remain valid
        // when the rest of its body/wick extends well into the chart.
        assertFalse(CandleDetector.isInsideCountdownMask(100f, 48, 90, 100, 50, 12, 5))
        assertFalse(CandleDetector.isInsideCountdownMask(100f, 40, 48, null, null, 0, 5))
    }

    @Test fun wickTraceNeverJumpsFourToFifteenPixelsToTimerColumn() {
        for (distance in 4..15) {
            val width = 40; val height = 100
            val pixels = IntArray(width * height) { 0xff141a22.toInt() }
            for (y in 40..50) pixels[y * width + 10] = 0xff00ff00.toInt()
            for (y in 5..39) pixels[y * width + 10 + distance] = 0xff00ff00.toInt()
            val bounds = CandleDetector.traceCandleWick(pixels, width, height, 10f, 40, 50, "hijau", 10 + distance, 0, 90)
            assertEquals("distance=$distance", 40, bounds.top)
            assertEquals("distance=$distance", 50, bounds.bottom)
        }
    }

    @Test fun wickTraceKeepsSameHueWickWithSmallGapsAndRejectsTimerHue() {
        val width = 30; val height = 80
        val pixels = IntArray(width * height) { 0xff141a22.toInt() }
        for (y in 30..40) pixels[y * width + 10] = 0xff00ff00.toInt()
        for (y in 24..27) pixels[y * width + 10] = 0xff00ff00.toInt()
        for (y in 10..20) pixels[y * width + 10] = 0xffc4a75b.toInt()
        val bounds = CandleDetector.traceCandleWick(pixels, width, height, 10f, 30, 40, "hijau", null, 0, 60)
        assertTrue("wick stays near body and does not jump to timer", bounds.top in 24..30)
        assertEquals(40, bounds.bottom)
    }

    @Test fun wickRangeIsLimitedToOneAndAHalfTimesMedianCandleRange() {
        assertEquals(15, CandleDetector.boundedWickRange(100, 10f))
        assertEquals(15, CandleDetector.boundedWickRange(20, 10f))
    }
    @Test fun syntheticPriceTagFindsHorizontalCurrentPriceRowAtRightEdge() {
        val width = 100; val height = 80
        val pixels = IntArray(width * height) { 0xff141a22.toInt() }
        for (y in 38..40) for (x in 65..99) pixels[y * width + x] = 0xffffffff.toInt()
        assertTrue(CandleDetector.findPriceLineY(pixels, width, 77, 10, 70) in 38..40)
    }
    @Test fun syntheticVerticalTimerStrokeIsNotMisclassifiedAsHorizontalBody() {
        val dojiBody = intArrayOf(0, 0, 3, 0, 0)
        val timerStrokeRows = IntArray(80) { 3 }
        assertTrue(CandleDetector.isHorizontalBodyShape(3, dojiBody.count { it >= 3 }, 80))
        assertFalse(CandleDetector.isHorizontalBodyShape(3, timerStrokeRows.count { it >= 3 }, 80))
    }
    @Test fun syntheticBitmapRowsRecognizeHorizontalBodiesNotVerticalWickHeight() {
        // Each value is the number of adjacent colored pixels in one synthetic bitmap row.
        val dojiRows = intArrayOf(0, 0, 3, 0, 0)
        val spinningTopRows = intArrayOf(1, 1, 4, 1, 1)
        val thinBodyRows = intArrayOf(0, 3, 0, 0, 0)
        val longWickRows = IntArray(80) { 1 }
        val timerRows = IntArray(80) { 2 }
        assertTrue(CandleDetector.hasHorizontalBodyMarker(dojiRows))
        assertTrue(CandleDetector.hasHorizontalBodyMarker(spinningTopRows))
        assertTrue(CandleDetector.hasHorizontalBodyMarker(thinBodyRows))
        assertFalse(CandleDetector.hasHorizontalBodyMarker(longWickRows))
        assertFalse(CandleDetector.hasHorizontalBodyMarker(timerRows))
    }
    @Test fun keepsDojiWithThinBodyAndLongWick() {
        val doji = candle(40, 42, 5, 96, 49, 49, bodyMarkerWidthPx = 3)
        val result = CandleDetector.auditInternalCandidates(listOf(doji), 100, null)
        assertEquals(1, result.accepted.size)
        assertTrue(result.rejected.isEmpty())
    }

    @Test fun keepsSpinningTopAndVeryLongWick() {
        val spinningTop = candle(50, 53, 8, 94, 48, 52, bodyMarkerWidthPx = 4)
        val longWick = candle(60, 63, 1, 99, 47, 53, bodyMarkerWidthPx = 4)
        val result = CandleDetector.auditInternalCandidates(listOf(spinningTop, longWick), 100, null)
        assertEquals(2, result.accepted.size)
        assertTrue(result.rejected.isEmpty())
    }

    @Test fun latestRealCandleBesideTimerRemainsLive() {
        val latest = candle(96, 104, 5, 90, 48, 50, bodyMarkerWidthPx = 9)
        val timerStrokeX = 116
        assertFalse(CandleDetector.isConfirmedTimerStrokeCandidate(latest.centerX, 9, timerStrokeX, 4))
        val result = CandleDetector.auditInternalCandidates(listOf(latest), 100, timerStrokeX)
        assertEquals(1, result.accepted.size)
        assertEquals(96, result.accepted.last().leftX)
        assertTrue(result.accepted.single().temporary)
        assertTrue(result.rejected.isEmpty())
    }

    @Test fun rejectsOnlyNarrowStrokeAlignedWithConfirmedTimerX() {
        for (offset in -4..4) {
            assertTrue("timer offset=$offset",
                CandleDetector.isConfirmedTimerStrokeCandidate(100f + offset, 4, 100, 4))
        }
        assertFalse(CandleDetector.isConfirmedTimerStrokeCandidate(112f, 9, 100, 4))
        assertFalse(CandleDetector.isConfirmedTimerStrokeCandidate(105f, 7, 100, 4))
        assertFalse(CandleDetector.isConfirmedTimerStrokeCandidate(100f, 7, null, 4))
    }

    @Test fun tallLiveCandleIsNotRejectedByHeightAlone() {
        val tall = candle(90, 98, 2, 96, 40, 45, bodyMarkerWidthPx = 8)
        val result = CandleDetector.auditInternalCandidates(listOf(tall), 100, 100)
        assertEquals(1, result.accepted.size)
        assertTrue(result.accepted.single().temporary)
        assertTrue(result.rejected.isEmpty())
    }

    @Test fun keepsShortThinWickWithoutBodyMarkerWhenNotTimerAndNotTall() {
        val wick = candle(140, 141, 30, 55, 30, 55, bodyMarkerWidthPx = 0)
        val result = CandleDetector.auditInternalCandidates(listOf(wick), 100, null)
        assertEquals(1, result.accepted.size)
        assertTrue(result.rejected.isEmpty())
    }

    @Test fun acceptedCandlesAreRenumberedAndLastIsLive() {
        val input = listOf(
            candle(10, 13, 30, 42, 34, 38, 4),
            candle(20, 23, 32, 44, 36, 40, 4),
            candle(30, 33, 31, 43, 35, 39, 4),
            candle(40, 40, 5, 95, 5, 95, 0)
        )
        val result = CandleDetector.auditInternalCandidates(input, 100, 40)
        // This audit runs after the bitmap-level strict timer gate; it must not
        // apply a second height/position heuristic to any supplied candidate.
        assertEquals(4, result.accepted.size)
        assertFalse(result.accepted[0].temporary)
        assertFalse(result.accepted[1].temporary)
        assertFalse(result.accepted[2].temporary)
        assertTrue(result.accepted[3].temporary)
    }

    @Test fun emptyInputAndInvalidChartAreSafe() {
        assertTrue(CandleDetector.filterInternalCandidates(emptyList(), 100).isEmpty())
        assertTrue(CandleDetector.filterInternalCandidates(listOf(candle(1, 3, 2, 8, 3, 6)), 0).isEmpty())
    }

    @Test fun tracesYellowGoldLiveWickWithoutFollowingUnrelatedTimerColumn() {
        val width = 30; val height = 80
        val pixels = IntArray(width * height) { 0xff141a22.toInt() }
        for (y in 40..50) pixels[y * width + 10] = 0xff00ff00.toInt()
        for (y in 32..39) pixels[y * width + 10] = 0xffc4a75b.toInt()
        val bounds = CandleDetector.traceCandleWick(
            pixels, width, height, 10f, 40, 50, "hijau", null, 0, 60
        )
        assertEquals("yellow/gold wick must remain attached to live candle", 32, bounds.top)
        assertEquals(50, bounds.bottom)
    }

    @Test fun missingWickTraceReturnsBodyEdgesWithoutNegativeExtent() {
        val width = 24; val height = 80
        val pixels = IntArray(width * height) { 0xff141a22.toInt() }
        for (y in 40..50) pixels[y * width + 10] = 0xff00ff00.toInt()
        val bounds = CandleDetector.traceCandleWick(
            pixels, width, height, 10f, 40, 50, "hijau", null, 0, 60
        )
        assertEquals(40, bounds.top)
        assertEquals(50, bounds.bottom)
        assertFalse(bounds.clippedTop)
        assertFalse(bounds.clippedBottom)
    }

    @Test fun wickSearchLimitDoesNotMarkCandleAsChartClipped() {
        val width = 24; val height = 100
        val pixels = IntArray(width * height) { 0xff141a22.toInt() }
        for (y in 30..50) pixels[y * width + 10] = 0xff00ff00.toInt()
        val bounds = CandleDetector.traceCandleWick(
            pixels, width, height, 10f, 40, 50, "hijau", null, 0, 5
        )
        assertEquals(35, bounds.top)
        assertFalse("search cap is not bitmap clipping", bounds.clippedTop)
        assertFalse(bounds.clippedBottom)
    }

    @Test fun internalCandlesTouchingChartRoiEdgeAreNotDiscardedAsBitmapClipped() {
        assertFalse(CandleDetector.isCandleClipped(
            bitmapEdgeHit = false, chartRoiEdgeHit = true, internalFiltering = true
        ))
        assertTrue(CandleDetector.isCandleClipped(
            bitmapEdgeHit = true, chartRoiEdgeHit = false, internalFiltering = true
        ))
        // Preserve the legacy/default detector behavior exactly.
        assertTrue(CandleDetector.isCandleClipped(
            bitmapEdgeHit = false, chartRoiEdgeHit = true, internalFiltering = false
        ))
    }
}