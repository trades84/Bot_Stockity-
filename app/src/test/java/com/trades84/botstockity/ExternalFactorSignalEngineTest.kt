package com.trades84.botstockity

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ExternalFactorSignalEngineTest {
    @Test fun defaultSixFactorsKeepLegacyWeightsAndDecision() {
        val values = linkedMapOf(
            "Trend" to 1.0, "Price Action" to 1.0, "Support / Resistance" to 1.0,
            "Momentum" to 1.0, "Candlestick" to -0.1, "Bollinger + EMA" to -0.1
        )
        val old = Stage6Engine.evaluate(values.values.toList(), true, 30)
        val external = ExternalFactorSignalEngine.evaluateSelected(values, ExternalFactorSignalEngine.DEFAULT_FACTOR_NAMES, true, 30, 15)
        assertEquals(old.score, external.score, 1e-12)
        assertEquals(old.buy, external.buy, 1e-12)
        assertEquals(old.sell, external.sell, 1e-12)
        assertEquals(old.difference, external.difference, 1e-12)
        assertEquals(old.signal, external.signal)
        assertEquals(old.waitReason, external.waitReason)
        assertEquals(old.buyAlignedFactors, external.buyAlignedFactors)
        assertEquals(old.sellAlignedFactors, external.sellAlignedFactors)
        assertEquals(old.nonNeutralFactors, external.nonNeutralFactors)
    }

    @Test fun selectedOptionalFactorsAreIncludedInWeightedScore() {
        val names = listOf("Trend", "Price Action", "RSI (14)", "MACD (12,26,9)")
        val values = names.associateWith { 1.0 }
        val result = ExternalFactorSignalEngine.evaluateSelected(values, names, true, 30, 15)
        assertEquals("BUY", result.signal)
        assertEquals(1.0, result.score, 1e-12)
        assertEquals(4, result.buyAlignedFactors)
        assertEquals(setOf("Trend", "Price Action", "RSI (14)", "MACD (12,26,9)"), result.factorWeights.keys)
        assertEquals(100.0, result.factorWeights.values.sum(), 1e-10)
        assertEquals(33.3333333333, result.factorWeights.getValue("Trend"), 1e-8)
        assertEquals(20.0, result.factorWeights.getValue("RSI (14)"), 1e-10)
    }

    @Test fun selectedFactorsStillRespectMarketFilterAndTimer() {
        val names = listOf("Trend", "Price Action", "RSI (14)", "ADX (14)")
        val values = names.associateWith { 1.0 }
        assertEquals("Market Filter tidak Lolos",
            ExternalFactorSignalEngine.evaluateSelected(values, names, false, 30, 15).waitReason)
        assertEquals("Waktu beli tersisa kurang dari 10 detik",
            ExternalFactorSignalEngine.evaluateSelected(values, names, true, 9, 15).waitReason)
    }
    @Test fun supportsEverySelectionSizeFromFourThroughSix() {
        val names = ExternalFactorSignalEngine.ALL_FACTOR_NAMES
        for (count in 4..6) {
            val selected = names.take(count)
            val values = selected.associateWith { 0.75 }
            val result = ExternalFactorSignalEngine.evaluateSelected(values, selected, true, 30, 15)
            assertEquals(count, result.buyAlignedFactors)
            assertEquals("BUY", result.signal)
            assertEquals(count, result.factorWeights.size)
            assertEquals(100.0, result.factorWeights.values.sum(), 1e-10)
        }
    }

    @Test fun optionalIndicatorsExposeAllFourConfiguredPeriods() {
        val candles = (0 until 60).map { index ->
            val close = 200 - index * 0.7 + kotlin.math.sin(index / 2.0) * 3.0
            DetectedCandle(
                centerX = index.toFloat(), leftX = index, rightX = index + 1,
                direction = "RED", topY = (-close + 2).toInt(), bottomY = (-close - 2).toInt(),
                bodyTopY = (-close + 1).toInt(), bodyBottomY = (-close - 1).toInt(),
                openY = (-close + 1).toInt(), closeY = (-close - 1).toInt(),
                confidence = 1f, clipped = false, temporary = false,
                topYPrecise = -close + 2, bottomYPrecise = -close - 2,
                openYPrecise = -close + 1, closeYPrecise = -close - 1
            )
        }
        val readings = ExternalOptionalFactorAnalysis.evaluate(candles)
        assertEquals(setOf("RSI (14)", "MACD (12,26,9)", "Stochastic (14,3,3)", "ADX (14)"), readings.keys)
        assertTrue(readings.values.all { it.strength.isFinite() && it.strength in -1.0..1.0 })
        assertTrue(readings.getValue("RSI (14)").detail.contains("RSI(14)"))
        assertTrue(readings.getValue("MACD (12,26,9)").detail.contains("MACD(12,26,9)"))
        assertTrue(readings.getValue("Stochastic (14,3,3)").detail.contains("Stochastic(14,3,3)"))
        assertTrue(readings.getValue("ADX (14)").detail.contains("ADX(14)"))
    }

}
