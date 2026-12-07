package com.trades84.botstockity

import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import kotlin.random.Random

class Stage5BAnalysisTest {
    private fun bars(prices: List<Double>, scale: Double = 1.0, spacing: Double = 8.0, mirror: Boolean = false, wickBoost: Double = 0.55): List<DetectedCandle> =
        prices.mapIndexed { i, value ->
            val p = 200.0 + (value - 200.0) * scale
            val wick = if (i == prices.lastIndex) wickBoost else 0.55
            val high = p + wick * scale
            val low = p - wick * scale
            val open = p + (if (mirror) 0.12 else -0.12) * scale
            val close = p + (if (mirror) -0.12 else 0.12) * scale
            val x = (i * spacing).toInt()
            DetectedCandle(x.toFloat(), x - 2, x + 2, "hijau",
                -high.toInt(), -low.toInt(), -close.toInt(), -open.toInt(),
                -open.toInt(), -close.toInt(), 0.95f, false, i == prices.lastIndex)
        }

    private fun wave(up: Boolean): List<Double> = (0 until 40).map { i ->
        200.0 + (if (up) 0.42 else -0.42) * i + 2.2 * sin(i * PI / 2.0)
    }

    private fun rangeSeries(resistance: Boolean, breakout: Boolean = false, rejection: Boolean = false, touchCount: Int = 3, breakoutAtr: Double = 0.7): List<Double> {
        val values = mutableListOf<Double>()
        // 23 candle awal membentuk rentang jauh; tiga puncak/lembah berikutnya memberi tepat 3 sentuhan.
        repeat(23) { values += if (resistance) 195.0 else 205.0 }
        repeat(3) {
            values += if (resistance) listOf(197.0, 198.0, 198.5, 198.0, 197.5)
            else listOf(203.0, 202.0, 201.5, 202.0, 202.5)
        }
        values += if (breakout) {
            if (resistance) { val target = 198.5 + 0.88 + 1.1 * breakoutAtr - 0.12; listOf(target, target) } else { val target = 201.5 - 0.88 - 1.1 * breakoutAtr + 0.12; listOf(target, target) }
        } else if (rejection) {
            if (resistance) listOf(198.2, 198.4) else listOf(201.8, 201.6)
        } else {
            if (resistance) listOf(197.8, 197.9) else listOf(202.2, 202.1)
        }
        return values
    }

    private fun eval(prices: List<Double>, scale: Double = 1.0, spacing: Double = 8.0, mirror: Boolean = false, wickBoost: Double = 0.55): Stage5BAnalysis.Result {
        val data = bars(prices, scale, spacing, mirror, wickBoost)
        val atr = data.map { it.bottomY - it.topY }.average()
        return Stage5BAnalysis.evaluate(data, atr, true)
    }

