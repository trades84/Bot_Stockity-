package com.trades84.botstockity

data class MarketInfo(val market: String, val payout: String)

object MarketParser {
    private val payoutRegex = Regex("(?:^|\\s)(\\d{1,3})\\s*%")
    private val pairRegex = Regex("(?i)\\b([A-Z]{3}\\s*/\\s*[A-Z]{3})(?:\\s*\\(\\s*OTC\\s*\\)|\\s+OTC)?")
    private val otcOnlyRegex = Regex("(?i)^\\(?\\s*OTC\\s*\\)?$")
    private val marketRegex = Regex("(?i)(Crypto\\s*[A-Z0-9_-]+|[A-Z]{3}\\s*IDX|[A-Z0-9 _-]+\\s*OTC)")

    fun parse(lines: List<String>): MarketInfo? {
        val clean = lines.map { it.replace(Regex("\\s+"), " ").trim() }.filter { it.isNotBlank() }
        if (clean.isEmpty()) return null

        fun payoutNear(index: Int): String? {
            val candidates = listOf(index, index + 1, index + 2)
                .filter { it in clean.indices }
            return candidates.firstNotNullOfOrNull { i ->
                payoutRegex.find(clean[i])?.groupValues?.get(1)?.plus("%")
            }
        }

        // Label Crypto/IDX pada pilihan market aktif lebih spesifik daripada
        // pasangan mata uang yang mungkin masih tersisa di teks halaman.
        for (i in clean.indices) {
            if (Regex("(?i)\\bCrypto\\s+IDX\\b").containsMatchIn(clean[i])) {
                val payout = payoutNear(i) ?: return null
                return MarketInfo("Crypto IDX", payout)
            }
        }
        for (i in clean.indices) {
            val idx = Regex("(?i)\\b([A-Z]{3}\\s+IDX)\\b").find(clean[i]) ?: continue
            val payout = payoutNear(i) ?: return null
            return MarketInfo(idx.groupValues[1].uppercase(), payout)
        }
        for (i in clean.indices) {
            val match = pairRegex.find(clean[i]) ?: continue
            val payout = payoutNear(i) ?: continue
            val pair = match.groupValues[1].replace(Regex("\\s*/\\s*"), "/").uppercase()
            val otcRegex = Regex("(?i)\\(\\s*OTC\\s*\\)|\\bOTC\\b")
            val sameLineHasOtc = otcRegex.containsMatchIn(match.value) ||
                otcRegex.containsMatchIn(clean[i].substring(match.range.last + 1)) ||
                otcRegex.containsMatchIn(clean[i].substring(0, match.range.first))
            val adjacentHasOtc = (i > 0 && otcOnlyRegex.matches(clean[i - 1])) ||
                (i < clean.lastIndex && otcOnlyRegex.matches(clean[i + 1]))
            return MarketInfo(if (sameLineHasOtc || adjacentHasOtc) "$pair (OTC)" else pair, payout)
        }

        for (i in clean.indices) {
            val market = marketRegex.find(clean[i])?.value?.trim() ?: continue
            val payout = payoutNear(i) ?: continue
            if (market.length in 3..60) return MarketInfo(market, payout)
        }
        return null
    }
}
