package com.trades84.botstockity

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MarketParserTest {
    @Test fun firstVisibleForexMarketWinsOverStaleCryptoText() {
        val parsed = MarketParser.parse(listOf(
            "EUR/USD 80%",
            "Crypto IDX 83%"
        ))
        assertEquals("EUR/USD", parsed?.market)
        assertEquals("80%", parsed?.payout)
    }

    @Test fun firstVisibleCryptoMarketWinsOverStaleForexText() {
        val parsed = MarketParser.parse(listOf(
            "Crypto IDX 83%",
            "EUR/USD (OTC) 80%"
        ))
        assertEquals("Crypto IDX", parsed?.market)
        assertEquals("83%", parsed?.payout)
    }

    @Test fun marketAndPayoutCanBeOnAdjacentLines() {
        val parsed = MarketParser.parse(listOf("EUR/USD", "80%", "Crypto IDX", "83%"))
        assertEquals("EUR/USD", parsed?.market)
        assertEquals("80%", parsed?.payout)
    }

    @Test fun payoutIsNotBorrowedFromPreviousMarket() {
        val parsed = MarketParser.parse(listOf("80%", "Crypto IDX"))
        assertNull(parsed)
    }

    @Test fun currentForexOtcMarketIsRecognized() {
        val parsed = MarketParser.parse(listOf("GBP/JPY (OTC) 81%"))
        assertEquals("GBP/JPY (OTC)", parsed?.market)
        assertEquals("81%", parsed?.payout)
    }

    @Test fun differentIdxMarketIsRecognizedWithoutCryptoPriority() {
        val parsed = MarketParser.parse(listOf("Volatility IDX 86%"))
        assertEquals("Volatility IDX", parsed?.market)
        assertEquals("86%", parsed?.payout)
    }
}