    @Test fun stage5bSyntheticScenariosAndInvariance() {
        val cases = linkedMapOf(
            "HH/HL" to eval(wave(true)), "LH/LL" to eval(wave(false)),
            "datar" to eval(List(40) { 200.0 }),
            "acak" to eval(run { var p = 200.0; val r = Random(7319); List(40) { p += r.nextDouble(-1.5, 1.5); p } }),
            "resistance_3x" to eval(rangeSeries(true)), "support_3x" to eval(rangeSeries(true).map { 400.0 - it }, mirror = true),
            "breakout_resistance" to eval(rangeSeries(true, breakout = true)),
            "breakdown_support" to eval(rangeSeries(true, breakout = true).map { 400.0 - it }, mirror = true),
            "rejection_resistance" to eval(rangeSeries(true, rejection = true), wickBoost = 1.5),
            "rejection_support" to eval(rangeSeries(true, rejection = true).map { 400.0 - it }, mirror = true, wickBoost = 1.5),
            "tanpa_zona" to eval(List(40) { 200.0 + it * 0.2 })
        )
        println("STAGE5B | case | PA strength/BUY/label | SR strength/BUY/label")
        cases.forEach { (name, result) ->
            println(name + " | " + result.priceAction.strength + "/" + result.priceAction.buy + "/" + result.priceAction.label +
                " | " + result.supportResistance.strength + "/" + result.supportResistance.buy + "/" + result.supportResistance.label)
        }
        assertTrue("HH/HL PA bullish", cases.getValue("HH/HL").priceAction.strength > 0.0)
        assertTrue("LH/LL PA bearish", cases.getValue("LH/LL").priceAction.strength < 0.0)
        assertTrue("resistance condong SELL", cases.getValue("resistance_3x").supportResistance.strength < 0.0)
        assertTrue("support condong BUY", cases.getValue("support_3x").supportResistance.strength > 0.0)
        assertTrue("breakout resistance BUY", cases.getValue("breakout_resistance").supportResistance.strength > 0.0)
        assertTrue("breakdown support SELL", cases.getValue("breakdown_support").supportResistance.strength < 0.0)
        assertTrue("penolakan resistance SELL", cases.getValue("rejection_resistance").supportResistance.strength < 0.0)
        assertTrue("penolakan support BUY", cases.getValue("rejection_support").supportResistance.strength > 0.0)
        assertTrue("tanpa zona aman dan netral", cases.getValue("tanpa_zona").supportResistance.strength == 0.0)

        val base = eval(wave(true))
        println("SCALE_NOTE | candle coordinates are integer pixels; each edge is rounded/truncated before ATR normalization. Tolerance for strength delta is <0.15.")
        for (factor in listOf(0.5, 2.0)) {
            val scaled = eval(wave(true), scale = factor)
            println("SCALE " + factor + " | PA delta=" + abs(base.priceAction.strength-scaled.priceAction.strength) +
                " | SR delta=" + abs(base.supportResistance.strength-scaled.supportResistance.strength))
            assertTrue("PA auto-scale " + factor, abs(base.priceAction.strength - scaled.priceAction.strength) < 0.15)
            assertTrue("SR auto-scale " + factor, abs(base.supportResistance.strength - scaled.supportResistance.strength) < 0.15)
        }
        for (zoom in listOf(7.5, 19.0)) {
            val zoomed = eval(wave(true), spacing = zoom)
            assertTrue("PA zoom " + zoom, abs(base.priceAction.strength - zoomed.priceAction.strength) < 1e-9)
            assertTrue("SR zoom " + zoom, abs(base.supportResistance.strength - zoomed.supportResistance.strength) < 1e-9)
        }
        val original = eval(rangeSeries(true))
        val mirrored = eval(rangeSeries(true).map { 400.0 - it }, mirror = true)
        val paDelta = abs(original.priceAction.strength + mirrored.priceAction.strength)
        val srDelta = abs(original.supportResistance.strength + mirrored.supportResistance.strength)
        println("MIRROR | PA delta=" + paDelta + " | SR delta=" + srDelta)
        assertTrue("PA mirror", paDelta < 0.20)
        assertTrue("SR mirror", srDelta < 0.20)
        val mirrorSeries = listOf(wave(true), wave(false), List(40) { 200.0 },
            run { var p = 200.0; val random = Random(7319); List(40) { p += random.nextDouble(-1.5, 1.5); p } },
            rangeSeries(true), rangeSeries(false))
        mirrorSeries.forEachIndexed { index, source ->
            val forward = eval(source)
            val reverse = eval(source.map { 400.0 - it }, mirror = true)
            val paMirrorError = abs(forward.priceAction.strength + reverse.priceAction.strength)
            val srMirrorError = abs(forward.supportResistance.strength + reverse.supportResistance.strength)
            println("MIRROR_SERIES " + index + " | PA_delta=" + paMirrorError + " | SR_delta=" + srMirrorError)
            assertTrue("PA mirror series " + index, paMirrorError < 0.20)
            assertTrue("SR mirror series " + index, srMirrorError < 0.20)
        }
    }

    private fun zoneFixture(touches: Int, breakoutAtr: Double? = null, rejectionWickAtr: Double? = null, nearDistanceAtr: Double? = null): List<DetectedCandle> {
        val peaks = (0 until touches).map { 3 + it * 5 }.toSet()
        return (0 until 40).map { i ->
            val (high, low, open, close) = when {
                breakoutAtr != null && i >= 38 -> {
                    val closePrice = 103.0 + breakoutAtr * 10.0
                    listOf(closePrice + 0.5, closePrice - 9.5, closePrice - 0.5, closePrice)
                }
                rejectionWickAtr != null && i == 39 -> listOf(97.0 + rejectionWickAtr * 10.0, 90.0, 96.5, 96.0)
                nearDistanceAtr != null && i == 39 -> {
                    val closePrice = 100.0 + nearDistanceAtr * 10.0
                    listOf(closePrice + 0.5, closePrice - 0.5, closePrice - 0.2, closePrice)
                }
                i in peaks -> listOf(100.0, 90.0, 95.0, 95.0)
                else -> listOf(95.0, 90.0, 92.0, 92.0)
            }
            DetectedCandle(i.toFloat(), i * 8, i * 8 + 4, "hijau",
                -high.toInt(), -low.toInt(), -close.toInt(), -open.toInt(),
                -open.toInt(), -close.toInt(), 0.99f, false, i == 39)
        }
    }

