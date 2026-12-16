package com.trades84.botstockity

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.tanh

/** Stage 5B: Price Action dan Support/Resistance dari candle yang benar-benar terlihat. */
object LegacyStage5BAnalysis {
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
        val pa = priceAction(closedBars, pivots, atr)
        val sr = supportResistance(bars, pivots, atr)
        val pivotRows = pivots.map { p -> mapOf("index" to p.index, "high" to (if (p.high.isFinite()) p.high else "tidak_ada"), "low" to (if (p.low.isFinite()) p.low else "tidak_ada")) }
        val tolerance = atr * 0.30
        val raw = pivots.flatMap { p -> listOfNotNull(if (p.high.isFinite()) Zone(p.high, p.high-tolerance, p.high+tolerance, 0, "resistance") else null, if (p.low.isFinite()) Zone(p.low, p.low-tolerance, p.low+tolerance, 0, "support") else null) }
        val merged = mutableListOf<Zone>()
        raw.sortedBy { it.center }.forEach { z -> val ix = merged.indexOfFirst { it.kind == z.kind && abs(it.center-z.center) <= tolerance }; if (ix < 0) merged.add(z) else { val center=(merged[ix].center+z.center)/2.0; merged[ix]=Zone(center,center-tolerance,center+tolerance,0,z.kind) } }
        val zoneHits = merged.map { z -> val hits=bars.mapIndexedNotNull { i,bar -> if (if (z.kind == "resistance") abs(bar.high-z.center)<=tolerance else abs(bar.low-z.center)<=tolerance) i else null }; z to hits }
        val zones = zoneHits.filter { it.second.size >= 2 }.map { (z,hits) -> mapOf("kind" to z.kind,"lower" to z.lower,"upper" to z.upper,"center" to z.center,"touchCount" to hits.size,"touchIndices" to hits,"distanceAtr" to (if (bars.isEmpty() || atr<=1e-9) 0.0 else abs(bars.last().close-z.center)/atr),"strengthReason" to sr.detail) }
        val rejectedZones = zoneHits.filter { it.second.size < 2 }.map { (z,hits) -> mapOf("kind" to z.kind,"center" to z.center,"touchCount" to hits.size,"touchIndices" to hits,"reason" to "sentuhan kurang dari 2") }
        val pivotIndices = pivots.map { it.index }.toSet()
        val rejectedPivots = closedBars.mapIndexedNotNull { index, bar ->
            if (index in pivotIndices) null else mapOf("index" to index, "high" to bar.high, "low" to bar.low,
                "reason" to if (index < 2 || index >= closedBars.size - 2) "tidak memiliki dua candle tetangga kiri/kanan" else "bukan ekstrem dibanding dua candle kiri dan dua candle kanan")
        }
        return Result(pa, sr, mapOf("priceActionPivots" to pivotRows, "supportResistanceZones" to zones, "rejectedPivots" to rejectedPivots, "rejectedZones" to rejectedZones, "priceActionCandleCount" to closedBars.size, "supportResistanceCandleCount" to bars.size, "atr" to atr))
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

