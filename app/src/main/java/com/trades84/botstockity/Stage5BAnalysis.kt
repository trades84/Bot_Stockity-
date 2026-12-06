package com.trades84.botstockity

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.tanh

/** Stage 5B: Price Action dan Support/Resistance dari candle yang benar-benar terlihat. */
object Stage5BAnalysis {
    data class Result(val priceAction: FactorReading, val supportResistance: FactorReading)
    private data class Bar(val high: Double, val low: Double, val close: Double, val index: Int)
    private data class Pivot(val index: Int, val high: Double, val low: Double)
    private data class Zone(val center: Double, val lower: Double, val upper: Double, val touches: Int, val kind: String)

    fun evaluate(detected: List<DetectedCandle>, atrInput: Double, temporaryIncluded: Boolean): Result {
        // Candle sementara tidak boleh menjadi pivot; jika dibuang oleh 5A, ia juga tidak masuk hitungan.
        val visible = if (detected.lastOrNull()?.temporary == true && !temporaryIncluded) detected.dropLast(1) else detected
        val bars = visible.mapIndexed { index, candle ->
            // Sumbu Y terbalik: topY lebih kecil = harga lebih tinggi, maka high = -topY.
            val high = -candle.topY.toDouble()
            // Sumbu Y terbalik: bottomY lebih besar = harga lebih rendah, maka low = -bottomY.
            val low = -candle.bottomY.toDouble()
            // Sumbu Y terbalik: closeY lebih kecil = harga lebih tinggi, maka close = -closeY.
            val close = -candle.closeY.toDouble()
            Bar(high, low, close, index)
        }
        val closedBars = bars.takeIf { visible.lastOrNull()?.temporary != true } ?: bars.dropLast(1)
        val fallbackAtr = bars.map { it.high - it.low }.filter { it > 0.0 }.average().takeIf { it.isFinite() && it > 0.0 } ?: 1.0
        val atr = atrInput.takeIf { it.isFinite() && it > 1e-9 } ?: fallbackAtr
        val pivots = findPivots(closedBars)
        return Result(priceAction(closedBars, pivots, atr), supportResistance(bars, pivots, atr))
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
            // Harga relatif = -Y: high lebih besar berarti higher-high (bullish).
            if (highPivots[i].high > highPivots[i - 1].high) bullish++
            else if (highPivots[i].high < highPivots[i - 1].high) bearish++
        }
        for (i in 1 until lowPivots.size) {
            comparisons++
            // Harga relatif = -Y: low lebih besar berarti higher-low (bullish).
            if (lowPivots[i].low > lowPivots[i - 1].low) bullish++
            else if (lowPivots[i].low < lowPivots[i - 1].low) bearish++
        }
        val structure = if (comparisons == 0) 0.0 else (bullish - bearish).toDouble() / comparisons
        val last = bars.last()
        val previousFive = bars.takeLast(6).dropLast(1)
        val priorHigh = previousFive.maxOfOrNull { it.high } ?: last.high
        val priorLow = previousFive.minOfOrNull { it.low } ?: last.low
        // Harga relatif = -Y: close lebih besar dari high sebelumnya adalah breakout ke atas.
        val upBreak = last.close > priorHigh
        // Harga relatif = -Y: close lebih kecil dari low sebelumnya adalah breakout ke bawah.
        val downBreak = last.close < priorLow
        val breakout = when { upBreak -> 1.0; downBreak -> -1.0; else -> 0.0 }
        val normalizedStructure = tanh(structure * 1.7)
        val strength = tanh((normalizedStructure * 0.78 + breakout * 0.22) * 1.25).coerceIn(-1.0, 1.0)
        val label = when {
            upBreak || downBreak -> "Breakout"
            strength > 0.06 -> "Bullish"
            strength < -0.06 -> "Bearish"
            else -> "Netral"
        }
        val pivotText = recent.joinToString("; ") { p ->
            "c${p.index + 1}[H=${if (p.high.isFinite()) fmt(p.high) else "—"}, L=${if (p.low.isFinite()) fmt(p.low) else "—"}]"
        }.ifBlank { "belum terbentuk (perlu 2 candle kiri/kanan)" }
        val detail = "Pivot terakhir: ${pivotText}\nStruktur: bullish=${bullish} bearish=${bearish} pembanding=${comparisons}\n" +
            "Breakout: ${when { upBreak -> "atas"; downBreak -> "bawah"; else -> "tidak ada" }}\nATR: ${fmt(atr)}\n" +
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
            val distance = if (zone.kind == "resistance") abs(zone.center - last.close) else abs(last.close - zone.center)
            Triple(zone, distance / atr, zone.touches)
        }.filter { it.second <= 1.5 }.sortedBy { it.second }
        if (candidates.isEmpty()) return reading(0.0, "Tanpa zona", 0.15,
            "Harga lebih jauh dari 1.5 ATR dari zona\nZona valid: ${counted.size}\nATR: ${fmt(atr)}\nStrength: 0.000\nDampak: 0.0000\nBobot: 15%")
        val (zone, distanceAtr, touches) = candidates.first()
        val aboveResistance = zone.kind == "resistance" &&
            // Harga relatif = -Y: dua close di atas batas atas resistance mengonfirmasi breakout bullish.
            last.close > zone.upper && previous != null && previous.close > zone.upper
        val belowSupport = zone.kind == "support" &&
            // Harga relatif = -Y: dua close di bawah batas bawah support mengonfirmasi breakout bearish.
            last.close < zone.lower && previous != null && previous.close < zone.lower
        val rejectionResistance = zone.kind == "resistance" &&
            // Harga relatif = -Y: wick high masuk zona, tetapi close kembali di bawah zona.
            last.high >= zone.lower && last.close < zone.lower
        val rejectionSupport = zone.kind == "support" &&
            // Harga relatif = -Y: wick low masuk zona, tetapi close kembali di atas zona.
            last.low <= zone.upper && last.close > zone.upper
        val proximity = (1.5 - distanceAtr).coerceAtLeast(0.0) / 1.5
        val zonePower = (1.0 - kotlin.math.exp(-touches / 2.0)).coerceIn(0.0, 1.0)
        val rawStrength = when {
            aboveResistance -> 0.95
            belowSupport -> -0.95
            rejectionResistance -> -0.80
            rejectionSupport -> 0.80
            zone.kind == "resistance" && last.close <= zone.center -> -proximity * zonePower
            zone.kind == "support" && last.close >= zone.center -> proximity * zonePower
            else -> 0.0
        }
        val strength = if (aboveResistance || belowSupport || rejectionResistance || rejectionSupport) rawStrength
            else tanh(rawStrength * 1.35).coerceIn(-1.0, 1.0)
        val label = when {
            aboveResistance || belowSupport -> "Breakout"
            zone.kind == "resistance" -> "Dekat resistance (${touches}x)"
            else -> "Dekat support (${touches}x)"
        }
        val detail = "Zona: ${zone.kind}\nNilai tengah: ${fmt(zone.center)}\nRentang: ${fmt(zone.lower)} – ${fmt(zone.upper)}\n" +
            "Sentuhan: ${touches}x\nJarak: ${fmt(distanceAtr)} ATR\nATR: ${fmt(atr)}\n" +
            "Penolakan: ${if (rejectionResistance || rejectionSupport) "ya" else "tidak"}\n" +
            "Strength: ${fmt(strength)}\nDampak: ${fmt(strength * 0.15 / 2)}\nBobot: 15%"
        return reading(strength, label, 0.15, detail)
    }

    private fun reading(strength: Double, label: String, weight: Double, detail: String): FactorReading {
        val bounded = strength.coerceIn(-1.0, 1.0)
        val buy = (50.0 + bounded * 50.0).toInt().coerceIn(0, 100)
        return FactorReading(bounded, label, buy, 100 - buy, weight, detail)
    }
    private fun fmt(value: Double) = "%.3f".format(java.util.Locale.US, value)
}
