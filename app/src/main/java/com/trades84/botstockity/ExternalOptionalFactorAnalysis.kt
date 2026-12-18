package com.trades84.botstockity

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.tanh

/**
 * Four optional technical indicators for EXTERNAL mode.
 *
 * Price is reconstructed from the already-detected candle coordinates (-Y).
 * No screenshot reading or candle detection is performed here.
 *
 * Direction mapping:
 * - RSI(14): oversold <=30 leans BUY; overbought >=70 leans SELL;
 *   30..50 fades linearly to neutral, 50..70 fades linearly to SELL.
 * - MACD(12,26,9): histogram sign determines direction; histogram is
 *   normalized by ATR(14), then bounded with tanh to avoid scale dependence.
 * - Stochastic(14,3,3): %K/%D cross is directional; oversold/overbought
 *   zones strengthen the matching reversal direction. Mid-zone cross is weaker.
 * - ADX(14): ADX itself has no direction. +DI/-DI supplies direction and
 *   ADX below 15 suppresses the vote; ADX 15..35 scales it to full strength.
 *
 * BUY% = round(50 + 50*strength); SELL% = 100 - BUY%.
 */
object ExternalOptionalFactorAnalysis {
    private data class Bar(val high: Double, val low: Double, val close: Double)

    fun evaluate(input: List<DetectedCandle>): Map<String, FactorReading> {
        val bars = input.mapNotNull { candle ->
            val high = -(candle.topYPrecise.takeIf { it.isFinite() } ?: candle.topY.toDouble())
            val low = -(candle.bottomYPrecise.takeIf { it.isFinite() } ?: candle.bottomY.toDouble())
            val close = -(candle.closeYPrecise.takeIf { it.isFinite() } ?: candle.closeY.toDouble())
            if (high.isFinite() && low.isFinite() && close.isFinite() && high >= low)
                Bar(high, low, close) else null
        }
        return linkedMapOf(
            "RSI (14)" to rsiReading(bars),
            "MACD (12,26,9)" to macdReading(bars),
            "Stochastic (14,3,3)" to stochasticReading(bars),
            "ADX (14)" to adxReading(bars)
        )
    }

    private fun reading(name: String, strengthInput: Double, detail: String, labelOverride: String? = null): FactorReading {
        val strength = strengthInput.coerceIn(-1.0, 1.0)
        val buy = (50.0 + strength * 50.0).toInt().coerceIn(0, 100)
        val sell = 100 - buy
        val label = labelOverride ?: when {
            strength > 0.05 -> "BUY $name"
            strength < -0.05 -> "SELL $name"
            else -> "Netral"
        }
        return FactorReading(strength, label, buy, sell, 0.0, detail)
    }

    private fun rsiReading(bars: List<Bar>): FactorReading {
        val closes = bars.map { it.close }
        if (closes.size < 15) return reading("RSI", 0.0, "RSI(14): data kurang (butuh 15 close)")
        var gains = 0.0
        var losses = 0.0
        for (i in 1..14) {
            val delta = closes[i] - closes[i - 1]
            if (delta > 0) gains += delta else losses -= delta
        }
        var avgGain = gains / 14.0
        var avgLoss = losses / 14.0
        for (i in 15 until closes.size) {
            val delta = closes[i] - closes[i - 1]
            avgGain = (avgGain * 13.0 + max(0.0, delta)) / 14.0
            avgLoss = (avgLoss * 13.0 + max(0.0, -delta)) / 14.0
        }
        val rsi = when {
            avgGain == 0.0 && avgLoss == 0.0 -> 50.0
            avgLoss == 0.0 -> 100.0
            else -> 100.0 - 100.0 / (1.0 + avgGain / avgLoss)
        }
        val strength = when {
            rsi <= 30.0 -> 1.0
            rsi < 50.0 -> (50.0 - rsi) / 20.0
            rsi < 70.0 -> -(rsi - 50.0) / 20.0
            else -> -1.0
        }
        return reading("RSI", strength, "RSI(14): ${fmt(rsi)}\nAturan: <=30 BUY (oversold), 30–50 BUY melemah, 50 netral, 50–70 SELL menguat, >=70 SELL (overbought).")
    }

    private fun ema(values: List<Double>, period: Int): List<Double> {
        if (values.isEmpty()) return emptyList()
        val alpha = 2.0 / (period + 1.0)
        var value = values.first()
        return values.mapIndexed { index, current ->
            value = if (index == 0) current else alpha * current + (1.0 - alpha) * value
            value
        }
    }

    private fun macdReading(bars: List<Bar>): FactorReading {
        val closes = bars.map { it.close }
        if (closes.size < 35) return reading("MACD", 0.0, "MACD(12,26,9): data kurang (butuh minimal 35 close)")
        val fast = ema(closes, 12)
        val slow = ema(closes, 26)
        val line = closes.indices.map { fast[it] - slow[it] }
        val signal = ema(line, 9)
        val histogram = line.last() - signal.last()
        val ranges = bars.indices.drop(1).map { i ->
            val prev = bars[i - 1].close
            max(bars[i].high - bars[i].low, max(abs(bars[i].high - prev), abs(bars[i].low - prev)))
        }
        val atr = ranges.takeLast(14).average().coerceAtLeast(1e-9)
        val strength = tanh((histogram / atr) * 2.0)
        return reading("MACD", strength,
            "MACD(12,26,9): ${fmt(line.last())}\nSignal: ${fmt(signal.last())}\nHistogram: ${fmt(histogram)}\nATR(14): ${fmt(atr)}\nAturan: histogram positif BUY, negatif SELL; kekuatan dinormalisasi terhadap ATR.")
    }

