package com.trades84.botstockity

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ExternalMarketParserTest {
    @Test fun preservesLegacyCryptoMarketAndPayoutRead() {
        assertEquals(
            MarketInfo("Crypto IDX", "83%"),
            ExternalMarketParser.parse(listOf("Crypto IDX", "83%"))
        )
    }

    @Test fun preservesLegacyForexPairAndOtcRead() {
        assertEquals(
            MarketInfo("GBP/CHF (OTC)", "80%"),
            ExternalMarketParser.parse(listOf("GBP/CHF (OTC) 80%"))
        )
    }

    @Test fun doesNotBorrowPayoutFromUnrelatedLaterLine() {
        assertNull(ExternalMarketParser.parse(listOf("Ethereum (OTC)", "Payout 80%")))
    }
}
