package com.trades84.botstockity

import kotlin.math.abs
import kotlin.math.ceil

/** External-only factor selection/scoring. Default six-factor path delegates unchanged. */
object ExternalFactorSignalEngine {
    val ALL_FACTOR_NAMES = listOf(
        "Trend", "Price Action", "Support / Resistance", "Momentum", "Candlestick", "Bollinger + EMA",
        "RSI (14)", "MACD (12,26,9)", "Stochastic (14,3,3)", "ADX (14)"
    )
    val DEFAULT_FACTOR_NAMES = ALL_FACTOR_NAMES.take(6)
    private val priors = mapOf(
        "Trend" to 25.0, "Price Action" to 20.0, "Support / Resistance" to 15.0,
        "Momentum" to 15.0, "Candlestick" to 15.0, "Bollinger + EMA" to 10.0,
        "RSI (14)" to 15.0, "MACD (12,26,9)" to 15.0,
        "Stochastic (14,3,3)" to 15.0, "ADX (14)" to 15.0
    )

    fun evaluateSelected(
        strengths: Map<String, Double>,
        selected: List<String>,
        marketFilterPassed: Boolean,
        buySecondsRemaining: Int?,
        minimumDifferencePoints: Int
    ): Stage6Result {
        require(selected.size in 4..6 && selected.distinct().size == selected.size)
        require(selected.all { it in ALL_FACTOR_NAMES })
        val values = selected.map { strengths[it] ?: 0.0 }
        require(values.all { it.isFinite() && it in -1.0..1.0 })
        if (selected == DEFAULT_FACTOR_NAMES) {
            return Stage6Engine.evaluate(values, marketFilterPassed, buySecondsRemaining, minimumDifferencePoints)
        }
        require(minimumDifferencePoints in 1..50)
        val weights = selected.map { priors.getValue(it) }
        val total = weights.sum()
        val normalized = weights.map { it * 100.0 / total }
        val normalizedWeightMap = selected.indices.associate { selected[it] to normalized[it] }
        val score = values.indices.sumOf { normalized[it] * values[it] } / 100.0
        val buy = 50.0 + score * 50.0
        val sell = 100.0 - buy
        val buyAligned = values.count { it > Stage6Engine.NEUTRAL_EPSILON }
        val sellAligned = values.count { it < -Stage6Engine.NEUTRAL_EPSILON }
        val minimumAligned = ceil(selected.size * 2.0 / 3.0).toInt()
        val threshold = minimumDifferencePoints / 100.0
        val reason: String
        val signal: String
        when {
            !marketFilterPassed -> { signal = "WAIT"; reason = "Market Filter tidak Lolos" }
            buySecondsRemaining == null -> { signal = "WAIT"; reason = "Waktu beli tidak terbaca" }
            buySecondsRemaining < Stage6Engine.MIN_BUY_SECONDS -> { signal = "WAIT"; reason = "Waktu beli tersisa kurang dari ${Stage6Engine.MIN_BUY_SECONDS} detik" }
            score >= threshold && buyAligned < minimumAligned -> { signal = "WAIT"; reason = "Faktor searah BUY kurang dari $minimumAligned/${selected.size}" }
            score <= -threshold && sellAligned < minimumAligned -> { signal = "WAIT"; reason = "Faktor searah SELL kurang dari $minimumAligned/${selected.size}" }
            score >= threshold -> { signal = "BUY"; reason = "" }
            score <= -threshold -> { signal = "SELL"; reason = "" }
            else -> { signal = "WAIT"; reason = "Score belum mencapai ambang BUY/SELL (±${"%.2f".format(java.util.Locale.US, threshold)})" }
        }
        return Stage6Result(score, buy, sell, abs(buy - sell), signal, reason, buyAligned, sellAligned, buyAligned + sellAligned, normalizedWeightMap)
    }
}
