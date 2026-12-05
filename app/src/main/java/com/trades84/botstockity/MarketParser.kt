package com.trades84.botstockity

data class MarketInfo(val market: String, val payout: String)

object MarketParser {
    private val payoutRegex = Regex("(?:^|\\s)(\\d{1,3})\\s*%")
    private val pairRegex = Regex("(?i)\\b([A-Z]{3}\\s*/\\s*[A-Z]{3})(?:\\s*\\(\\s*OTC\\s*\\)|\\s+OTC)?")
    private val otcOnlyRegex = Regex("(?i)^\\(?\\s*OTC\\s*\\)?$")
    private val marketRegex = Regex("(?i)(Crypto\\s*[A-Z0-9_-]+|[A-Z]{3}\\s*IDX|[A-Z0-9 _-]+\\s*OTC)")

    fun parse(lines: List<String>): MarketInfo? {
        val clean = lines.map { it.replace(Regex("\\s+"), " ").trim() }.filter { it.isNotBlank() }
        val payoutLine = clean.firstOrNull { payoutRegex.containsMatchIn(it) } ?: return null
        val payout = payoutRegex.find(payoutLine)?.groupValues?.get(1)?.plus("%") ?: return null

        // Accessibility may expose the pair, OTC badge, and payout as separate
        // nodes in different branches of the view tree. Therefore OTC cannot
        // be detected only on the pair line or its immediately adjacent lines.
        val otcRegex = Regex("(?i)\\(\\s*OTC\\s*\\)|\\bOTC\\b")
        val hasOtcMarker = clean.any { otcRegex.containsMatchIn(it) }

        var market: String? = null
        for (i in clean.indices) {
            val match = pairRegex.find(clean[i]) ?: continue
            val pair = match.groupValues[1].replace(Regex("\\s*/\\s*"), "/").uppercase()
            val sameLineHasOtc = otcRegex.containsMatchIn(clean[i].substring(match.range.last + 1)) ||
                otcRegex.containsMatchIn(clean[i].substring(0, match.range.first))
            val adjacentHasOtc = (i > 0 && otcOnlyRegex.matches(clean[i - 1])) ||
                (i < clean.lastIndex && otcOnlyRegex.matches(clean[i + 1]))
            market = if (sameLineHasOtc || adjacentHasOtc || hasOtcMarker) "$pair (OTC)" else pair
            break
        }

        if (market == null) {
            market = clean.asSequence().mapNotNull { marketRegex.find(it)?.value?.trim() }.firstOrNull()
                ?: clean.firstOrNull { it.contains("Crypto", true) || it.contains("IDX", true) || it.contains("OTC", true) }
        }

        if (market == null || market.length !in 3..60) return null
        return MarketInfo(market, payout)
    }
}
