package com.trades84.botstockity

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class Stage6SelectedFactorsTest {
    @Test fun defaultSixFactorSelectionPreservesLegacyResultExactly() {
        val names = listOf("Trend", "Price Action", "Support / Resistance", "Momentum", "Candlestick", "Bollinger + EMA")
        val strengths = listOf(0.8, 0.7, 0.6, 0.5, 0.4, 0.3)
        val map = names.zip(strengths).toMap()
        val legacy = Stage6Engine.evaluate(strengths, true, 45)
        val selected = Stage6Engine.evaluateSelected(map, names, true, 45)
        assertEquals(legacy, selected)
    }

    @Test fun fourAndFiveFactorSelectionsAreAcceptedAndRemainBounded() {
        val values = mapOf(
            "Trend" to 0.8, "Price Action" to 0.7, "RSI (14)" to 0.6,
            "MACD (12,26,9)" to 0.5, "ADX (14)" to -0.2
        )
        val four = Stage6Engine.evaluateSelected(values,
            listOf("Trend", "Price Action", "RSI (14)", "MACD (12,26,9)"), true, 45)
        val five = Stage6Engine.evaluateSelected(values,
            listOf("Trend", "Price Action", "RSI (14)", "MACD (12,26,9)", "ADX (14)"), true, 45)
        listOf(four, five).forEach {
            assertTrue(it.score in -1.0..1.0)
            assertTrue(it.buy in 0.0..100.0)
            assertTrue(it.sell in 0.0..100.0)
            assertEquals(100.0, it.buy + it.sell, 1e-9)
        }
    }

    @Test(expected = IllegalArgumentException::class)
    fun fewerThanFourFactorsAreRejected() {
        Stage6Engine.evaluateSelected(mapOf("Trend" to 0.5),
            listOf("Trend"), true, 45)
    }
}