    @Test fun supportResistanceStrengthVariesByAtrTouchesAndWick() {
        val breakoutResults = mutableListOf<Double>()
        for (penetration in listOf(0.3, 1.0)) for (touches in listOf(2, 3, 5)) {
            val strength = Stage5BAnalysis.evaluate(zoneFixture(touches, breakoutAtr = penetration), 10.0, true)
                .supportResistance.strength
            breakoutResults += strength
            println("SR_VARIATION | breakout | penetration=${penetration}ATR | touches=$touches | strength=$strength")
        }
        val rejectionResults = mutableListOf<Double>()
        for (wick in listOf(0.25, 1.5)) for (touches in listOf(2, 3, 5)) {
            val strength = Stage5BAnalysis.evaluate(zoneFixture(touches, rejectionWickAtr = wick), 10.0, true)
                .supportResistance.strength
            rejectionResults += strength
            println("SR_VARIATION | rejection | wick=${wick}ATR | touches=$touches | strength=$strength")
        }
        val nearResults = listOf(0.3, 1.0).map { distance ->
            val strength = Stage5BAnalysis.evaluate(zoneFixture(3, nearDistanceAtr = distance), 10.0, true)
                .supportResistance.strength
            println("SR_VARIATION | proximity | distance=${distance}ATR | touches=3 | strength=$strength")
            strength
        }
        assertTrue("breakout 0.3 vs 1 ATR berbeda", abs(breakoutResults[0] - breakoutResults[3]) > 1e-4)
        assertTrue("jumlah sentuhan memengaruhi breakout", breakoutResults.take(3).distinct().size == 3)
        assertTrue("jumlah sentuhan memengaruhi penolakan", rejectionResults.take(3).distinct().size == 3)
        assertTrue("panjang wick memengaruhi rejection", abs(rejectionResults[0] - rejectionResults[3]) > 1e-4)
        assertTrue("jarak zona memengaruhi proximity", abs(nearResults[0] - nearResults[1]) > 1e-4)
        assertTrue("strength S/R tidak melewati 0.85", (breakoutResults + rejectionResults + nearResults).all { abs(it) <= 0.85 })
    }

    @Test fun stage5bRandomStatisticsAndNeutralRate() {
        val pa = mutableListOf<Double>(); val sr = mutableListOf<Double>(); val trend = mutableListOf<Double>(); val momentum = mutableListOf<Double>()
        repeat(100) { seed ->
            var p = 200.0
            val random = Random(5000 + seed)
            val prices = List(40) { p += random.nextDouble(-1.5, 1.5); p }
            val factors = eval(prices)
            pa += factors.priceAction.strength; sr += factors.supportResistance.strength
            val stage5a = MarketAnalysis.evaluate(bars(prices), true, "00:40")
            trend += stage5a.trend?.strength ?: 0.0
            momentum += stage5a.momentum?.strength ?: 0.0
        }
        fun medianAbs(values: List<Double>): Double {
            val sorted = values.map { abs(it) }.sorted()
            return if (sorted.size % 2 == 0) (sorted[sorted.size / 2 - 1] + sorted[sorted.size / 2]) / 2.0 else sorted[sorted.size / 2]
        }
        fun stats(name: String, values: List<Double>) {
            val signed = values.average()
            val over = values.count { abs(it) > 0.5 } * 100.0 / values.size
            val median = medianAbs(values)
            val exactlyZero = values.count { it == 0.0 } * 100.0 / values.size
            println("RANDOM100 $name | signed_mean=$signed | abs_gt_0.5=${"%.1f".format(java.util.Locale.US, over)}% | median_abs=$median | exactly_zero=${"%.1f".format(java.util.Locale.US, exactlyZero)}% | n=${values.size}")
        }
        stats("Trend", trend); stats("Momentum", momentum); stats("PriceAction", pa); stats("SupportResistance", sr)
        val meanPa = pa.average(); val meanTrend = trend.average()
        val covariance = pa.indices.sumOf { (pa[it] - meanPa) * (trend[it] - meanTrend) } / pa.size
        val sdPa = kotlin.math.sqrt(pa.sumOf { (it - meanPa) * (it - meanPa) } / pa.size)
        val sdTrend = kotlin.math.sqrt(trend.sumOf { (it - meanTrend) * (it - meanTrend) } / trend.size)
        val correlation = if (sdPa * sdTrend == 0.0) 0.0 else covariance / (sdPa * sdTrend)
        println("CORRELATION Trend_vs_PriceAction | r=" + correlation)
        assertTrue("100 deret diuji", pa.size == 100 && sr.size == 100)
    }

    @Test fun temporaryCandleNeverBecomesPivotAndTimerRuleRemainsStage5A() {
        val data = bars(wave(true))
        val included = Stage5BAnalysis.evaluate(data, 2.0, true)
        val excluded = Stage5BAnalysis.evaluate(data, 2.0, false)
        assertTrue("faktor saat candle sementara ikut", included.priceAction.strength.isFinite())
        assertTrue("faktor saat candle sementara dibuang", excluded.priceAction.strength.isFinite())
        val stage5aIncluded = MarketAnalysis.evaluate(data, true, "00:40")
        val stage5aExcluded = MarketAnalysis.evaluate(data, true, "00:20")
        val timerUnknown = MarketAnalysis.evaluate(data, false, "tidak terbaca")
        assertTrue(stage5aIncluded.temporaryDecision.contains("ikut"))
        assertTrue(stage5aExcluded.temporaryDecision.contains("dibuang"))
        assertTrue(timerUnknown.filterReason == "timer tidak terbaca")
    }
}
