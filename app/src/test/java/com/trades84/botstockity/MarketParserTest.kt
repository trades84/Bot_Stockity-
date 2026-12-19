package com.trades84.botstockity

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MarketParserTest {
    @Test fun parsesRequiredMarketChipFixturesExactly() {
        val fixtures = listOf(
            "Crypto IDX 82%" to MarketInfo("Crypto IDX", "82%"),
            "Bitcoin (OTC) 80%" to MarketInfo("Bitcoin (OTC)", "80%"),
            "Ethereum (OTC) 80%" to MarketInfo("Ethereum (OTC)", "80%"),
            "GBP/CHF (OTC) 80%" to MarketInfo("GBP/CHF (OTC)", "80%"),
            "EUR/CHF 80%" to MarketInfo("EUR/CHF", "80%")
        )
        fixtures.forEach { (raw, expected) ->
            assertEquals(raw, expected, MarketParser.parseChip(raw))
        }
    }

    @Test fun removesLeadingIconOcrArtifactsFromDifferentMarketNames() {
        val fixtures = listOf(
            "L FC Barcelona T... 80%" to MarketInfo("FC Barcelona T...", "80%"),
            "L Pancake Swap (... 80%" to MarketInfo("Pancake Swap (...", "80%"),
            "SSolana (OTC) 80%" to MarketInfo("Solana (OTC)", "80%"),
            "o CHF/JPY (OTC) 80%" to MarketInfo("CHF/JPY (OTC)", "80%"),
            "L B Bitcoin (OTC) 80%" to MarketInfo("Bitcoin (OTC)", "80%"),
            "E NZD/USD (OTC) 80%" to MarketInfo("NZD/USD (OTC)", "80%"),
            "+ GBP/CHF (OTC) 80%" to MarketInfo("GBP/CHF (OTC)", "80%"),
            "E Solana (OTC) 80%" to MarketInfo("Solana (OTC)", "80%"),
            "N GBPJPY (OTC) 80%" to MarketInfo("GBP/JPY (OTC)", "80%"),
            "Se EUR/GBP (OTC) 80%" to MarketInfo("EUR/GBP (OTC)", "80%"),
            "X:. AUD/CAD (OTC) 80%" to MarketInfo("AUD/CAD (OTC)", "80%"),
            "N + GBP/CHF (OTC) 80%" to MarketInfo("GBP/CHF (OTC)", "80%")
        )
        fixtures.forEach { (raw, expected) ->
            assertEquals(raw, expected, MarketParser.parseChip(raw))
        }
    }

    @Test fun parsesOneChipSplitAcrossMultipleLines() {
        assertEquals(
            MarketInfo("GBP/CHF (OTC)", "80%"),
            MarketParser.parseChip("GBP/CHF\n(OTC)\n80%")
        )
    }

    @Test fun collapsesRepeatedWhitespaceWithoutChangingMarketName() {
        assertEquals(
            MarketInfo("GBP/CHF (OTC)", "80%"),
            MarketParser.parseChip("  GBP/CHF   ( OTC )    80 % ")
        )
    }

    @Test fun rejectsMissingPayoutInsteadOfBorrowingAnotherValue() {
        assertNull(MarketParser.parseChip("Ethereum (OTC)"))
        assertNull(MarketParser.parseChip("Ethereum (OTC)\nPayout 80%"))
        assertNull(MarketParser.parseChip("GBP/CHF (OTC)"))
    }

    @Test fun rejectsPayoutOnlyOrUnrelatedPayoutLabel() {
        assertNull(MarketParser.parseChip("80%"))
        assertNull(MarketParser.parseChip("Payout 80%"))
        assertNull(MarketParser.parseChip("Ethereum Payout 80%"))
    }

    @Test fun acceptsUnlistedStructuredMarketName() {
        assertEquals(
            MarketInfo("Silver Spot 2026", "84%"),
            MarketParser.parseChip("Silver Spot 2026 84%")
        )
    }

    @Test fun normalizesOtcSpacingAndCase() {
        assertEquals(
            MarketInfo("Ethereum (OTC)", "80%"),
            MarketParser.parseChip("Ethereum ( otc ) 80%")
        )
    }
}
