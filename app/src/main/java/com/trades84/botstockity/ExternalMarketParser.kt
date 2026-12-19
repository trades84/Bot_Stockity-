package com.trades84.botstockity

/**
 * Parser khusus mode EKSTERNAL.
 *
 * Dipertahankan dengan strategi pembacaan berbasis baris yang digunakan
 * sebelum parser chip INTERNAL diperkenalkan. Jangan gabungkan normalisasi
 * OCR INTERNAL ke parser ini.
 */
object ExternalMarketParser {
    private val payoutRegex = Regex("(?:^|\\s)(\\d{1,3})\\s*%")
    private val pairRegex = Regex("(?i)\\b([A-Z]{3}\\s*/\\s*[A-Z]{3})(?:\\s*\\(\\s*OTC\\s*\\)|\\s+OTC)?")
    private val marketRegex = Regex(
        "(?i)\\b(Crypto\\s*IDX|Bitcoin|Ethereum|Solana|Dogecoin|Litecoin|Ripple|XRP|BNB|Cardano|ADA|Polkadot|DOT|Avalanche|AVAX|Chainlink|LINK)(?:\\s*\\(\\s*OTC\\s*\\)|\\s+OTC)?|\\b([A-Z][A-Z0-9_-]*(?:\\s+[A-Z][A-Z0-9_-]*)*\\s+IDX)\\b"
    )

    fun parse(lines: List<String>): MarketInfo? {
        val clean = lines.map { it.replace(Regex("\\s+"), " ").trim() }.filter { it.isNotBlank() }
        for (i in clean.indices) {
            val line = clean[i]
            val payout = payoutRegex.find(line)?.groupValues?.get(1)?.plus("%")
                ?: clean.getOrNull(i + 1)?.takeIf { it.matches(Regex("\\d{1,3}\\s*%")) }
                    ?.let { payoutRegex.find(it)?.groupValues?.get(1)?.plus("%") }
                ?: continue
            val pair = pairRegex.find(line)
            if (pair != null) {
                val normalized = pair.groupValues[1].replace(Regex("\\s*/\\s*"), "/").uppercase()
                val otc = Regex("(?i)\\(\\s*OTC\\s*\\)|\\bOTC\\b").containsMatchIn(pair.value)
                return MarketInfo(if (otc) "$normalized (OTC)" else normalized, payout)
            }
            val match = marketRegex.find(line) ?: continue
            val name = match.value.trim().replace(Regex("\\s+"), " ")
                .replace(Regex("(?i)\\s*\\(\\s*OTC\\s*\\)"), " (OTC)")
            if (name.length in 3..60) return MarketInfo(name, payout)
        }
        return null
    }
}
