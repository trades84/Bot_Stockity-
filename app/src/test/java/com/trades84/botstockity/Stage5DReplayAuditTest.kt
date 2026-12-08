package com.trades84.botstockity

import org.junit.Assert.assertTrue
import org.junit.Assert.assertEquals
import org.junit.Test
import kotlin.math.abs
import kotlin.random.Random
import java.io.ByteArrayInputStream
import java.util.Base64
import java.util.zip.InflaterInputStream

class Stage5DReplayAuditTest {
    private val names = listOf(
        "scan_candles_20261207_125710.json",
        "scan_candles_20261207_141906.json",
        "scan_candles_20261207_195511.json",
        "scan_candles_20261208_080701.json",
        "scan_candles_20261208_092506.json",
        "scan_candles_20261208_094203.json"
    )
    private fun resource(name: String) = javaClass.classLoader!!.getResourceAsStream(name)!!
        .bufferedReader().use { it.readText() }
    private fun num(src: String, key: String, default: Double = Double.NaN): Double =
        Regex("\"" + key + "\"\\s*:\\s*(-?[0-9]+(?:\\.[0-9]+)?(?:[eE][+-]?[0-9]+)?)")
            .find(src)?.groupValues?.get(1)?.toDouble() ?: default
    private fun str(src: String, key: String, default: String = ""): String =
        Regex("\"" + key + "\"\\s*:\\s*\"([^\"]*)\"").find(src)?.groupValues?.get(1) ?: default
    private fun bool(src: String, key: String): Boolean =
        Regex("\"" + key + "\"\\s*:\\s*(true|false)").find(src)?.groupValues?.get(1) == "true"

