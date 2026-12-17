package com.trades84.botstockity

import kotlin.math.abs

data class Stage6Result(
    val score: Double,
    val buy: Double,
    val sell: Double,
    val difference: Double,
    val signal: String,
    val waitReason: String,
    val buyAlignedFactors: Int,
    val sellAlignedFactors: Int,
    val nonNeutralFactors: Int
)

object Stage6Engine {
    // Bobot adalah persentase dan jumlahnya tepat 100. Rumus faktor tidak disentuh.
    val WEIGHTS = listOf(25.0, 20.0, 15.0, 15.0, 15.0, 10.0)
    const val BUY_THRESHOLD = 0.15
    const val SELL_THRESHOLD = -0.15
    const val DEFAULT_SCORE_DIFFERENCE_POINTS = 15
    const val MIN_ALIGNED_FACTORS = 4
    const val MIN_BUY_SECONDS = 10
    const val NEUTRAL_EPSILON = 1e-12

    fun evaluate(
        strengths: List<Double>,
        marketFilterPassed: Boolean,
        buySecondsRemaining: Int?,
        minimumDifferencePoints: Int = DEFAULT_SCORE_DIFFERENCE_POINTS,
        minimumBuySeconds: Int = MIN_BUY_SECONDS
    ): Stage6Result {
        require(strengths.size == 6) { "Harus ada enam strength faktor" }
        require(strengths.all { it.isFinite() && it in -1.0..1.0 }) { "Strength harus finite dan dalam -1..+1" }
        require(minimumDifferencePoints in 1..50) { "Selisih minimum harus 1 sampai 50 poin" }
        require(minimumBuySeconds in 0..59) { "Batas minimum waktu beli harus 0 sampai 59 detik" }
        val scoreThreshold = minimumDifferencePoints / 100.0
        val score = strengths.indices.sumOf { WEIGHTS[it] * strengths[it] } / 100.0
        val buy = 50.0 + score * 50.0
        val sell = 100.0 - buy
        val buyAligned = strengths.count { it > NEUTRAL_EPSILON }
        val sellAligned = strengths.count { it < -NEUTRAL_EPSILON }
        val nonNeutral = buyAligned + sellAligned

        val signal: String
        val reason: String
        when {
            !marketFilterPassed -> { signal = "WAIT"; reason = "Market Filter tidak Lolos" }
            buySecondsRemaining == null -> { signal = "WAIT"; reason = "Waktu beli tidak terbaca" }
            minimumBuySeconds > 0 && buySecondsRemaining < minimumBuySeconds -> { signal = "WAIT"; reason = "Sisa waktu beli < $minimumBuySeconds dtk (minimum $minimumBuySeconds dtk)" }
            score >= scoreThreshold && buyAligned < MIN_ALIGNED_FACTORS -> {
                signal = "WAIT"; reason = "Faktor searah BUY kurang dari $MIN_ALIGNED_FACTORS/6"
            }
            score <= -scoreThreshold && sellAligned < MIN_ALIGNED_FACTORS -> {
                signal = "WAIT"; reason = "Faktor searah SELL kurang dari $MIN_ALIGNED_FACTORS/6"
            }
            score >= scoreThreshold -> { signal = "BUY"; reason = "" }
            score <= -scoreThreshold -> { signal = "SELL"; reason = "" }
            else -> { signal = "WAIT"; reason = "Score belum mencapai ambang BUY/SELL (±${"%.2f".format(java.util.Locale.US, scoreThreshold)})" }
        }
        return Stage6Result(score, buy, sell, abs(buy - sell), signal, reason,
            buyAligned, sellAligned, nonNeutral)
    }

    fun csvEscape(value: String): String =
        if (value.any { it == ',' || it == '"' || it == '\n' || it == '\r' })
            "\"" + value.replace("\"", "\"\"") + "\""
        else value

    fun csvRow(values: List<String>): String = values.joinToString(",") { csvEscape(it) }
}
