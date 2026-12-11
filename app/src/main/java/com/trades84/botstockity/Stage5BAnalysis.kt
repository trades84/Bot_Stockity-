package com.trades84.botstockity

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.tanh

/** Stage 5B: Price Action dan Support/Resistance dari candle yang benar-benar terlihat. */
object Stage5BAnalysis {
    data class Result(val priceAction: FactorReading, val supportResistance: FactorReading, val diagnostics: Map<String, Any> = emptyMap())
    private data class Bar(val high: Double, val low: Double, val open: Double, val close: Double, val index: Int)
    private data class Pivot(val index: Int, val high: Double, val low: Double)
    private data class Zone(val center: Double, val lower: Double, val upper: Double, val touches: Int, val kind: String)

    fun evaluate(detected: List<DetectedCandle>, atrInput: Double, temporaryIncluded: Boolean): Result {
        // Candle sementara tidak boleh menjadi pivot; jika dibuang oleh 5A, ia juga tidak masuk hitungan.
        val visible = if (detected.lastOrNull()?.temporary == true && !temporaryIncluded) detected.dropLast(1) else detected
        val bars = visible.mapIndexed { index, candle ->
            // Sumbu Y terbalik: topY lebih kecil = harga lebih tinggi, maka high = -topY.
            val high = -(candle.topYPrecise.takeIf { it.isFinite() } ?: candle.topY.toDouble())
            // Sumbu Y terbalik: bottomY lebih besar = harga lebih rendah, maka low = -bottomY.
            val low = -(candle.bottomYPrecise.takeIf { it.isFinite() } ?: candle.bottomY.toDouble())
            // Sumbu Y terbalik: closeY lebih kecil = harga lebih tinggi, maka close = -closeY.
            val open = -(candle.openYPrecise.takeIf { it.isFinite() } ?: candle.openY.toDouble())
            val close = -(candle.closeYPrecise.takeIf { it.isFinite() } ?: candle.closeY.toDouble())
            Bar(high, low, open, close, index)
        }
        val closedBars = bars.takeIf { visible.lastOrNull()?.temporary != true } ?: bars.dropLast(1)
        val fallbackAtr = bars.map { it.high - it.low }.filter { it > 0.0 }.average().takeIf { it.isFinite() && it > 0.0 } ?: 1.0
        val atr = atrInput.takeIf { it.isFinite() && it > 1e-9 } ?: fallbackAtr
        val pivots = findPivots(closedBars)
        val (pa, paDiagnostics) = priceAction(closedBars, pivots, atr)
        val sr = supportResistance(bars, pivots, atr)
        val srCandidates = supportResistanceCandidateDiagnostics(bars, pivots, atr)
        val pivotRows = pivots.map { p -> mapOf("index" to p.index, "high" to (if (p.high.isFinite()) p.high else "tidak_ada"), "low" to (if (p.low.isFinite()) p.low else "tidak_ada")) }
        val tolerance = atr * 0.30
        val raw = pivots.flatMap { p -> listOfNotNull(if (p.high.isFinite()) Zone(p.high, p.high-tolerance, p.high+tolerance, 0, "resistance") else null, if (p.low.isFinite()) Zone(p.low, p.low-tolerance, p.low+tolerance, 0, "support") else null) }
        val merged = mergeZones(raw, tolerance)
        val zoneHits = merged.map { z -> val hits=bars.mapIndexedNotNull { i,bar -> if (if (z.kind == "resistance") abs(bar.high-z.center)<=tolerance else abs(bar.low-z.center)<=tolerance) i else null }; z to hits }
        val zones = zoneHits.filter { it.second.size >= 2 }.map { (z,hits) ->
            val lastBar = bars.lastOrNull()
            val previousBar = bars.getOrNull(bars.lastIndex - 1)
            val distanceAtr = if (lastBar == null || atr <= 1e-9) 0.0 else abs(lastBar.close - z.center) / atr
            val aboveResistance = z.kind == "resistance" && lastBar != null && lastBar.close > z.upper
            val belowSupport = z.kind == "support" && lastBar != null && lastBar.close < z.lower
            val heldBeyond = previousBar != null && if (z.kind == "resistance") previousBar.close > z.upper else previousBar.close < z.lower
            val breakout = (aboveResistance || belowSupport) && heldBeyond
            val rejectionResistance = z.kind == "resistance" && lastBar != null && lastBar.high >= z.lower && lastBar.close < z.lower
            val rejectionSupport = z.kind == "support" && lastBar != null && lastBar.low <= z.upper && lastBar.close > z.upper
            val strengthReason = "Zona: ${z.kind}\\nNilai tengah: ${fmt(z.center)}\\nSentuhan: ${hits.size}x\\n" +
                "Jarak: ${fmt(distanceAtr)} ATR\\nBreakout: ${breakout}; heldBeyond: ${heldBeyond}; " +
                "rejectionResistance: ${rejectionResistance}; rejectionSupport: ${rejectionSupport}\\n" +
                "Status kandidat skor: ${if (distanceAtr <= 1.5) "memenuhi batas jarak (<=1.5 ATR)" else "di luar batas jarak (>1.5 ATR)"}\\nATR: ${fmt(atr)}"
            mapOf("kind" to z.kind, "lower" to z.lower, "upper" to z.upper, "center" to z.center,
                "touchCount" to hits.size, "touchIndices" to hits, "distanceAtr" to distanceAtr,
                "strengthReason" to strengthReason)
        }
        val rejectedZones = zoneHits.filter { it.second.size < 2 }.map { (z,hits) -> mapOf("kind" to z.kind,"center" to z.center,"touchCount" to hits.size,"touchIndices" to hits,"reason" to "sentuhan kurang dari 2") }
        val pivotIndices = pivots.map { it.index }.toSet()
        val rejectedPivots = closedBars.mapIndexedNotNull { index, bar ->
            if (index in pivotIndices) null else mapOf("index" to index, "high" to bar.high, "low" to bar.low,
                "reason" to if (index < 2 || index >= closedBars.size - 2) "tidak memiliki dua candle tetangga kiri/kanan" else "bukan ekstrem dibanding dua candle kiri dan dua candle kanan")
        }
        return Result(pa, sr, mapOf("priceActionPivots" to pivotRows, "priceAction" to paDiagnostics, "supportResistanceZones" to zones, "supportResistanceCandidates" to srCandidates, "rejectedPivots" to rejectedPivots, "rejectedZones" to rejectedZones, "priceActionCandleCount" to closedBars.size, "supportResistanceCandleCount" to bars.size, "atr" to atr))
    }

