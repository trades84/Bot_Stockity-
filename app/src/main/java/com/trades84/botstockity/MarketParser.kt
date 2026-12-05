package com.trades84.botstockity

data class MarketInfo(val market: String, val payout: String)

object MarketParser {
    private val payoutRegex = Regex("(?:^|\\s)(\\d{1,3})\\s*%")
    private val marketRegex = Regex("(?i)(Crypto\\s*[A-Z0-9_-]+|[A-Z]{3}/[A-Z]{3}|[A-Z]{3}\\s*IDX|[A-Z0-9 _-]+\\s*OTC)")

    fun parse(lines: List<String>): MarketInfo? {
        val clean = lines.map { it.replace(Regex("\\s+"), " ").trim() }.filter { it.isNotBlank() }
        val payoutLine = clean.firstOrNull { payoutRegex.containsMatchIn(it) } ?: return null
        val payout = payoutRegex.find(payoutLine)?.groupValues?.get(1) + "%"
        val market = clean.asSequence().mapNotNull { marketRegex.find(it)?.value?.trim() }.firstOrNull()
            ?: clean.firstOrNull { it.contains("Crypto", true) || it.contains("IDX", true) || it.contains("OTC", true) }
            ?: return null
        if (market.length !in 3..60) return null
        return MarketInfo(market, payout)
    }
}
