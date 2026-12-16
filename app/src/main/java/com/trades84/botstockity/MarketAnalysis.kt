package com.trades84.botstockity

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.tanh

/** Tahap 5A. Harga relatif berasal dari koordinat layar Y yang terbalik (-Y). */
data class FactorReading(
    val strength: Double, val label: String, val buy: Int, val sell: Int,
    val weight: Double, val detail: String
) { val impact: Double get() = strength * weight / 2.0 }

data class MarketAnalysisResult(
    val trend: FactorReading?, val momentum: FactorReading?,
    val filterPassed: Boolean, val filterReason: String, val candleCount: Int,
    val temporaryDecision: String, val candleAgeSeconds: Int?, val atr: Double, val medianAtr: Double, val adx: Double?,
    val emaSlopeAtr: Double = 0.0, val emaFlatSlopeAtrThreshold: Double = 0.035,
    val adxSidewaysThreshold: Double = 16.0,
    val priceAction: FactorReading? = null, val supportResistance: FactorReading? = null,
    val trendDiagnostics: Map<String, Any> = emptyMap(), val momentumDiagnostics: Map<String, Any> = emptyMap()
)

object MarketAnalysis {
    data class Config(
        val temporaryMinAgeSeconds: Int = 45,
        val candlePeriodSeconds: Int = 60,
        val phoneCandleAgeSeconds: Int? = null,
        val emaFlatSlopeAtr: Double = 0.035,
        val adxSidewaysThreshold: Double = 16.0,
        val atrHighMultiple: Double = 2.5,
        val atrLowMedianRatio: Double = 0.50,
        val sidewaysFilterEnabled: Boolean = true,
        val trendWeight: Double = 0.25,
        val momentumWeight: Double = 0.15
    )
    private data class Bar(val high: Double, val low: Double, val close: Double)

    fun evaluate(detected: List<DetectedCandle>, timerReadable: Boolean, buyTimer: String,
                 config: Config = Config()): MarketAnalysisResult {
        val periodSeconds = config.candlePeriodSeconds.coerceAtLeast(1)
        // Aplikasi selalu memasok phoneCandleAgeSeconds. Fallback timer hanya untuk replay fixture lama/test legacy.
        val age = config.phoneCandleAgeSeconds?.coerceIn(0, periodSeconds - 1)
            ?: parseSeconds(buyTimer)?.let { Math.floorMod(periodSeconds - 30 - it, periodSeconds) }?.takeIf { timerReadable }
        val lastTemporary = detected.lastOrNull()?.temporary == true
        val includeTemporary = lastTemporary && age != null && age >= config.temporaryMinAgeSeconds
        val usable = detected.filterIndexed { i, c -> !(c.temporary && i == detected.lastIndex) || includeTemporary }
        val decision = when {
            !lastTemporary -> "tidak ada candle sementara"
            age == null -> "sementara dibuang: timer tidak terbaca"
            includeTemporary -> "sementara ikut (${age} dtk)"
            else -> "sementara dibuang (${age} dtk < ${config.temporaryMinAgeSeconds})"
        }
        if (usable.size < 25) return MarketAnalysisResult(null, null, false,
            "Candle ${usable.size}/25 (butuh 25)", usable.size, decision, age, 0.0, 0.0, null)

        val bars = usable.map { c ->
            // Sumbu Y terbalik: topY lebih kecil = harga lebih tinggi, sehingga high = -topY.
            val high = -(c.topYPrecise.takeIf { it.isFinite() } ?: c.topY.toDouble())
            // Sumbu Y terbalik: bottomY lebih besar = harga lebih rendah, sehingga low = -bottomY.
            val low = -(c.bottomYPrecise.takeIf { it.isFinite() } ?: c.bottomY.toDouble())
            // Sumbu Y terbalik: closeY lebih kecil = harga lebih tinggi, sehingga close = -closeY.
            val close = -(c.closeYPrecise.takeIf { it.isFinite() } ?: c.closeY.toDouble())
            Bar(high, low, close)
        }
        val tr = bars.indices.map { i ->
            val b = bars[i]; val prev = if (i == 0) b.close else bars[i - 1].close
            max(b.high - b.low, max(abs(b.high - prev), abs(b.low - prev)))
        }
        val atrSeries = tr.indices.filter { it >= 13 }.map { i -> tr.subList(i - 13, i + 1).average() }
        val atr = atrSeries.lastOrNull() ?: 0.0
        val averageAtr = atrSeries.average().takeIf { it > 0.0 } ?: atr
        val medianAtr = median(atrSeries).takeIf { it > 0.0 } ?: atr
        val adx = calculateAdx(bars)
        val closes = bars.map { it.close }
        val e8 = ema(closes, 8); val e21 = ema(closes, 21)
        val slope = if (e21.size >= 4) (e21.last() - e21[e21.lastIndex - 3]) / 3.0 else 0.0
        val safeAtr = atr.coerceAtLeast(1e-9)
        // Harga relatif = -Y: EMA 8 di atas EMA 21 berarti harga bergerak bullish.
        val trendStrength = tanh(((e8.last() - e21.last()) / safeAtr) * 0.72 +
            (slope / safeAtr) * 1.8).coerceIn(-1.0, 1.0)
        val trendLabel = when { trendStrength > 0 -> "Bullish"; trendStrength < 0 -> "Bearish"; else -> "Netral" }
        val trendBuy = percent(trendStrength)
        val trendDiagnostics = mapOf<String, Any>("ema8" to e8.last(), "ema21" to e21.last(), "slope" to slope, "slopePerAtr" to (slope / safeAtr), "atr" to atr, "direction" to trendLabel, "candleCount" to usable.size)
        val trend = FactorReading(trendStrength, trendLabel, trendBuy, 100 - trendBuy, config.trendWeight,
            "EMA 8: ${fmt(e8.last())}\nEMA 21: ${fmt(e21.last())}\nSlope EMA 21: ${fmt(slope)}\nATR: ${fmt(atr)}")

        // RSI-7 dirata-ratakan dari tiga pembacaan terakhir untuk meredam noise acak.
        val rsiSamples = (closes.lastIndex - 2..closes.lastIndex).map { end ->
            rsi(closes.take(end + 1), 7)
        }
        val rsi = rsiSamples.average()
        val momentumDiagnostics = mapOf<String, Any>("rsi7RawSamples" to rsiSamples, "rsi7Raw" to rsi, "smoothingSampleCount" to rsiSamples.size, "preNormalization" to ((rsi - 50.0) / 30.0), "strength" to tanh((rsi - 50.0) / 30.0), "candleCount" to usable.size)
        // Pemetaan lebih landai: denominator 30 menjaga tren jelas tetap kuat tanpa cepat jenuh.
        val momentumStrength = tanh((rsi - 50.0) / 30.0).coerceIn(-1.0, 1.0)
        val momentumLabel = when {
            rsi >= 90.0 || rsi <= 10.0 -> "Jenuh"
            momentumStrength > 0 -> "Bullish"
            momentumStrength < 0 -> "Bearish"
            else -> "Netral"
        }
        val momentumBuy = percent(momentumStrength)
        val momentum = FactorReading(momentumStrength, momentumLabel, momentumBuy, 100 - momentumBuy,
            config.momentumWeight, "RSI 7 (rata-rata 3): ${fmt(rsi)}\nClose terakhir: ${fmt(closes.last())}")

        val reason = when {
            age == null -> "timer tidak terbaca"
            config.sidewaysFilterEnabled && (abs(slope) / safeAtr < config.emaFlatSlopeAtr || adx < config.adxSidewaysThreshold) -> "Pasar sideways"
            atr <= 0.0 || (medianAtr > 0.0 && atr < medianAtr * config.atrLowMedianRatio) -> "Volatilitas terlalu rendah"
            atr > averageAtr * config.atrHighMultiple -> "Volatilitas terlalu tinggi"
            else -> "Lolos"
        }
        return MarketAnalysisResult(trend, momentum, reason == "Lolos", reason, usable.size,
            decision, age, atr, medianAtr, adx, slope / safeAtr, config.emaFlatSlopeAtr, config.adxSidewaysThreshold,
            trendDiagnostics = trendDiagnostics, momentumDiagnostics = momentumDiagnostics)
    }

