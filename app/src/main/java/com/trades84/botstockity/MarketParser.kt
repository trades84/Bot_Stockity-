package com.trades84.botstockity

data class MarketInfo(val market: String, val payout: String)

object MarketParser {
    private val payoutRegex = Regex("(?:^|\\s)(\\d{1,3})\\s*%")
    private val pairRegex = Regex("(?i)\\b([A-Z]{3}\\s*/\\s*[A-Z]{3})(?:\\s*\\(\\s*OTC\\s*\\)|\\s+OTC)?")
    private val otcOnlyRegex = Regex("(?i)^\\(?\\s*OTC\\s*\\)?$")
    private val marketRegex = Regex("(?i)(Crypto\\s*[A-Z0-9_-]+|[A-Z][A-Z0-9_-]*(?:\\s+[A-Z][A-Z0-9_-]*)*\\s+IDX|[A-Z0-9 _-]+\\s*OTC)")

    fun parse(lines: List<String>): MarketInfo? {
        val clean = lines.map { it.replace(Regex("\\s+"), " ").trim() }.filter { it.isNotBlank() }
        if (clean.isEmpty()) return null

        // Tidak ada prioritas jenis aset. Pilih market pertama yang memiliki
        // payout pada baris yang sama atau tepat setelah label market.
        for (i in clean.indices) {
            val line = clean[i]
            val sameLinePayout = payoutRegex.find(line)?.groupValues?.get(1)?.plus("%")
            val nextLinePayout = clean.getOrNull(i + 1)?.let { payoutRegex.find(it)?.groupValues?.get(1)?.plus("%") }
            val payout = sameLinePayout ?: nextLinePayout ?: continue

            val pair = pairRegex.find(line)
            if (pair != null) {
                val normalizedPair = pair.groupValues[1].replace(Regex("\\s*/\\s*"), "/").uppercase()
                val otc = Regex("(?i)\\(\\s*OTC\\s*\\)|\\bOTC\\b").containsMatchIn(pair.value)
                return MarketInfo(if (otc) "$normalizedPair (OTC)" else normalizedPair, payout)
            }

            val marketMatch = marketRegex.find(line) ?: continue
            val market = marketMatch.value.trim().replace(Regex("\\s+"), " ")
            if (market.length in 3..60) return MarketInfo(market, payout)
        }
        return null
    }
}
