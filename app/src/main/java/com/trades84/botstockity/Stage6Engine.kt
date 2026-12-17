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
    val nonNeutralFactors: Int,
    val factorWeights: Map<String, Double> = emptyMap()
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
            buyAligned, sellAligned, nonNeutral,
            mapOf("Trend" to 25.0, "Price Action" to 20.0, "Support / Resistance" to 15.0,
                "Momentum" to 15.0, "Candlestick" to 15.0, "Bollinger + EMA" to 10.0))
    }

    /**
     * Evaluate a user-selected subset of 4–6 factors.
     * The legacy six-factor default is delegated to evaluate() unchanged,
     * preserving its exact historical weights and decision thresholds.
     * For custom selections, original six-factor weights are retained as
     * relative priors; each new indicator has a 15-point prior. Active
     * weights are normalized to exactly 100%. Required aligned votes are
     * ceil(2/3 of active factors), preserving 4-of-6 at the default.
     */
    fun evaluateSelected(
        strengthsByName: Map<String, Double>,
        selectedNames: List<String>,
        marketFilterPassed: Boolean,
        buySecondsRemaining: Int?,
        minimumDifferencePoints: Int = DEFAULT_SCORE_DIFFERENCE_POINTS,
        minimumBuySeconds: Int = MIN_BUY_SECONDS
    ): Stage6Result {
        val defaultNames = listOf("Trend", "Price Action", "Support / Resistance", "Momentum", "Candlestick", "Bollinger + EMA")
        require(selectedNames.size in 4..6) { "Pilih minimal 4 dan maksimal 6 faktor" }
        require(selectedNames.distinct().size == selectedNames.size) { "Faktor tidak boleh duplikat" }
        require(selectedNames.all { it in ALL_FACTOR_NAMES }) { "Ada faktor yang tidak dikenal" }
        val strengths = selectedNames.map { strengthsByName[it] ?: 0.0 }
        require(strengths.all { it.isFinite() && it in -1.0..1.0 }) { "Strength harus finite dan dalam -1..+1" }

        if (selectedNames == defaultNames) {
            return evaluate(strengths, marketFilterPassed, buySecondsRemaining,
                minimumDifferencePoints, minimumBuySeconds)
        }

        require(minimumDifferencePoints in 1..50) { "Selisih minimum harus 1 sampai 50 poin" }
        require(minimumBuySeconds in 0..59) { "Batas minimum waktu beli harus 0 sampai 59 detik" }
        val priors = selectedNames.map { BASE_WEIGHTS.getValue(it) }
        val totalPrior = priors.sum()
        val normalizedWeights = priors.map { it * 100.0 / totalPrior }
        val normalizedWeightMap = selectedNames.indices.associate { selectedNames[it] to normalizedWeights[it] }
        val score = strengths.indices.sumOf { normalizedWeights[it] * strengths[it] } / 100.0
        val buy = 50.0 + score * 50.0
        val sell = 100.0 - buy
        val buyAligned = strengths.count { it > NEUTRAL_EPSILON }
        val sellAligned = strengths.count { it < -NEUTRAL_EPSILON }
        val nonNeutral = buyAligned + sellAligned
        val minAligned = kotlin.math.ceil(selectedNames.size * 2.0 / 3.0).toInt()
        val threshold = minimumDifferencePoints / 100.0
        val signal: String
        val reason: String
        when {
            !marketFilterPassed -> { signal = "WAIT"; reason = "Market Filter tidak Lolos" }
            buySecondsRemaining == null -> { signal = "WAIT"; reason = "Waktu beli tidak terbaca" }
            minimumBuySeconds > 0 && buySecondsRemaining < minimumBuySeconds -> { signal = "WAIT"; reason = "Sisa waktu beli < $minimumBuySeconds dtk (minimum $minimumBuySeconds dtk)" }
            score >= threshold && buyAligned < minAligned -> { signal = "WAIT"; reason = "Faktor searah BUY kurang dari $minAligned/${selectedNames.size}" }
            score <= -threshold && sellAligned < minAligned -> { signal = "WAIT"; reason = "Faktor searah SELL kurang dari $minAligned/${selectedNames.size}" }
            score >= threshold -> { signal = "BUY"; reason = "" }
            score <= -threshold -> { signal = "SELL"; reason = "" }
            else -> { signal = "WAIT"; reason = "Score belum mencapai ambang BUY/SELL (±${"%.2f".format(java.util.Locale.US, threshold)})" }
        }
        return Stage6Result(score, buy, sell, kotlin.math.abs(buy - sell), signal, reason,
            buyAligned, sellAligned, nonNeutral, normalizedWeightMap)
    }

    val ALL_FACTOR_NAMES = listOf(
        "Trend", "Price Action", "Support / Resistance", "Momentum", "Candlestick", "Bollinger + EMA",
        "RSI (14)", "MACD (12,26,9)", "Stochastic (14,3,3)", "ADX (14)"
    )
    private val BASE_WEIGHTS = mapOf(
        "Trend" to 25.0, "Price Action" to 20.0, "Support / Resistance" to 15.0,
        "Momentum" to 15.0, "Candlestick" to 15.0, "Bollinger + EMA" to 10.0,
        "RSI (14)" to 15.0, "MACD (12,26,9)" to 15.0,
        "Stochastic (14,3,3)" to 15.0, "ADX (14)" to 15.0
    )

    fun csvEscape(value: String): String =
        if (value.any { it == ',' || it == '"' || it == '\n' || it == '\r' })
            "\"" + value.replace("\"", "\"\"") + "\""
        else value

    fun csvRow(values: List<String>): String = values.joinToString(",") { csvEscape(it) }
}