    private fun median(values: List<Double>): Double {
        if (values.isEmpty()) return 0.0
        val sorted = values.sorted()
        val middle = sorted.size / 2
        return if (sorted.size % 2 == 0) (sorted[middle - 1] + sorted[middle]) / 2.0 else sorted[middle]
    }

    private fun ema(v: List<Double>, p: Int): List<Double> {
        val alpha = 2.0 / (p + 1.0); var current = v.first()
        return v.mapIndexed { i, x -> current = if (i == 0) x else alpha * x + (1 - alpha) * current; current }
    }
    private fun rsi(v: List<Double>, p: Int): Double {
        if (v.size <= p) return 50.0
        var g = 0.0; var l = 0.0
        for (i in 1..p) { val d = v[i] - v[i - 1]; if (d > 0) g += d else l -= d }
        var ag = g / p; var al = l / p
        for (i in p + 1 until v.size) {
            val d = v[i] - v[i - 1]
            ag = (ag * (p - 1) + max(0.0, d)) / p
            al = (al * (p - 1) + max(0.0, -d)) / p
        }
        return when { al == 0.0 && ag == 0.0 -> 50.0; al == 0.0 -> 100.0; else -> 100.0 - 100.0 / (1 + ag / al) }
    }
    private fun calculateAdx(b: List<Bar>): Double {
        if (b.size < 16) return 0.0
        val plus = mutableListOf<Double>()
        val minus = mutableListOf<Double>()
        val ranges = mutableListOf<Double>()
        for (i in 1 until b.size) {
            // High/low sudah dikonversi dari -Y: kenaikan nilai berarti kenaikan harga.
            val up = b[i].high - b[i - 1].high
            val down = b[i - 1].low - b[i].low
            plus.add(if (up > down && up > 0.0) up else 0.0)
            minus.add(if (down > up && down > 0.0) down else 0.0)
            ranges.add(max(b[i].high - b[i].low, max(abs(b[i].high - b[i - 1].close),
                abs(b[i].low - b[i - 1].close))))
        }
        val dx = (13 until plus.size).map { i ->
            val p = plus.subList(i - 13, i + 1).sum()
            val m = minus.subList(i - 13, i + 1).sum()
            val tr = ranges.subList(i - 13, i + 1).sum().coerceAtLeast(1e-9)
            val pdi = p / tr * 100.0
            val mdi = m / tr * 100.0
            abs(pdi - mdi) / (pdi + mdi).coerceAtLeast(1e-9) * 100.0
        }
        return dx.takeLast(14).average()
    }
    private fun percent(s: Double) = (50.0 + s * 50.0).roundToInt().coerceIn(0, 100)
    private fun parseSeconds(t: String): Int? {
        val p = t.split(":"); if (p.size != 2) return null
        val m = p[0].toIntOrNull() ?: return null; val s = p[1].toIntOrNull() ?: return null
        if (m !in 0..99 || s !in 0..59) return null
        return m * 60 + s
    }
    private fun fmt(x: Double) = "%.3f".format(java.util.Locale.US, x)
}
