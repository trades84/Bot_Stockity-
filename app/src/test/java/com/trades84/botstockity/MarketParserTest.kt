package com.trades84.botstockity

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MarketParserTest {
    @Test fun activeCryptoIdxWinsOverStaleForexAndUsesItsOwnPayout() {
        val parsed = MarketParser.parse(listOf(
            "EUR/USD (OTC)",
            "80%",
            "Crypto IDX 83%"
        ))
        assertEquals("Crypto IDX", parsed?.market)
        assertEquals("83%", parsed?.payout)
    }

    @Test fun forexMarketUsesItsNearbyPayoutAndDoesNotBorrowOtherMarketOtc() {
        val parsed = MarketParser.parse(listOf(
            "EUR/USD",
            "82%",
            "OTC",
            "Crypto IDX 83%"
        ))
        assertEquals("Crypto IDX", parsed?.market)
        assertEquals("83%", parsed?.payout)
    }

    @Test fun noPayoutNearSelectedMarketIsRejectedRatherThanUsingStalePayout() {
        val parsed = MarketParser.parse(listOf(
            "EUR/USD (OTC)",
            "80%",
            "Crypto IDX"
        ))
        assertNull(parsed)
    }

    @Test fun activeCryptoIdxUsesPayoutOnFollowingVisibleLine() {
        val parsed = MarketParser.parse(listOf("EUR/USD (OTC)", "80%", "Crypto IDX", "83%"))
        assertEquals("Crypto IDX", parsed?.market)
        assertEquals("83%", parsed?.payout)
    }

    @Test fun currentForexMarketCanStillBeRecognized() {
        val parsed = MarketParser.parse(listOf("GBP/JPY (OTC)", "81%"))
        assertEquals("GBP/JPY (OTC)", parsed?.market)
        assertEquals("81%", parsed?.payout)
    }
}
