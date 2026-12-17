package com.trades84.botstockity

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class Stage6EngineTest {
    private val alignedBuy = listOf(1.0, 1.0, 1.0, 1.0, -0.1, -0.1)
    private val alignedSell = alignedBuy.map { -it }

    @Test fun weightedScoreAndBuySellAreConsistent() {
        val r = Stage6Engine.evaluate(alignedBuy, true, 30)
        assertEquals(0.725, r.score, 1e-12)
        assertEquals(50.0 + r.score * 50.0, r.buy, 1e-12)
        assertEquals(100.0 - r.buy, r.sell, 1e-12)
        assertEquals(abs(r.buy - r.sell), r.difference, 1e-12)
        assertEquals("BUY", r.signal)
    }

    @Test fun mirrorMustReverseScoreAndSignal() {
        val a = Stage6Engine.evaluate(alignedBuy, true, 30)
        val b = Stage6Engine.evaluate(alignedSell, true, 30)
        assertEquals(-a.score, b.score, 1e-12)
        assertEquals("SELL", b.signal)
        assertEquals(a.buy, b.sell, 1e-12)
        assertEquals(a.sell, b.buy, 1e-12)
    }

    @Test fun waitWhenMarketFilterDoesNotPass() {
        val r = Stage6Engine.evaluate(alignedBuy, false, 30)
        assertEquals("WAIT", r.signal)
        assertEquals("Market Filter tidak Lolos", r.waitReason)
    }

    @Test fun waitWhenBuyTimerIsUnreadableOrTooShort() {
        val unreadable = Stage6Engine.evaluate(alignedBuy, true, null)
        assertEquals("Waktu beli tidak terbaca", unreadable.waitReason)
        val short = Stage6Engine.evaluate(alignedBuy, true, 9)
        assertEquals("Sisa waktu beli < 10 dtk (minimum 10 dtk)", short.waitReason)
        val boundary = Stage6Engine.evaluate(alignedBuy, true, 9)
        assertEquals("WAIT", boundary.signal)
        val atMinimum = Stage6Engine.evaluate(alignedBuy, true, 10)
        assertEquals("BUY", atMinimum.signal)
        val ready = Stage6Engine.evaluate(alignedBuy, true, 30)
        assertEquals("BUY", ready.signal)
    }

    @Test fun configurableMinimumBuyTimeCanBeChangedOrDisabled() {
        val defaultWait = Stage6Engine.evaluate(alignedBuy, true, 4)
        assertEquals("WAIT", defaultWait.signal)
        assertEquals("Sisa waktu beli < 10 dtk (minimum 10 dtk)", defaultWait.waitReason)

        val fiveSecondGate = Stage6Engine.evaluate(alignedBuy, true, 4, minimumBuySeconds = 5)
        assertEquals("WAIT", fiveSecondGate.signal)
        val fiveSecondBoundary = Stage6Engine.evaluate(alignedBuy, true, 5, minimumBuySeconds = 5)
        assertEquals("BUY", fiveSecondBoundary.signal)

        val disabledGate = Stage6Engine.evaluate(alignedBuy, true, 1, minimumBuySeconds = 0)
        assertEquals("BUY", disabledGate.signal)
        val unreadableTimerStillWaits = Stage6Engine.evaluate(alignedBuy, true, null, minimumBuySeconds = 0)
        assertEquals("WAIT", unreadableTimerStillWaits.signal)
        assertEquals("Waktu beli tidak terbaca", unreadableTimerStillWaits.waitReason)
    }

    @Test fun configurableMinimumBuyTimeMustStayWithinZeroToFiftyNine() {
        try {
            Stage6Engine.evaluate(alignedBuy, true, 30, minimumBuySeconds = 60)
            throw AssertionError("Nilai di luar rentang harus ditolak")
        } catch (_: IllegalArgumentException) {
            // Expected.
        }
    }

    @Test fun waitWhenScoreDoesNotReachThreshold() {
        val r = Stage6Engine.evaluate(List(6) { 0.1 }, true, 30)
        assertEquals("WAIT", r.signal)
        assertTrue(r.waitReason.contains("ambang"))
    }

    @Test fun configurableDifferenceUsesTenPointThresholdWithoutChangingDefault() {
        val balancedBuy = List(6) { 0.1 }
        val defaultResult = Stage6Engine.evaluate(balancedBuy, true, 30)
        val tenPointResult = Stage6Engine.evaluate(balancedBuy, true, 30, minimumDifferencePoints = 10)
        val tenPointSell = Stage6Engine.evaluate(List(6) { -0.1 }, true, 30, minimumDifferencePoints = 10)

        assertEquals("WAIT", defaultResult.signal)
        assertEquals(10.0, tenPointResult.difference, 1e-12)
        assertEquals("BUY", tenPointResult.signal)
        assertEquals("SELL", tenPointSell.signal)
    }

    @Test fun configurableDifferenceMustStayWithinOneToFiftyPoints() {
        try {
            Stage6Engine.evaluate(List(6) { 0.1 }, true, 30, minimumDifferencePoints = 0)
            throw AssertionError("Nilai di luar rentang harus ditolak")
        } catch (_: IllegalArgumentException) {
            // Expected.
        }
    }

    @Test fun waitWhenFewerThanFourFactorsAgree() {
        val onlyThreeBuy = listOf(1.0, 1.0, 1.0, -0.01, -0.01, -0.01)
        val r = Stage6Engine.evaluate(onlyThreeBuy, true, 30)
        assertTrue(r.score >= Stage6Engine.BUY_THRESHOLD)
        assertEquals("WAIT", r.signal)
        assertEquals("Faktor searah BUY kurang dari 4/6", r.waitReason)
    }

    @Test fun csvEscapesCommaQuoteAndNewline() {
        assertEquals("\"Crypto, IDX\"", Stage6Engine.csvEscape("Crypto, IDX"))
        assertEquals("\"A\"\"B\"", Stage6Engine.csvEscape("A\"B"))
        assertEquals("plain", Stage6Engine.csvEscape("plain"))
    }
    @Test fun csvRowPreservesColumnsAndEscapesQuotedMarketName() {
        val row = Stage6Engine.csvRow(listOf("SCAN", "id-1", "Crypto, IDX", "WAIT", "reason with \"quote\""))
        assertEquals("SCAN,id-1,\"Crypto, IDX\",WAIT,\"reason with \"\"quote\"\"\"", row)
    }


}
