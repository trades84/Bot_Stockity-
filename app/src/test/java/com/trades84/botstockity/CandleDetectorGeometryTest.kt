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
}
