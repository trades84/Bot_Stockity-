package com.trades84.botstockity

import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.max
import kotlin.random.Random

class MarketAnalysisTest {
    private fun candles(prices: List<Double>, spacing: Double = 8.0, scale: Double = 1.0): List<DetectedCandle> =
        prices.mapIndexed { i, raw ->
            val p = 200.0 + (raw - 200.0) * scale
            val previous = if (i == 0) p else 200.0 + (prices[i - 1] - 200.0) * scale
            val rising = p >= previous
            val open = if (rising) p - 0.35 else p + 0.35
            val close = if (rising) p + 0.35 else p - 0.35
            val high = max(max(open, close), p + 1.5)
            val low = minOf(minOf(open, close), p - 1.5)
            val center = (i * spacing).toInt()
            DetectedCandle(center.toFloat(), center - 2, center + 2,
                if (close >= open) "hijau" else "merah",
                -high.toInt(), -low.toInt(),
                -max(open, close).toInt(), -minOf(open, close).toInt(),
                -open.toInt(), -close.toInt(), 0.95f, false, i == prices.lastIndex)
        }

    private fun series(kind: String): List<Double> {
        val random = Random(7319)
        var p = 200.0
        return (0 until 40).map { i ->
            when (kind) {
                "turun" -> 200.0 - i * 1.25
                "naik" -> 200.0 + i * 1.25
                "datar" -> 200.0
                "acak" -> { p += random.nextDouble(-1.5, 1.5); p }
                "cermin" -> { p += random.nextDouble(-1.5, 1.5); 400.0 - p }
                else -> 200.0
            }
        }
    }

    private fun evaluate(kind: String, spacing: Double = 8.0, scale: Double = 1.0): MarketAnalysisResult {
        val data = if (kind == "cermin") {
            val rnd = Random(7319); var p = 200.0
            val original = (0 until 40).map { p += rnd.nextDouble(-1.5, 1.5); p }
            original.map { 400.0 - it }
        } else series(kind)
        return MarketAnalysis.evaluate(candles(data, spacing, scale), true, "00:40", MarketAnalysis.Config(phoneCandleAgeSeconds = 50))
    }

    @Test fun syntheticPixelSeriesAndInvariance() {
        val kinds = listOf("turun", "naik", "datar", "acak", "cermin")
        val results = kinds.associateWith { evaluate(it) }
        println("DERET | TREND strength/BUY | MOMENTUM strength/BUY | FILTER")
        results.forEach { (name, r) ->
            println("$name | ${r.trend?.strength}/${r.trend?.buy} | ${r.momentum?.strength}/${r.momentum?.buy} | ${r.filterReason}")
        }
        assertTrue("turun Trend BUY < 50", results.getValue("turun").trend!!.buy < 50)
        assertTrue("turun Momentum BUY < 50", results.getValue("turun").momentum!!.buy < 50)
        assertTrue("naik Trend BUY > 50", results.getValue("naik").trend!!.buy > 50)
        assertTrue("naik Momentum BUY > 50", results.getValue("naik").momentum!!.buy > 50)
        assertTrue("datar harus sideways", results.getValue("datar").filterReason == "Pasar sideways")
        val a = results.getValue("acak"); val m = results.getValue("cermin")
        val trendMirrorDelta = kotlin.math.abs(a.trend!!.strength + m.trend!!.strength)
        val momentumMirrorDelta = kotlin.math.abs(a.momentum!!.strength + m.momentum!!.strength)
        println("MIRROR_DELTA | Trend=${"%.4f".format(java.util.Locale.US, trendMirrorDelta)} | Momentum=${"%.4f".format(java.util.Locale.US, momentumMirrorDelta)}")
        assertTrue("cermin Trend berlawanan", trendMirrorDelta < 0.18)
        assertTrue("cermin Momentum berlawanan", momentumMirrorDelta < 0.18)
        val base = evaluate("acak")
        for (factor in listOf(0.5, 2.0)) {
            val scaled = evaluate("acak", scale = factor)
            assertTrue("auto-scale $factor Trend", kotlin.math.abs(base.trend!!.strength - scaled.trend!!.strength) < 0.10)
            assertTrue("auto-scale $factor Momentum", kotlin.math.abs(base.momentum!!.strength - scaled.momentum!!.strength) < 0.10)
        }
        for (zoom in listOf(7.5, 19.0)) {
            val zoomed = evaluate("acak", spacing = zoom)
            assertTrue("zoom $zoom Trend", kotlin.math.abs(base.trend!!.strength - zoomed.trend!!.strength) < 1e-9)
            assertTrue("zoom $zoom Momentum", kotlin.math.abs(base.momentum!!.strength - zoomed.momentum!!.strength) < 1e-9)
        }
    }


