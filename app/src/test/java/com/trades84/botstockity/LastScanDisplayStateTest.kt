package com.trades84.botstockity

import org.junit.Assert.*
import org.junit.Test

class LastScanDisplayStateTest {
    private fun snapshot(start: Long = 1000L, expiry: Long = 6000L, signal: String = "BUY") =
        LastScanDisplaySnapshot(
            signal, "0.725", "86.3%", "72.5%", "13.7%", "",
            mapOf("Trend" to FactorDisplaySnapshot("BUY 90 | SELL 10", "Kuat", "detail")),
            "Lolos", "SCAN: ikut", "OK • 720x1544", start, expiry, "00:45", "00:05", "00:42", "00:02"
        )

    @Test fun savedResultSurvivesViewRecreation() {
        val serviceState = LastScanDisplayState()
        val original = snapshot()
        serviceState.save(original)
        assertEquals(original, serviceState.current(2500L))
        assertEquals(1L, serviceState.ageSeconds(2500L))
    }

    @Test fun resultExpiresAtExpiryBoundary() {
        val serviceState = LastScanDisplayState()
        serviceState.save(snapshot())
        assertNotNull(serviceState.current(5999L))
        assertNull(serviceState.current(6000L))
        assertTrue(serviceState.expired)
    }

    @Test fun newScanReplacesPreviousResult() {
        val serviceState = LastScanDisplayState()
        serviceState.save(snapshot(signal = "BUY"))
        serviceState.save(snapshot(start = 7000L, expiry = 12000L, signal = "SELL"))
        assertEquals("SELL", serviceState.current(7500L)?.signal)
    }
}
