package com.trades84.botstockity

import org.junit.Assert.*
import org.junit.Test

class MiniChipRulesTest {
    @Test fun signalLabels() {
        assertEquals("BUY 78", MiniChipRules.signalLabel("BUY", 78.9, false, false))
        assertEquals("SELL 64", MiniChipRules.signalLabel("SELL", 64.8, false, false))
        assertEquals("WAIT", MiniChipRules.signalLabel("WAIT", 0.0, false, false))
        assertEquals("WAIT • TERLAMBAT", MiniChipRules.signalLabel("WAIT", 0.0, true, false))
        assertEquals("belum SCAN", MiniChipRules.signalLabel("", 0.0, false, true))
    }
    @Test fun payoutBaselineComparison() {
        assertTrue(MiniChipRules.payoutMatches("82%", "82"))
        assertFalse(MiniChipRules.payoutMatches("85%", "82%"))
    }
}