    @Test fun momentumNoiseStatisticsAcross100Seeds() {
        val strengths = (0 until 100).map { seed ->
            val random = Random(9000 + seed)
            var price = 200.0
            val prices = (0 until 40).map {
                price += random.nextDouble(-1.5, 1.5)
                price
            }
            MarketAnalysis.evaluate(candles(prices), true, "00:40", MarketAnalysis.Config(phoneCandleAgeSeconds = 50)).momentum!!.strength
        }
        val absolute = strengths.map { kotlin.math.abs(it) }.sorted()
        val meanAbsolute = absolute.average()
        val signedMean = strengths.average()
        val medianAbsolute = (absolute[49] + absolute[50]) / 2.0
        val overHalf = strengths.count { kotlin.math.abs(it) > 0.50 }
        val overHalfPercent = overHalf * 100.0 / strengths.size
        val overNinety = strengths.count { kotlin.math.abs(it) > 0.90 }
        val overNinetyPercent = overNinety * 100.0 / strengths.size
        println("MOMENTUM_RANDOM_100 | n=${strengths.size} | signed_mean=${"%.4f".format(java.util.Locale.US, signedMean)} | mean_abs=${"%.4f".format(java.util.Locale.US, meanAbsolute)} | median_abs=${"%.4f".format(java.util.Locale.US, medianAbsolute)} | abs_gt_0.50=$overHalf (${"%.1f".format(java.util.Locale.US, overHalfPercent)}%) | abs_gt_0.90=$overNinety (${"%.1f".format(java.util.Locale.US, overNinetyPercent)}%)")
        assertTrue("rata-rata |Momentum| deret acak harus < 0.5", meanAbsolute < 0.5)
        assertTrue("kurang dari 10% deret acak boleh |Momentum| > 0.9", overNinetyPercent < 10.0)
    }

    @Test fun sidewaysFilterCanBeDisabledWithoutChangingOtherFilterChecks() {
        val flatCandles = candles(series("datar"))
        val enabled = MarketAnalysis.evaluate(flatCandles, true, "00:40",
            MarketAnalysis.Config(phoneCandleAgeSeconds = 50, sidewaysFilterEnabled = true))
        val disabled = MarketAnalysis.evaluate(flatCandles, true, "00:40",
            MarketAnalysis.Config(phoneCandleAgeSeconds = 50, sidewaysFilterEnabled = false))
        assertTrue("ON tetap menolak kondisi sideways", enabled.filterReason == "Pasar sideways")
        assertTrue("OFF melewati alasan sideways saja", disabled.filterReason != "Pasar sideways")
        assertTrue("Saat hanya sideways yang menahan, OFF meloloskan filter", disabled.filterPassed && disabled.filterReason == "Lolos")
    }

    @Test fun temporaryCandleUsesAgeRuleAndUnknownTimerIsNotGuessed() {
        val data = candles(series("naik"))
        val included = MarketAnalysis.evaluate(data, true, "00:40", MarketAnalysis.Config(phoneCandleAgeSeconds = 50))
        val excluded = MarketAnalysis.evaluate(data, true, "00:20", MarketAnalysis.Config(phoneCandleAgeSeconds = 20))
        val unknown = MarketAnalysis.evaluate(data, false, "tidak terbaca", MarketAnalysis.Config(phoneCandleAgeSeconds = null))
        assertTrue(included.candleCount == 40 && included.temporaryDecision.contains("ikut"))
        assertTrue(excluded.candleCount == 39 && excluded.temporaryDecision.contains("dibuang"))
        assertTrue(unknown.candleAgeSeconds == null && unknown.filterReason == "timer tidak terbaca")
    }
}