    private fun rawCandles(json: String): List<DetectedCandle> {
        val start = json.indexOf("\"candles\"")
        val arr = json.indexOf('[', start)
        require(start >= 0 && arr >= 0) { "array candles tidak ditemukan" }
        var depth = 0
        var inString = false
        var escaped = false
        var end = -1
        for (i in arr until json.length) {
            val ch = json[i]
            if (inString) {
                if (escaped) escaped = false
                else if (ch == '\\\\') escaped = true
                else if (ch == '"') inString = false
            } else {
                when (ch) {
                    '"' -> inString = true
                    '[' -> depth++
                    ']' -> {
                        depth--
                        if (depth == 0) { end = i; break }
                    }
                }
            }
        }
        require(end > arr) { "akhir array candles tidak ditemukan" }
        return Regex("\\{[^{}]*\\}").findAll(json.substring(arr + 1, end)).map { m ->
            val o = m.value
            val top = num(o, "topY").toInt(); val bottom = num(o, "bottomY").toInt()
            val bt = num(o, "bodyTopY").toInt(); val bb = num(o, "bodyBottomY").toInt()
            val open = num(o, "openY").toInt(); val close = num(o, "closeY").toInt()
            val x = num(o, "x").toFloat()
            DetectedCandle(x, x.toInt() - 2, x.toInt() + 2, str(o, "direction", "hijau"),
                top, bottom, bt, bb, open, close, 1f, false, bool(o, "temporary"),
                bool(o, "terpotongAtas"), bool(o, "terpotongBawah"),
                num(o, "topYPrecise", top.toDouble()), num(o, "bottomYPrecise", bottom.toDouble()),
                num(o, "bodyTopYPrecise", bt.toDouble()), num(o, "bodyBottomYPrecise", bb.toDouble()),
                num(o, "openYPrecise", open.toDouble()), num(o, "closeYPrecise", close.toDouble()))
        }.toList()
    }
    private fun factorCandles(json: String) = rawCandles(json).filterNot { it.clippedTop || it.clippedBottom }
    private fun mirror(a: List<DetectedCandle>) = a.map { x -> x.copy(
        direction = if (x.direction == "hijau") "merah" else "hijau",
        topY = -x.bottomY, bottomY = -x.topY,
        bodyTopY = -x.bodyBottomY, bodyBottomY = -x.bodyTopY,
        openY = -x.openY, closeY = -x.closeY,
        topYPrecise = -x.bottomYPrecise, bottomYPrecise = -x.topYPrecise,
        bodyTopYPrecise = -x.bodyBottomYPrecise, bodyBottomYPrecise = -x.bodyTopYPrecise,
        openYPrecise = -x.openYPrecise, closeYPrecise = -x.closeYPrecise
    ) }
    private fun scaled(a: List<DetectedCandle>, k: Double) = a.map { x -> x.copy(
        topY = (x.topY * k).toInt(), bottomY = (x.bottomY * k).toInt(),
        bodyTopY = (x.bodyTopY * k).toInt(), bodyBottomY = (x.bodyBottomY * k).toInt(),
        openY = (x.openY * k).toInt(), closeY = (x.closeY * k).toInt(),
        topYPrecise = x.topYPrecise * k, bottomYPrecise = x.bottomYPrecise * k,
        bodyTopYPrecise = x.bodyTopYPrecise * k, bodyBottomYPrecise = x.bodyBottomYPrecise * k,
        openYPrecise = x.openYPrecise * k, closeYPrecise = x.closeYPrecise * k
    ) }
    private fun partiallyScaled(a: List<DetectedCandle>, k: Double) = a.mapIndexed { i, x ->
        if (i < a.size / 2) x else x.copy(
            topY = (x.topY * k).toInt(), bottomY = (x.bottomY * k).toInt(),
            bodyTopY = (x.bodyTopY * k).toInt(), bodyBottomY = (x.bodyBottomY * k).toInt(),
            openY = (x.openY * k).toInt(), closeY = (x.closeY * k).toInt(),
            topYPrecise = x.topYPrecise * k, bottomYPrecise = x.bottomYPrecise * k,
            bodyTopYPrecise = x.bodyTopYPrecise * k, bodyBottomYPrecise = x.bodyBottomYPrecise * k,
            openYPrecise = x.openYPrecise * k, closeYPrecise = x.closeYPrecise * k
        )
    }
    private fun spaced(a: List<DetectedCandle>, px: Float) = a.mapIndexed { i, x ->
        x.copy(centerX = i * px, leftX = (i * px).toInt() - 2, rightX = (i * px).toInt() + 2)
    }
    private data class Output(
        val factors: List<Double>,
        val atr: Double,
        val stage5B: Stage5BAnalysis.Result,
        val legacy5B: LegacyStage5BAnalysis.Result
    )
    private fun output(candles: List<DetectedCandle>, timer: String): Output {
        val m = MarketAnalysis.evaluate(candles, true, timer)
        val included = m.temporaryDecision.contains("ikut")
        val b = Stage5BAnalysis.evaluate(candles, m.atr, included)
        val legacy = LegacyStage5BAnalysis.evaluate(candles, m.atr, included)
        val c = Stage5CAnalysis.candlestick(candles, m.candleAgeSeconds)
        val d = Stage5CAnalysis.bollingerEma(candles, m.candleAgeSeconds)
        return Output(listOf(m.trend?.strength ?: 0.0, b.priceAction.strength, b.supportResistance.strength,
            m.momentum?.strength ?: 0.0, c.strength, d.strength), m.atr, b, legacy)
    }
    private fun newV3Fixture(): String {
        val encoded = resource("scan_candles_20261208_115604.json.deflate.b64").trim()
        val bytes = Base64.getDecoder().decode(encoded)
        return InflaterInputStream(ByteArrayInputStream(bytes)).bufferedReader().use { it.readText() }
    }

    private fun jsonFactors(json: String): Map<String, Double> {
        val block = Regex("\"factorStrengths\"\\s*:\\s*\\{([^}]*)\\}").find(json)?.groupValues?.get(1) ?: ""
        return listOf("Trend", "Momentum", "PriceAction", "SupportResistance", "Candlestick", "BollingerEMA")
            .associateWith { num(block, it) }
    }
    private val labels = listOf("Trend", "PriceAction", "S/R", "Momentum", "Candlestick", "BollingerEMA")

