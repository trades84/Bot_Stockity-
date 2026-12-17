package com.trades84.botstockity

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.max
import kotlin.math.min

class OptionalFactorAnalysisTest {
    private fun candles(closes: List<Double>): List<DetectedCandle> = closes.mapIndexed { index, close ->
        val previous = closes.getOrElse(index - 1) { close }
        val open = previous
        val high = max(open, close) + 0.6
        val low = min(open, close) - 0.6
        DetectedCandle(
            centerX = index * 8f, leftX = index * 8 - 2, rightX = index * 8 + 2,
            direction = if (close >= open) "hijau" else "merah",
            topY = -high.toInt(), bottomY = -low.toInt(),
            bodyTopY = -max(open, close).toInt(), bodyBottomY = -min(open, close).toInt(),
            openY = -open.toInt(), closeY = -close.toInt(),
            confidence = 1f, clipped = false, temporary = false,
            topYPrecise = -high, bottomYPrecise = -low,
            bodyTopYPrecise = -max(open, close), bodyBottomYPrecise = -min(open, close),
            openYPrecise = -open, closeYPrecise = -close
        )
    }

    @Test fun allFourIndicatorsReturnComplementaryPercentagesAndDocumentedNames() {
        val prices = (0 until 70).map { 100.0 + it * 0.8 + kotlin.math.sin(it * 0.7) * 0.3 }
        val result = OptionalFactorAnalysis.evaluate(candles(prices))
        assertEquals(setOf("RSI (14)", "MACD (12,26,9)", "Stochastic (14,3,3)", "ADX (14)"), result.keys)
        result.forEach { (name, value) ->
            assertTrue("$name strength finite", value.strength.isFinite())
            assertTrue("$name strength bounded", value.strength in -1.0..1.0)
            assertTrue("$name BUY bounded", value.buy in 0..100)
            assertTrue("$name SELL bounded", value.sell in 0..100)
            assertEquals("$name percentages sum to 100", 100, value.buy + value.sell)
            assertTrue("$name rules documented in detail", value.detail.isNotBlank() && value.detail.contains("Aturan:"))
        }
    }

    @Test fun directionalIndicatorsRespondToReversedSyntheticSeries() {
        val rising = (0 until 80).map { 100.0 + it * 0.7 + kotlin.math.sin(it * 0.4) * 0.15 }
        val falling = rising.map { 300.0 - it }
        val up = OptionalFactorAnalysis.evaluate(candles(rising))
        val down = OptionalFactorAnalysis.evaluate(candles(falling))
        assertTrue("MACD rising histogram leans BUY", up.getValue("MACD (12,26,9)").strength > 0.0)
        assertTrue("MACD falling histogram leans SELL", down.getValue("MACD (12,26,9)").strength < 0.0)
        assertTrue("ADX +DI direction leans BUY in rising series", up.getValue("ADX (14)").strength > 0.0)
        assertTrue("ADX -DI direction leans SELL in falling series", down.getValue("ADX (14)").strength < 0.0)
    }

    @Test fun insufficientHistoryReturnsNeutralInsteadOfInventingSignal() {
        val result = OptionalFactorAnalysis.evaluate(candles((0 until 12).map { 100.0 + it }))
        assertTrue(result.values.all { it.strength == 0.0 })
        assertTrue(result.values.all { it.detail.contains("data kurang") })
    }
}
