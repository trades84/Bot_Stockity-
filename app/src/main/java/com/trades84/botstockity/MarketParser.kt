package com.trades84.botstockity

data class MarketInfo(val market: String, val payout: String)

/**
 * Parser struktural chip market: seluruh teks sebelum angka persen terakhir
 * adalah nama market. Tidak ada allow-list nama market.
 */
object MarketParser {
    private val trailingPayout = Regex("(?s)^\\s*(.+?)\\s+(\\d{1,3}(?:[.,]\\d+)?)\\s*%\\s*$")
    private val forbiddenLabels = setOf("payout", "return", "profit", "bonus", "yield", "percentage")

    fun parse(lines: List<String>): MarketInfo? = parseChip(lines.joinToString(" "))

    fun parseChip(rawText: String): MarketInfo? {
        val flattened = rawText
            .replace(Regex("[\\r\\n\\t]+"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
        if (flattened.isBlank()) return null

        val match = trailingPayout.matchEntire(flattened) ?: return null
        val rawName = match.groupValues[1].trim()
        val payoutNumber = match.groupValues[2].replace(',', '.').toDoubleOrNull() ?: return null
        if (payoutNumber !in 50.0..100.0) return null

        val name = normalizeName(rawName)
        if (name.length !in 2..60) return null
        if (name.split(Regex("\\s+")).any { it.lowercase() in forbiddenLabels }) return null
        if (!name.any { it.isLetter() }) return null

        val payout = if (payoutNumber % 1.0 == 0.0) {
            "${payoutNumber.toInt()}%"
        } else {
            "${payoutNumber}%"
        }
        return MarketInfo(name, payout)
    }

    private fun normalizeName(raw: String): String {
        var collapsed = raw.replace(Regex("\\s+"), " ").trim()
        // Chip Stockity kadang menggabungkan label kategori "P3 Crypto"
        // dengan nama aset "Crypto IDX". Hilangkan label kategori hanya
        // pada pola duplikat yang terlihat, bukan pada nama market lainnya.
        collapsed = collapsed.replace(Regex("(?i)^P3\\s+Crypto\\s+(?=Crypto\\b)"), "")
        // OCR kadang membaca ikon/koin di kiri chip sebagai satu karakter atau
        // token pendek sebelum nama market. Buang hanya token noise di depan
        // nama yang dikenali, bukan karakter di tengah nama market.
        collapsed = collapsed.replace(Regex("(?i)^(?:[LO0]|8)\\s+(?=(?:Ethereum|Bitcoin|Crypto\\b))"), "")
        collapsed = collapsed.replace(Regex("(?i)^B\\s+(?=Bitcoin\\b)"), "")
        collapsed = collapsed.replace(Regex("(?i)^L\\s+(?=B\\s+Bitcoin\\b)"), "")
        // Simbol bendera CHF/JPY kadang terbaca sebagai "o CHJPY".
        if (Regex("(?i)^o\\s*CH\\s*/?\\s*JPY$").matches(collapsed)) {
            collapsed = "CHF/JPY"
        }
        val otc = Regex("(?i)\\(\\s*OTC\\s*\\)").containsMatchIn(collapsed) ||
            Regex("(?i)(?:^|\\s)OTC$").containsMatchIn(collapsed)
        val withoutOtc = collapsed
            .replace(Regex("(?i)\\s*\\(\\s*OTC\\s*\\)"), "")
            .replace(Regex("(?i)\\s+OTC$"), "")
            .trim()
        return if (otc) "$withoutOtc (OTC)" else withoutOtc
    }
}