    @Test fun replayAllSixRealScansAndCompareV221WithV227() {
        println("5D_REPLAY | scan | factor | json | replay_v221 | delta_v221 | replay_v227 | delta_v227")
        for (name in names) {
            val json = resource(name)
            val candles = factorCandles(json)
            val timer = str(json, "scanBuyTime", str(json, "buyTimeAtScan", "00:45"))
            val result = output(candles, timer)
            val stored = jsonFactors(json)
            val legacyValues = listOf(
                result.factors[0], result.legacy5B.priceAction.strength,
                result.legacy5B.supportResistance.strength, result.factors[3],
                result.factors[4], result.factors[5]
            )
            val currentValues = result.factors
            val keys = listOf("Trend", "PriceAction", "SupportResistance", "Momentum", "Candlestick", "BollingerEMA")
            for (i in keys.indices) {
                val expected = stored[keys[i]] ?: Double.NaN
                val old = legacyValues[i]; val now = currentValues[i]
                println("5D_REPLAY | $name | ${labels[i]} | $expected | $old | ${abs(expected-old)} | $now | ${abs(expected-now)}")
            }
            println("5D_REPLAY_ATR | $name | json=${num(json, "atr")} | replay_5A=${result.atr} | candleCount=${candles.size} | timer=$timer")
            val pa = result.stage5B.diagnostics["priceAction"] as? Map<*, *> ?: emptyMap<Any, Any>()
            println("5D_PA_TRACE | $name | pivotsHigh=${pa["selectedHighPivots"]} | pivotsLow=${pa["selectedLowPivots"]} | moves=${pa["pivotMoves"]} | structure=${pa["structure"]} | breakoutAtr=${pa["breakoutAtr"]} | breakoutSignal=${pa["breakoutSignal"]} | argument=${pa["argumentBeforeFinalTanh"]} | tanh=${pa["tanhResult"]} | clamp=${pa["resultAfterClamp"]}")
            println("5D_ATR_DELTA | $name | jsonMinusReplay=${num(json, "atr") - result.atr} | note=selisih dicatat, bukan disamarkan sebagai kecocokan")
        }
    }

    @Test fun mirrorSixScansAndPrintSRCandidatesBeforeAfter() {
        println("5D_MIRROR6 | scan | factor | original | mirror | error")
        for (name in names) {
            val json = resource(name)
            val candles = factorCandles(json)
            val timer = str(json, "scanBuyTime", str(json, "buyTimeAtScan", "00:45"))
            val original = output(candles, timer)
            val mirrored = output(mirror(candles), timer)
            val oldSrError = abs(original.legacy5B.supportResistance.strength + mirrored.legacy5B.supportResistance.strength)
            val newSrError = abs(original.stage5B.supportResistance.strength + mirrored.stage5B.supportResistance.strength)
            if (name.contains("195511")) {
                println("5D_SR_BEFORE_AFTER_MARKET_ATR | $name | legacyOriginal=${original.legacy5B.supportResistance.strength} | legacyMirror=${mirrored.legacy5B.supportResistance.strength} | errorBefore=$oldSrError | currentOriginal=${original.stage5B.supportResistance.strength} | currentMirror=${mirrored.stage5B.supportResistance.strength} | errorAfter=$newSrError")
                println("5D_SR_CANDIDATES_MARKET_ATR | original | ${original.stage5B.diagnostics["supportResistanceCandidates"]}")
                println("5D_SR_CANDIDATES_MARKET_ATR | mirror | ${mirrored.stage5B.diagnostics["supportResistanceCandidates"]}")
                val market = MarketAnalysis.evaluate(candles, true, timer)
                val includeTemporary = market.temporaryDecision.contains("ikut")
                val recordedAtr = num(json, "atr", market.atr)
                val legacyRecorded = LegacyStage5BAnalysis.evaluate(candles, recordedAtr, includeTemporary)
                val legacyMirrorRecorded = LegacyStage5BAnalysis.evaluate(mirror(candles), recordedAtr, includeTemporary)
                val currentRecorded = Stage5BAnalysis.evaluate(candles, recordedAtr, includeTemporary)
                val currentMirrorRecorded = Stage5BAnalysis.evaluate(mirror(candles), recordedAtr, includeTemporary)
                val beforeRecorded = abs(legacyRecorded.supportResistance.strength + legacyMirrorRecorded.supportResistance.strength)
                val afterRecorded = abs(currentRecorded.supportResistance.strength + currentMirrorRecorded.supportResistance.strength)
                println("5D_SR_BEFORE_AFTER_JSON_ATR | $name | atrJson=$recordedAtr | legacyOriginal=${legacyRecorded.supportResistance.strength} | legacyMirror=${legacyMirrorRecorded.supportResistance.strength} | errorBefore=$beforeRecorded | currentOriginal=${currentRecorded.supportResistance.strength} | currentMirror=${currentMirrorRecorded.supportResistance.strength} | errorAfter=$afterRecorded")
                println("5D_SR_CANDIDATES_JSON_ATR | original | ${currentRecorded.diagnostics["supportResistanceCandidates"]}")
                println("5D_SR_CANDIDATES_JSON_ATR | mirror | ${currentMirrorRecorded.diagnostics["supportResistanceCandidates"]}")
            }
            for (i in labels.indices) {
                val error = abs(original.factors[i] + mirrored.factors[i])
                println("5D_MIRROR6 | $name | ${labels[i]} | ${original.factors[i]} | ${mirrored.factors[i]} | $error")
                assertTrue("mirror ${labels[i]} $name error=$error", error < 0.02)
            }
            assertTrue("S/R 5D current mirror $name error=$newSrError", newSrError < 0.02)
        }
    }