    private fun mergeZones(raw: List<Zone>, tolerance: Double): List<Zone> {
        val merged = mutableListOf<Zone>()
        for (kind in listOf("resistance", "support")) {
            val sorted = raw.filter { it.kind == kind }.sortedBy { it.center }
            var cluster = mutableListOf<Zone>()
            fun flush() {
                if (cluster.isEmpty()) return
                val center = cluster.map { it.center }.average()
                merged += Zone(center, center - tolerance, center + tolerance, 0, kind)
                cluster = mutableListOf()
            }
            for (candidate in sorted) {
                if (cluster.isNotEmpty() && candidate.center - cluster.last().center > tolerance) flush()
                cluster += candidate
            }
            flush()
        }
        return merged
    }

    private fun findPivots(bars: List<Bar>): List<Pivot> {
        if (bars.size < 5) return emptyList()
        val out = mutableListOf<Pivot>()
        // Dua candle terakhir tidak dapat menjadi pivot karena membutuhkan dua candle kanan.
        for (i in 2 until bars.size - 2) {
            val current = bars[i]
            val neighbors = listOf(bars[i - 2], bars[i - 1], bars[i + 1], bars[i + 2])
            // Harga relatif = -Y: high yang lebih besar berarti wick lebih tinggi.
            val swingHigh = neighbors.all { current.high > it.high }
            // Harga relatif = -Y: low yang lebih kecil berarti wick lebih rendah.
            val swingLow = neighbors.all { current.low < it.low }
            if (swingHigh || swingLow) out.add(Pivot(i, if (swingHigh) current.high else Double.NaN,
                if (swingLow) current.low else Double.NaN))
        }
        return out
    }

