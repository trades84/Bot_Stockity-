package com.trades84.botstockity

import org.junit.Assert.assertEquals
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
        assertEquals(old.signal, external.signal)
        assertEquals(old.buy, external.buy, 1e-12)
    }

    @Test fun selectedOptionalFactorsAreIncludedInWeightedScore() {
        val names = listOf("Trend", "Price Action", "RSI (14)", "MACD (12,26,9)")
        val values = names.associateWith { 1.0 }
        val result = ExternalFactorSignalEngine.evaluateSelected(values, names, true, 30, 15)
        assertEquals("BUY", result.signal)
        assertEquals(1.0, result.score, 1e-12)
        assertEquals(4, result.buyAlignedFactors)
    }

    @Test fun selectedFactorsStillRespectMarketFilterAndTimer() {
        val names = listOf("Trend", "Price Action", "RSI (14)", "ADX (14)")
        val values = names.associateWith { 1.0 }
        assertEquals("Market Filter tidak Lolos",
            ExternalFactorSignalEngine.evaluateSelected(values, names, false, 30, 15).waitReason)
        assertEquals("Waktu beli tersisa kurang dari 10 detik",
            ExternalFactorSignalEngine.evaluateSelected(values, names, true, 9, 15).waitReason)
    }
}
