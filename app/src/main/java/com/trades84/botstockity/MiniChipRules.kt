package com.trades84.botstockity

object MiniChipRules {
    fun signalLabel(signal: String, winnerValue: Double, late: Boolean, noScan: Boolean): String = when {
        noScan -> "belum SCAN"
        signal == "WAIT" && late -> "WAIT • TERLAMBAT"
        signal == "WAIT" || signal.isBlank() -> "WAIT"
        signal == "BUY" || signal == "SELL" -> "$signal ${winnerValue.toInt()}"
        else -> "WAIT"
    }
    private fun payout(value: String): Double? = value.trim().replace("%", "").replace(",", ".").toDoubleOrNull()?.let { if (it <= 1.0) it * 100 else it }
    fun payoutMatches(latest: String, reference: String): Boolean = payout(latest) != null && payout(latest) == payout(reference)
}