    @Test fun printScaleAndSpacingDeltasForSixScans() {
        for (name in names) {
            val json = resource(name)
            val candles = factorCandles(json)
            val timer = str(json, "scanBuyTime", str(json, "buyTimeAtScan", "00:45"))
            val base = output(candles, timer).factors
            for (k in listOf(0.5, 2.0)) {
                val changed = output(scaled(candles, k), timer).factors
                for (i in base.indices) {
                    val delta = abs(base[i] - changed[i])
                    println("5D_SCALE6 | $name | ${labels[i]} | scale=$k | base=${base[i]} | changed=${changed[i]} | delta=$delta")
                    assertTrue("scale ${labels[i]} $name x$k delta=$delta", delta < 0.02)
                }
            }
            for (px in listOf(7.5f, 12.5f, 19.0f)) {
                val changed = output(spaced(candles, px), timer).factors
                for (i in base.indices) {
                    val delta = abs(base[i] - changed[i])
                    println("5D_SPACING6 | $name | ${labels[i]} | px=$px | base=${base[i]} | changed=${changed[i]} | delta=$delta")
                    assertTrue("spacing ${labels[i]} $name $px delta=$delta", delta < 1e-9)
                }
            }
        }
    }

    @Test fun negativeControlPartialScaleMustBeDetected() {
        println("5D_NEGATIVE_CONTROL | scan | transform | maxDelta | scientific")
        for (name in names) {
            val json = resource(name)
            val candles = factorCandles(json)
            val timer = str(json, "scanBuyTime", str(json, "buyTimeAtScan", "00:45"))
            val baseline = output(candles, timer).factors
            val wrong = output(partiallyScaled(candles, 2.0), timer).factors
            val deltas = baseline.indices.map { abs(baseline[it] - wrong[it]) }
            val maxDelta = deltas.maxOrNull() ?: 0.0
            val scientific = String.format(java.util.Locale.US, "%.6e", maxDelta)
            println("5D_NEGATIVE_CONTROL | $name | scale-second-half-only=2.0 | maxDelta=$maxDelta | sci=$scientific")
            assertTrue("negative control must be detected for $name; delta=$scientific", maxDelta > 1e-3)
        }
    }

    @Test fun legacyFixturesDeclareMissingReplayInputs() {
        for (name in names) {
            val json = resource(name)
            val hasIndices = json.contains("\"factorInputIndices\"")
            val hasAtrInputs = json.contains("\"factorAtrInputs\"")
            val hasVersion = json.contains("\"apkVersionName\"") && json.contains("\"apkVersionCode\"")
            println("5D_LEGACY_INPUT_COMPLETENESS | " + name + " | indices=" + hasIndices + " | factorAtr=" + hasAtrInputs + " | apkVersion=" + hasVersion + " | exactReplay=" + (hasIndices && hasAtrInputs && hasVersion))
            assertTrue("fixture lama memang belum punya input snapshot; jangan klaim exact replay", !hasIndices && !hasAtrInputs && !hasVersion)
        }
    }