    private fun stochasticReading(bars: List<Bar>): FactorReading {
        if (bars.size < 16) return reading("Stochastic", 0.0, "Stochastic(14,3,3): data kurang (butuh 16 candle)")
        val rawK = (13 until bars.size).map { end ->
            val window = bars.subList(end - 13, end + 1)
            val highest = window.maxOf { it.high }
            val lowest = window.minOf { it.low }
            if (highest <= lowest) 50.0 else ((bars[end].close - lowest) / (highest - lowest) * 100.0).coerceIn(0.0, 100.0)
        }
        if (rawK.size < 3) return reading("Stochastic", 0.0, "Stochastic(14,3,3): smoothing belum cukup")
        val slowK = rawK.mapIndexedNotNull { i, _ -> if (i >= 2) rawK.subList(i - 2, i + 1).average() else null }
        if (slowK.size < 2) return reading("Stochastic", 0.0, "Stochastic(14,3,3): smoothing belum cukup")
        val slowD = slowK.mapIndexedNotNull { i, _ -> if (i >= 2) slowK.subList(i - 2, i + 1).average() else null }
        val k = slowK.last()
        val d = slowD.lastOrNull() ?: k
        val previousK = slowK[slowK.lastIndex - 1]
        val previousD = slowD.getOrNull(slowD.lastIndex - 1) ?: previousK
        val cross = (k - d) - (previousK - previousD)
        val zoneStrength = when {
            k <= 20.0 && k > d -> 1.0
            k >= 80.0 && k < d -> -1.0
            k < 50.0 && k > d -> 0.55
            k > 50.0 && k < d -> -0.55
            else -> (cross / 20.0).coerceIn(-0.35, 0.35)
        }
        return reading("Stochastic", zoneStrength,
            "Stochastic(14,3,3): %K ${fmt(k)}\n%D: ${fmt(d)}\nAturan: bullish cross di bawah 20 BUY kuat; bearish cross di atas 80 SELL kuat; cross di area tengah lebih lemah.")
    }

    private fun adxReading(bars: List<Bar>): FactorReading {
        if (bars.size < 28) return reading("ADX", 0.0, "ADX(14): data kurang (butuh minimal 28 candle)")
        val plusDm = mutableListOf<Double>()
        val minusDm = mutableListOf<Double>()
        val tr = mutableListOf<Double>()
        for (i in 1 until bars.size) {
            val up = bars[i].high - bars[i - 1].high
            val down = bars[i - 1].low - bars[i].low
            plusDm += if (up > down && up > 0.0) up else 0.0
            minusDm += if (down > up && down > 0.0) down else 0.0
            val previousClose = bars[i - 1].close
            tr += max(bars[i].high - bars[i].low,
                max(abs(bars[i].high - previousClose), abs(bars[i].low - previousClose)))
        }
        val dx = (13 until tr.size).map { end ->
            val trSum = tr.subList(end - 13, end + 1).sum().coerceAtLeast(1e-9)
            val pdi = plusDm.subList(end - 13, end + 1).sum() / trSum * 100.0
            val mdi = minusDm.subList(end - 13, end + 1).sum() / trSum * 100.0
            abs(pdi - mdi) / (pdi + mdi).coerceAtLeast(1e-9) * 100.0
        }
        if (dx.isEmpty()) return reading("ADX", 0.0, "ADX(14): DX belum cukup")
        val adx = dx.takeLast(14).average()
        val trSum = tr.takeLast(14).sum().coerceAtLeast(1e-9)
        val plusDi = plusDm.takeLast(14).sum() / trSum * 100.0
        val minusDi = minusDm.takeLast(14).sum() / trSum * 100.0
        val direction = (plusDi - minusDi) / (plusDi + minusDi).coerceAtLeast(1e-9)
        val trendFactor = ((adx - 15.0) / 20.0).coerceIn(0.0, 1.0)
        val strength = direction * trendFactor
        val label = when {
            adx < 15.0 -> "Trend lemah • Netral"
            strength > 0.05 -> "Trend kuat • BUY"
            strength < -0.05 -> "Trend kuat • SELL"
            else -> "Trend kuat • arah netral"
        }
        return reading("ADX", strength,
            "ADX(14): ${fmt(adx)}\n+DI: ${fmt(plusDi)}\n-DI: ${fmt(minusDi)}\nAturan: ADX <15 netral; ADX 15–35 menaikkan kekuatan arah; +DI>-DI BUY, -DI>+DI SELL.",
            label)
    }

    private fun fmt(value: Double) = "%.2f".format(java.util.Locale.US, value)
}