    private fun priceAction(bars: List<Bar>, pivots: List<Pivot>, atr: Double): Pair<FactorReading, Map<String, Any>> {
        if (bars.size < 6) return reading(0.0, "Netral", 0.20, "Data closed candle belum cukup") to emptyMap()
        val highPivots = pivots.filter { it.high.isFinite() }.takeLast(3)
        val lowPivots = pivots.filter { it.low.isFinite() }.takeLast(3)
        val recent = (highPivots + lowPivots).sortedBy { it.index }.takeLast(6)
        val pivotMoves = mutableListOf<Double>()
        val moveDiagnostics = mutableListOf<Map<String, Any>>()
        for (i in 1 until highPivots.size) {
            val moveAtr = (highPivots[i].high - highPivots[i - 1].high) / atr.coerceAtLeast(1e-9)
            val mapped = tanh(moveAtr / 0.75)
            pivotMoves += mapped
            moveDiagnostics += mapOf("kind" to "high", "fromIndex" to highPivots[i - 1].index,
                "toIndex" to highPivots[i].index, "moveAtr" to moveAtr, "tanhMove" to mapped)
        }
        for (i in 1 until lowPivots.size) {
            val moveAtr = (lowPivots[i].low - lowPivots[i - 1].low) / atr.coerceAtLeast(1e-9)
            val mapped = tanh(moveAtr / 0.75)
            pivotMoves += mapped
            moveDiagnostics += mapOf("kind" to "low", "fromIndex" to lowPivots[i - 1].index,
                "toIndex" to lowPivots[i].index, "moveAtr" to moveAtr, "tanhMove" to mapped)
        }
        val structure = pivotMoves.average().takeIf { pivotMoves.isNotEmpty() } ?: 0.0
        val lastClose = bars.last().close
        val lastHighPivot = highPivots.lastOrNull()
        val lastLowPivot = lowPivots.lastOrNull()
        val breakoutAtr = when {
            lastHighPivot != null && lastClose > lastHighPivot.high ->
                (lastClose - lastHighPivot.high) / atr.coerceAtLeast(1e-9)
            lastLowPivot != null && lastClose < lastLowPivot.low ->
                -(lastLowPivot.low - lastClose) / atr.coerceAtLeast(1e-9)
            else -> 0.0
        }
        val breakoutSignal = tanh(breakoutAtr / 0.50)
        val finalArgument = (structure * 0.75 + breakoutSignal * 0.25) * 1.35
        val tanhResult = tanh(finalArgument)
        val cappedResult = tanhResult.coerceIn(-0.75, 0.75)
        val bullish = pivotMoves.count { it > 0.0 }
        val bearish = pivotMoves.count { it < 0.0 }
        val comparisons = pivotMoves.size
        val label = when {
            cappedResult > 0.06 -> "Bullish (HH/HL)"
            cappedResult < -0.06 -> "Bearish (LH/LL)"
            else -> "Netral"
        }
        val pivotText = recent.joinToString("; ") { p ->
            "c${p.index + 1}[H=${if (p.high.isFinite()) fmt(p.high) else "—"}, L=${if (p.low.isFinite()) fmt(p.low) else "—"}]"
        }.ifBlank { "belum terbentuk (perlu 2 candle kiri/kanan)" }
        val detail = "Pivot terakhir: $pivotText\nStruktur: bullish=$bullish bearish=$bearish pembanding=$comparisons\n" +
            "Gerak pivot/ATR: ${fmt(structure)}; breakout/ATR: ${fmt(breakoutAtr)}\nATR: ${fmt(atr)}\n" +
            "Strength: ${fmt(cappedResult)}\nDampak: ${fmt(cappedResult * 0.20 / 2)}\nBobot: 20%"
        val diagnostics = mapOf<String, Any>(
            "selectedHighPivots" to highPivots.map { mapOf("index" to it.index, "price" to it.high) },
            "selectedLowPivots" to lowPivots.map { mapOf("index" to it.index, "price" to it.low) },
            "pivotMoves" to moveDiagnostics,
            "structure" to structure,
            "breakoutAtr" to breakoutAtr,
            "breakoutSignal" to breakoutSignal,
            "argumentBeforeFinalTanh" to finalArgument,
            "tanhResult" to tanhResult,
            "resultAfterClamp" to cappedResult
        )
        return reading(cappedResult, label, 0.20, detail) to diagnostics
    }

