package com.trades84.botstockity

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CandleDetectorGeometryTest {
    @Test fun rejectsOnePixelTimerLine() {
        assertFalse(isValidCandleCandidateGeometry(
            groupWidth = 1,
            verticalSpan = 650,
            roiHeight = 800,
            bodyRows = 650
        ))
    }

    @Test fun rejectsTallNarrowTimerLineEvenWhenItHasContinuousColor() {
        assertFalse(isValidCandleCandidateGeometry(
            groupWidth = 4,
            verticalSpan = 650,
            roiHeight = 800,
            bodyRows = 640
        ))
    }

    @Test fun acceptsNormalCandleBodyGeometry() {
        assertTrue(isValidCandleCandidateGeometry(
            groupWidth = 11,
            verticalSpan = 95,
            roiHeight = 800,
            bodyRows = 42
        ))
    }

    @Test fun rejectsColorGroupWithoutBodySupport() {
        assertFalse(isValidCandleCandidateGeometry(
            groupWidth = 9,
            verticalSpan = 110,
            roiHeight = 800,
            bodyRows = 0
        ))
    }

    @Test fun rejectsCandleBodyNarrowerThanMedianWidthThreshold() {
        assertFalse(isValidCandleCandidateGeometry(
            groupWidth = 2,
            verticalSpan = 90,
            roiHeight = 800,
            bodyRows = 12
        ))
    }

    @Test fun rejectsTimerLineCoveringMoreThanSeventyPercentOfChart() {
        assertTrue(isTimerLineCandidate(groupWidth = 2, verticalSpan = 600, roiHeight = 800))
        assertFalse(isTimerLineCandidate(groupWidth = 5, verticalSpan = 760, roiHeight = 800))
    }

    @Test fun rejectsCandleRangeAboveFourTimesMedian() {
        assertFalse(isCandleRangeReasonable(verticalSpan = 401, roiHeight = 800, medianRange = 100))
        assertTrue(isCandleRangeReasonable(verticalSpan = 300, roiHeight = 800, medianRange = 100))
    }

    @Test fun rejectsCandleTallerThanSixtyPercentOfChart() {
        assertFalse(isCandleRangeReasonable(verticalSpan = 490, roiHeight = 800, medianRange = 200))
    }
}
