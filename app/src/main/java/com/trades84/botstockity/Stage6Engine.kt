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
    const val MIN_ALIGNED_FACTORS = 4
    const val MIN_BUY_SECONDS = 10
    const val NEUTRAL_EPSILON = 1e-12

    fun evaluate(
        strengths: List<Double>,
        marketFilterPassed: Boolean,
        buySecondsRemaining: Int?,
        minAlignedFactors: Int = MIN_ALIGNED_FACTORS,
        minScoreDifference: Double = 0.0
    ): Stage6Result {
        require(strengths.size == 6) { "Harus ada enam strength faktor" }
        require(minAlignedFactors in 3..6) { "Minimal faktor harus 3 sampai 6" }
        require(minScoreDifference.isFinite() && minScoreDifference in 0.0..100.0) { "Minimal selisih skor tidak valid" }
        require(strengths.all { it.isFinite() && it in -1.0..1.0 }) { "Strength harus finite dan dalam -1..+1" }
        val score = strengths.indices.sumOf { WEIGHTS[it] * strengths[it] } / 100.0
        val buy = 50.0 + score * 50.0
        val sell = 100.0 - buy
        val difference = abs(buy - sell)
        val buyAligned = strengths.count { it > NEUTRAL_EPSILON }
        val sellAligned = strengths.count { it < -NEUTRAL_EPSILON }
        val nonNeutral = buyAligned + sellAligned

        val signal: String
        val reason: String
        when {
            !marketFilterPassed -> { signal = "WAIT"; reason = "Market Filter tidak Lolos" }
            buySecondsRemaining == null -> { signal = "WAIT"; reason = "Waktu beli tidak terbaca" }
            buySecondsRemaining < MIN_BUY_SECONDS -> { signal = "WAIT"; reason = "Waktu beli tersisa kurang dari $MIN_BUY_SECONDS detik" }
            score >= BUY_THRESHOLD && buyAligned < minAlignedFactors -> {
                signal = "WAIT"; reason = "Faktor searah BUY kurang dari $minAlignedFactors/6"
            }
            score <= SELL_THRESHOLD && sellAligned < minAlignedFactors -> {
                signal = "WAIT"; reason = "Faktor searah SELL kurang dari $minAlignedFactors/6"
            }
            score >= BUY_THRESHOLD && difference < minScoreDifference -> {
                signal = "WAIT"; reason = "Selisih skor ${"%.1f".format(java.util.Locale.US, difference)} kurang dari minimal ${"%.1f".format(java.util.Locale.US, minScoreDifference)}"
            }
            score <= SELL_THRESHOLD && difference < minScoreDifference -> {
                signal = "WAIT"; reason = "Selisih skor ${"%.1f".format(java.util.Locale.US, difference)} kurang dari minimal ${"%.1f".format(java.util.Locale.US, minScoreDifference)}"
            }
            score >= BUY_THRESHOLD -> { signal = "BUY"; reason = "" }
            score <= SELL_THRESHOLD -> { signal = "SELL"; reason = "" }
            else -> { signal = "WAIT"; reason = "Score belum mencapai ambang BUY/SELL (±0.15)" }
        }
        return Stage6Result(score, buy, sell, difference, signal, reason,
            buyAligned, sellAligned, nonNeutral)
    }

    fun csvEscape(value: String): String =
        if (value.any { it == ',' || it == '"' || it == '\n' || it == '\r' })
            "\"" + value.replace("\"", "\"\"") + "\""
        else value

    fun csvRow(values: List<String>): String = values.joinToString(",") { csvEscape(it) }
}