    private fun supportResistanceCandidateDiagnostics(bars: List<Bar>, pivots: List<Pivot>, atr: Double): List<Map<String, Any>> {
        if (bars.isEmpty() || pivots.isEmpty() || atr <= 1e-9) return emptyList()
        val tolerance = atr * 0.30
        val raw = buildList {
            pivots.forEach { p ->
                if (p.high.isFinite()) add(Zone(p.high, p.high - tolerance, p.high + tolerance, 0, "resistance"))
                if (p.low.isFinite()) add(Zone(p.low, p.low - tolerance, p.low + tolerance, 0, "support"))
            }
        }
        val last = bars.last()
        val previous = bars.getOrNull(bars.lastIndex - 1)
        return mergeZones(raw, tolerance).mapNotNull { zone ->
            val touches = bars.count { bar ->
                if (zone.kind == "resistance") abs(bar.high - zone.center) <= tolerance
                else abs(bar.low - zone.center) <= tolerance
            }
            if (touches < 2) return@mapNotNull null
            val distanceAtr = abs(last.close - zone.center) / atr
            if (distanceAtr > 1.5) return@mapNotNull null
            val aboveResistance = zone.kind == "resistance" && last.close > zone.upper
            val belowSupport = zone.kind == "support" && last.close < zone.lower
            val heldBeyond = previous != null && if (zone.kind == "resistance") previous.close > zone.upper else previous.close < zone.lower
            val breakout = (aboveResistance || belowSupport) && heldBeyond
            val rejectionResistance = zone.kind == "resistance" && last.high >= zone.lower && last.close < zone.lower
            val rejectionSupport = zone.kind == "support" && last.low <= zone.upper && last.close > zone.upper
            mapOf("kind" to zone.kind, "center" to zone.center, "distanceAtr" to distanceAtr,
                "touches" to touches, "breakout" to breakout, "heldBeyond" to heldBeyond,
                "rejectionResistance" to rejectionResistance, "rejectionSupport" to rejectionSupport)
        }.sortedBy { it["distanceAtr"] as Double }
    }