    @Test fun priceActionAndSRRandom1000RepeatedNeutralMedian() {
        val pa = mutableListOf<Double>(); val sr = mutableListOf<Double>()
        repeat(1000) { seed ->
            val rnd = Random(54_000 + seed)
            var p = 1000.0
            val candles = (0 until 42).map { i ->
                val old = p; p += rnd.nextDouble(-18.0, 18.0)
                val high = maxOf(old, p) + rnd.nextDouble(1.0, 8.0)
                val low = minOf(old, p) - rnd.nextDouble(1.0, 8.0)
                val x = i * 12.5f
                DetectedCandle(x, i * 12, i * 12 + 5, if (p >= old) "hijau" else "merah",
                    -high.toInt(), -low.toInt(), -maxOf(old, p).toInt(), -minOf(old, p).toInt(),
                    -old.toInt(), -p.toInt(), 1f, false, i == 41,
                    topYPrecise = -high, bottomYPrecise = -low,
                    bodyTopYPrecise = -maxOf(old, p), bodyBottomYPrecise = -minOf(old, p),
                    openYPrecise = -old, closeYPrecise = -p)
            }
            val m = MarketAnalysis.evaluate(candles, true, "00:40")
            val b = Stage5BAnalysis.evaluate(candles, m.atr, m.temporaryDecision.contains("ikut"))
            pa += b.priceAction.strength; sr += b.supportResistance.strength
        }
        fun report(name: String, values: List<Double>) {
            val sorted = values.sorted()
            val median = (sorted[499] + sorted[500]) / 2.0
            val unique = values.map { it.toBits() }.toSet().size
            val repeatedPct = (values.size - unique) * 100.0 / values.size
            val neutralPct = values.count { abs(it) < 1e-12 } * 100.0 / values.size
            println("5D_RANDOM1000 | $name | n=${values.size} | repeated_value_pct=$repeatedPct | neutral_pct=$neutralPct | median=$median | unique=$unique")
        }
        report("PriceAction", pa); report("S/R", sr)
        assertTrue(pa.size == 1000 && sr.size == 1000)
    }
    @Test fun replayNewV3FixtureMatchesStoredFactorStrengthsTo1e12() {
        val json = newV3Fixture()
        val candles = factorCandles(json)
        assertEquals(41, candles.size)
        val scanTimer = str(json, "scanBuyTime")
        val result = output(candles, scanTimer)
        val stored = jsonFactors(json)
        val keys = listOf("Trend", "PriceAction", "SupportResistance", "Momentum", "Candlestick", "BollingerEMA")
        val labels = listOf("Trend", "Price Action", "S/R", "Momentum", "Candlestick", "Bollinger + EMA")
        println("5D_V3_EXACT_REPLAY | scan_candles_20261208_115604.json | factor | tersimpan | replay_produksi | delta")
        for (i in keys.indices) {
            val expected = stored[keys[i]] ?: Double.NaN
            val actual = result.factors[i]
            val delta = abs(expected - actual)
            println("5D_V3_EXACT_REPLAY | ${labels[i]} | $expected | $actual | $delta")
            assertTrue("replay ${labels[i]} delta=$delta harus <= 1e-12", delta <= 1e-12)
        }
        val indicesBlock = Regex("\\\"factorInputIndices\\\"\\s*:\\s*\\{[\\s\\S]*?\\\"BollingerEMA\\\"\\s*:\\s*\\[([^]]*)]")
            .find(json)?.groupValues?.get(1) ?: error("factorInputIndices.BollingerEMA tidak ditemukan")
        val bollingerIndexCount = indicesBlock.split(',').count { it.trim().isNotEmpty() }
        val market = MarketAnalysis.evaluate(candles, true, scanTimer)
        val bollingerReplay = Stage5CAnalysis.bollingerEma(candles, market.candleAgeSeconds)
        val bollingerReplayCount = bollingerReplay.diagnostics["candleCount"] as? Int ?: -1
        println("5D_V3_BOLLINGER_COUNT | indices=$bollingerIndexCount | replay=$bollingerReplayCount | fixtureLegacyCount=${num(json, "bollingerEmaCount", -1.0)}")
        assertEquals(41, bollingerIndexCount)
        assertEquals(bollingerIndexCount, bollingerReplayCount)
        val oldArgument = str(json, "buyTimerArgumentPassedToMarketAnalysis")
        println("5D_V3_TIMER_SNAPSHOT | scan=$scanTimer | fixtureArgument=$oldArgument | replayArgument=$scanTimer | policy=gunakan snapshot SCAN tanpa +1 detik")
    }


}
