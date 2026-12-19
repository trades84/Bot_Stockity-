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

        // Tolak label payout pada teks sumber sebelum normalisasi agar tidak
        // pernah dianggap sebagai nama market, termasuk bila OCR menyisipkan spasi.
        val rawTokens = rawName.lowercase().split(Regex("[^a-z]+")).filter { it.isNotBlank() }
        if (rawTokens.any { it in forbiddenLabels }) return null

        val name = normalizeName(rawName)
        if (name.length !in 2..60) return null
        val normalizedTokens = name.lowercase().split(Regex("[^a-z]+")).filter { it.isNotBlank() }
        if (normalizedTokens.any { it in forbiddenLabels }) return null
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
        // Ikon di kiri chip kadang ikut terbaca sebagai prefiks nama:
        // "L FC Barcelona", "L Pancake Swap", "o CHF/JPY", atau "SSolana".
        // Buang hanya artefak pada posisi paling depan; isi nama market lain
        // dan akhiran (OTC) tidak disentuh.
        // Hapus artefak ikon satu per satu, hanya pada awal teks dan hanya
        // jika masih tersisa nama setelahnya (contoh: "L B Bitcoin", "E NZD/USD").
        var prefixPass = true
        while (prefixPass) {
            val cleaned = collapsed.replace(
                Regex("(?i)^(?:L|O|0|8|B|E|N|SE|X:?\\.|X:|S)\\s+"),
                ""
            )
            prefixPass = cleaned != collapsed
            collapsed = cleaned
        }
        collapsed = collapsed.replace(Regex("(?i)^S(?=Solana\\b)"), "")
        // Pasangan forex sering mendapat noise dari dua bendera di kiri chip:
        // "N GBPJPY", "Se EUR/GBP", "X:. AUD/CAD", "N + GBP/CHF".
        // Bersihkan awalan hanya jika sesudahnya benar-benar ada pasangan 3+3 huruf.
        collapsed = collapsed.replace(
            Regex("(?i)^(?:(?:N|SE|X:?\\.|X:|\\+|E|L|O|0|8|B)\\s*)+(?=[A-Z]{3}\\s*/?\\s*[A-Z]{3}(?:\\s|$))"),
            ""
        )
        // Tampilkan pasangan forex enam huruf dengan pemisah standar, sama seperti chip.
        collapsed = collapsed.replace(
            Regex("(?i)^([A-Z]{3})\\s*([A-Z]{3})(\\s+\\(OTC\\))?$"),
            "$1/$2$3"
        )
        // Perbaiki huruf F yang hilang saat bendera CHF/JPY dikenali OCR.
        collapsed = collapsed.replace(Regex("(?i)^CH\\s*/?\\s*JPY$"), "CHF/JPY")
        val otc = Regex("(?i)\\(\\s*OTC\\s*\\)").containsMatchIn(collapsed) ||
            Regex("(?i)(?:^|\\s)OTC$").containsMatchIn(collapsed)
        val withoutOtc = collapsed
            .replace(Regex("(?i)\\s*\\(\\s*OTC\\s*\\)"), "")
            .replace(Regex("(?i)\\s+OTC$"), "")
            .trim()
        return if (otc) "$withoutOtc (OTC)" else withoutOtc
    }
}