    private fun supportResistance(bars: List<Bar>, pivots: List<Pivot>, atr: Double): FactorReading {
        if (bars.size < 6 || pivots.isEmpty()) return reading(0.0, "Tanpa zona", 0.15,
            "Pivot/zona belum terbentuk\nATR: ${fmt(atr)}\nStrength: 0.000\nDampak: 0.0000\nBobot: 15%")
        val tolerance = atr * 0.30
        val raw = buildList {
            pivots.forEach { p ->
                if (p.high.isFinite()) add(Zone(p.high, p.high - tolerance, p.high + tolerance, 0, "resistance"))
                if (p.low.isFinite()) add(Zone(p.low, p.low - tolerance, p.low + tolerance, 0, "support"))
            }
        }
        val zones = mergeZones(raw, tolerance)
        val counted = zones.map { zone ->
            val touches = bars.count { bar ->
                if (zone.kind == "resistance") abs(bar.high - zone.center) <= tolerance
                else abs(bar.low - zone.center) <= tolerance
            }
            zone.copy(touches = touches)
        }.filter { it.touches >= 2 }
        if (counted.isEmpty()) return reading(0.0, "Tanpa zona", 0.15,
            "Tidak ada zona dengan minimal 2 sentuhan\nToleransi zona: ${fmt(tolerance)} (${fmt(tolerance / atr)} ATR)\nATR: ${fmt(atr)}\nStrength: 0.000\nDampak: 0.0000\nBobot: 15%")
        val last = bars.last()
        val previous = bars.getOrNull(bars.lastIndex - 1)
        val candidates = counted.map { zone ->
            Triple(zone, abs(last.close - zone.center) / atr, zone.touches)
        }.filter { it.second <= 1.5 }.sortedBy { it.second }
        if (candidates.isEmpty()) return reading(0.0, "Tanpa zona", 0.15,
            "Harga lebih jauh dari 1.5 ATR dari zona\nZona valid: ${counted.size}\nATR: ${fmt(atr)}\nStrength: 0.000\nDampak: 0.0000\nBobot: 15%")

        // Jika beberapa zona sama dekat, agregasikan seluruh kandidat terdekat.
        // Resistance/support saling bertukar saat mirror; rata-rata bertanda menjaga antisimetri.
        val minDistance = candidates.first().second
        val nearest = candidates.filter { abs(it.second - minDistance) <= 1e-9 }
        fun candidateStrength(zone: Zone, distanceAtr: Double, touches: Int): Triple<Double, String, String> {
            val aboveResistance = zone.kind == "resistance" && last.close > zone.upper
            val belowSupport = zone.kind == "support" && last.close < zone.lower
            val heldBeyond = previous != null && if (zone.kind == "resistance") previous.close > zone.upper else previous.close < zone.lower
            val breakout = (aboveResistance || belowSupport) && heldBeyond
            val rejectionResistance = zone.kind == "resistance" && last.high >= zone.lower && last.close < zone.lower
            val rejectionSupport = zone.kind == "support" && last.low <= zone.upper && last.close > zone.upper
            val zonePower = (0.55 + 0.45 * (1.0 - kotlin.math.exp(-(touches - 1).coerceAtLeast(0) / 3.0))).coerceIn(0.0, 1.0)
            val penetrationAtr = if (zone.kind == "resistance") ((last.close - zone.upper) / atr).coerceAtLeast(0.0)
                else ((zone.lower - last.close) / atr).coerceAtLeast(0.0)
            val wickAtr = if (zone.kind == "resistance") ((last.high - zone.lower) / atr).coerceAtLeast(0.0)
                else ((zone.upper - last.low) / atr).coerceAtLeast(0.0)
            val bodyAtr = abs(last.close - last.open) / atr
            val wickShare = wickAtr / (wickAtr + bodyAtr + 1e-9)
            val breakoutStrength = (0.18 + 0.42 * (1.0 - kotlin.math.exp(-penetrationAtr / 0.75)) +
                if (heldBeyond) 0.16 else 0.0) * zonePower
            val rejectionStrength = (0.12 + 0.38 * (1.0 - kotlin.math.exp(-wickAtr / 0.65)) +
                0.18 * wickShare) * zonePower
            val proximity = (1.0 - distanceAtr / 1.5).coerceIn(0.0, 1.0)
            val proximityStrength = 0.62 * proximity * zonePower
            val direction = if (zone.kind == "resistance") 1.0 else -1.0
            val rawStrength = when {
                breakout -> direction * breakoutStrength
                rejectionResistance -> -rejectionStrength
                rejectionSupport -> rejectionStrength
                zone.kind == "resistance" -> -proximityStrength
                else -> proximityStrength
            }
            val label = when {
                breakout -> "Breakout terkonfirmasi"
                rejectionResistance || rejectionSupport -> "Penolakan zona"
                zone.kind == "resistance" -> "Dekat resistance (${touches}x)"
                else -> "Dekat support (${touches}x)"
            }
            return Triple(rawStrength.coerceIn(-0.85, 0.85), label,
                "Zona: ${zone.kind}\nNilai tengah: ${fmt(zone.center)}\nSentuhan: ${touches}x\nJarak: ${fmt(distanceAtr)} ATR\n" +
                    "Breakout: ${breakout}; heldBeyond: ${heldBeyond}; rejectionResistance: ${rejectionResistance}; rejectionSupport: ${rejectionSupport}\n" +
                    "ATR: ${fmt(atr)}")
        }
        val scored = nearest.map { candidateStrength(it.first, it.second, it.third) }
        val strength = scored.map { it.first }.average().coerceIn(-0.85, 0.85)
        val primary = scored.first()
        val detail = primary.third + if (nearest.size > 1) "\nKandidat seri terdekat: ${nearest.size}; strength dirata-rata secara simetris" else ""
        return reading(strength, primary.second, 0.15, detail + "\nStrength: ${fmt(strength)}\nDampak: ${fmt(strength * 0.15 / 2)}\nBobot: 15%")
    }

    private fun reading(strength: Double, label: String, weight: Double, detail: String): FactorReading {
        val bounded = strength.coerceIn(-1.0, 1.0)
        val buy = (50.0 + bounded * 50.0).toInt().coerceIn(0, 100)
        return FactorReading(bounded, label, buy, 100 - buy, weight, detail)
    }
    private fun fmt(value: Double) = "%.3f".format(java.util.Locale.US, value)
}