    private fun priceAction(bars: List<Bar>, pivots: List<Pivot>, atr: Double): FactorReading {
        if (bars.size < 6) return reading(0.0, "Netral", 0.20, "Data closed candle belum cukup")
        val highPivots = pivots.filter { it.high.isFinite() }.takeLast(3)
        val lowPivots = pivots.filter { it.low.isFinite() }.takeLast(3)
        val recent = (highPivots + lowPivots).sortedBy { it.index }.takeLast(6)
        var bullish = 0
        var bearish = 0
        var comparisons = 0
        for (i in 1 until highPivots.size) {
            comparisons++
            if (highPivots[i].high > highPivots[i - 1].high) bullish++
            else if (highPivots[i].high < highPivots[i - 1].high) bearish++
        }
        for (i in 1 until lowPivots.size) {
            comparisons++
            if (lowPivots[i].low > lowPivots[i - 1].low) bullish++
            else if (lowPivots[i].low < lowPivots[i - 1].low) bearish++
        }
        // Price Action hanya menilai struktur HH/HL versus LH/LL.
        // Breakout zona sepenuhnya menjadi tanggung jawab Support/Resistance.
        val structure = if (comparisons == 0) 0.0 else (bullish - bearish).toDouble() / comparisons
        // Skala lebih landai: random walk dengan sedikit pivot tidak langsung jenuh di dua kutub.
        val strength = tanh(structure * 0.85).coerceIn(-0.75, 0.75)
        val label = when {
            strength > 0.06 -> "Bullish (HH/HL)"
            strength < -0.06 -> "Bearish (LH/LL)"
            else -> "Netral"
        }
        val pivotText = recent.joinToString("; ") { p ->
            "c${p.index + 1}[H=${if (p.high.isFinite()) fmt(p.high) else "—"}, L=${if (p.low.isFinite()) fmt(p.low) else "—"}]"
        }.ifBlank { "belum terbentuk (perlu 2 candle kiri/kanan)" }
        val detail = "Pivot terakhir: $pivotText\nStruktur: bullish=$bullish bearish=$bearish pembanding=$comparisons\n" +
            "Breakout zona: dinilai di Support/Resistance (tidak dihitung ulang di Price Action)\nATR: ${fmt(atr)}\n" +
            "Strength: ${fmt(strength)}\nDampak: ${fmt(strength * 0.20 / 2)}\nBobot: 20%"
        return reading(strength, label, 0.20, detail)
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
        val zones = mutableListOf<Zone>()
        raw.sortedBy { it.center }.forEach { candidate ->
            val existing = zones.indexOfFirst { it.kind == candidate.kind && abs(it.center - candidate.center) <= tolerance }
            if (existing < 0) zones.add(candidate)
            else {
                val old = zones[existing]
                val center = (old.center + candidate.center) / 2.0
                zones[existing] = Zone(center, center - tolerance, center + tolerance, old.touches, old.kind)
            }
        }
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
            val distance = abs(last.close - zone.center)
            Triple(zone, distance / atr, zone.touches)
        }.filter { it.second <= 1.5 }.sortedBy { it.second }
        if (candidates.isEmpty()) return reading(0.0, "Tanpa zona", 0.15,
            "Harga lebih jauh dari 1.5 ATR dari zona\nZona valid: ${counted.size}\nATR: ${fmt(atr)}\nStrength: 0.000\nDampak: 0.0000\nBobot: 15%")
        val (zone, distanceAtr, touches) = candidates.first()
        val aboveResistance = zone.kind == "resistance" && last.close > zone.upper
        val belowSupport = zone.kind == "support" && last.close < zone.lower
        val heldBeyond = previous != null && if (zone.kind == "resistance") previous.close > zone.upper else previous.close < zone.lower
        val breakout = (aboveResistance || belowSupport) && heldBeyond
        val rejectionResistance = zone.kind == "resistance" && last.high >= zone.lower && last.close < zone.lower
        val rejectionSupport = zone.kind == "support" && last.low <= zone.upper && last.close > zone.upper

        // Kekuatan zona naik bertahap menurut sentuhan; tidak ada angka tetap per kategori.
        val zonePower = (0.55 + 0.45 * (1.0 - kotlin.math.exp(-(touches - 1).coerceAtLeast(0) / 3.0))).coerceIn(0.0, 1.0)
        val penetrationAtr = when (zone.kind) {
            "resistance" -> ((last.close - zone.upper) / atr).coerceAtLeast(0.0)
            else -> ((zone.lower - last.close) / atr).coerceAtLeast(0.0)
        }
        val wickAtr = when (zone.kind) {
            "resistance" -> ((last.high - zone.lower) / atr).coerceAtLeast(0.0)
            else -> ((zone.upper - last.low) / atr).coerceAtLeast(0.0)
        }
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
        val strength = rawStrength.coerceIn(-0.85, 0.85)
        val label = when {
            breakout -> "Breakout terkonfirmasi"
            rejectionResistance || rejectionSupport -> "Penolakan zona"
            zone.kind == "resistance" -> "Dekat resistance (${touches}x)"
            else -> "Dekat support (${touches}x)"
        }
        val detail = "Zona: ${zone.kind}\nNilai tengah: ${fmt(zone.center)}\nRentang: ${fmt(zone.lower)} – ${fmt(zone.upper)}\n" +
            "Sentuhan: ${touches}x (faktor zona ${fmt(zonePower)})\nJarak: ${fmt(distanceAtr)} ATR\n" +
            "Penetrasi breakout: ${fmt(penetrationAtr)} ATR\nBertahan >1 candle: ${if (heldBeyond) "ya" else "tidak"}\n" +
            "Wick masuk zona: ${fmt(wickAtr)} ATR; body: ${fmt(bodyAtr)} ATR; rasio wick: ${fmt(wickShare)}\n" +
            "ATR: ${fmt(atr)}\nStrength: ${fmt(strength)}\nDampak: ${fmt(strength * 0.15 / 2)}\nBobot: 15%"
        return reading(strength, label, 0.15, detail)
    }

    private fun reading(strength: Double, label: String, weight: Double, detail: String): FactorReading {
        val bounded = strength.coerceIn(-1.0, 1.0)
        val buy = (50.0 + bounded * 50.0).toInt().coerceIn(0, 100)
        return FactorReading(bounded, label, buy, 100 - buy, weight, detail)
    }
    private fun fmt(value: Double) = "%.3f".format(java.util.Locale.US, value)
}
