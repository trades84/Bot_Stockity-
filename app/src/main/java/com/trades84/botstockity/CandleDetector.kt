package com.trades84.botstockity

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

data class DetectedCandle(
    val centerX: Float, val direction: String,
    val topY: Int, val bottomY: Int,
    val bodyTopY: Int, val bodyBottomY: Int,
    val openY: Int, val closeY: Int,
    val confidence: Float, val clipped: Boolean, val temporary: Boolean
)

data class CandleDetectionResult(
    val candles: List<DetectedCandle>, val medianSpacing: Float,
    val greenCount: Int, val redCount: Int, val lastAgeSeconds: Int?,
    val error: String?, val annotated: Bitmap?
) {
    fun summary(): String {
        val last = candles.lastOrNull() ?: return error ?: "Data candle kurang"
        val age = lastAgeSeconds?.let { "$it dtk" } ?: "umur tidak terbaca"
        return "Candle: ${candles.size} (hijau $greenCount, merah $redCount) • jarak ${"%.1f".format(java.util.Locale.US, medianSpacing)} px • terakhir x=${last.centerX.roundToInt()} sementara $age"
    }
}

object CandleDetector {
    fun detect(source: Bitmap, buyTimer: String): CandleDetectionResult {
        val width = source.width
        val height = source.height
        if (width < 200 || height < 300) return failure("Data candle kurang: gambar terlalu kecil")

        // Batas chart dinormalisasi ke dimensi gambar, bukan koordinat piksel tetap.
        // Landmarks layout Stockity: timer di atas chart, skala harga di kanan,
        // label waktu di bawah chart, dan tombol transaksi di bawahnya.
        val left = 0
        val right = (width * 0.77f).roundToInt().coerceIn(1, width)
        val top = (height * 0.19f).roundToInt().coerceIn(0, height - 1)
        val bottom = (height * 0.64f).roundToInt().coerceIn(top + 1, height)
        val roiWidth = right - left
        val roiHeight = bottom - top
        val pixels = IntArray(width * height)
        source.getPixels(pixels, 0, width, 0, 0, width, height)
        val greenByColumn = Array(roiWidth) { IntArray(roiHeight) }
        val redByColumn = Array(roiWidth) { IntArray(roiHeight) }
        val greenColumns = IntArray(roiWidth)
        val redColumns = IntArray(roiWidth)
        val hsv = FloatArray(3)

        for (cx in 0 until roiWidth) for (row in 0 until roiHeight) {
            Color.colorToHSV(pixels[(top + row) * width + cx], hsv)
            if (hsv[1] < 0.25f || hsv[2] < 0.25f) continue
            val hue = hsv[0]
            // Hijau bullish: rentang hue hijau HSV dengan toleransi saturasi/kecerahan.
            if (hue in 75f..165f) {
                greenByColumn[cx][row] = 1
                greenColumns[cx]++
            // Merah bearish: merah berada di sekitar 0°/360° pada roda hue HSV.
            } else if (hue <= 22f || hue >= 338f) {
                redByColumn[cx][row] = 1
                redColumns[cx]++
            }
            // Grid putus-putus dan garis putih/crosshair ber-saturasi rendah terabaikan.
            // Label harga di kanan dan tombol trade di bawah berada di luar area chart.
        }

        val groups = mutableListOf<IntRange>()
        var cx = 0
        while (cx < roiWidth) {
            if (greenColumns[cx] + redColumns[cx] == 0) { cx++; continue }
            val start = cx
            while (cx + 1 < roiWidth && greenColumns[cx + 1] + redColumns[cx + 1] > 0) cx++
            groups.add(start..cx)
            cx++
        }
        if (groups.size < 25) return failure("Data candle kurang: terdeteksi ${groups.size}, minimum 25")

        val centers = groups.map { (it.first + it.last) / 2f }
        val spacing = centers.zipWithNext { a, b -> b - a }.sorted()
        val median = spacing[spacing.size / 2]
        if (median <= 0f) return failure("Validasi jarak candle gagal")
        val deviations = spacing.map { abs(it - median) }.sorted()
        val mad = deviations[deviations.size / 2]
        if (mad / median > 0.45f) return failure("Validasi jarak candle gagal: jarak tidak konsisten")
        for (i in 1 until groups.size) {
            if (centers[i] <= centers[i - 1] || groups[i].first <= groups[i - 1].last) {
                return failure("Validasi urutan/duplikasi candle gagal")
            }
        }

        val age = parseSeconds(buyTimer)?.let { Math.floorMod(30 - it, 60) }
        val candles = groups.mapIndexed { index, group ->
            var green = 0
            var red = 0
            var topRow = roiHeight
            var bottomRow = -1
            val rowCounts = IntArray(roiHeight)
            for (column in group) {
                green += greenColumns[column]
                red += redColumns[column]
                for (row in 0 until roiHeight) {
                    val count = greenByColumn[column][row] + redByColumn[column][row]
                    rowCounts[row] += count
                    if (count > 0) {
                        topRow = min(topRow, row)
                        bottomRow = max(bottomRow, row)
                    }
                }
            }
            val isGreen = green >= red
            val groupWidth = group.last - group.first + 1
            val bodyThreshold = max(2, ceil(groupWidth * 0.35).toInt())
            val bodyRows = rowCounts.indices.filter { rowCounts[it] >= bodyThreshold }
            val bodyTop = bodyRows.firstOrNull() ?: topRow
            val bodyBottom = bodyRows.lastOrNull() ?: bottomRow
            // Sumbu Y terbalik: Y lebih kecil berarti harga lebih tinggi.
            // Hijau: close di atas open, jadi closeY lebih kecil dari openY.
            // Merah: close di bawah open, jadi closeY lebih besar dari openY.
            val openY = if (isGreen) bodyBottom else bodyTop
            val closeY = if (isGreen) bodyTop else bodyBottom
            val purity = max(green, red).toFloat() / max(1, green + red)
            val widthScore = if (groupWidth in 3..9) 1f else 0.65f
            DetectedCandle(
                centerX = (group.first + group.last) / 2f,
                direction = if (isGreen) "hijau" else "merah",
                topY = top + topRow, bottomY = top + bottomRow,
                bodyTopY = top + bodyTop, bodyBottomY = top + bodyBottom,
                openY = top + openY, closeY = top + closeY,
                confidence = (0.55f * purity + 0.45f * widthScore).coerceIn(0f, 1f),
                clipped = group.first == left, temporary = index == groups.lastIndex
            )
        }
        return CandleDetectionResult(
            candles, median, candles.count { it.direction == "hijau" },
            candles.count { it.direction == "merah" }, age, null, drawEvidence(source, candles)
        )
    }

    private fun drawEvidence(source: Bitmap, candles: List<DetectedCandle>): Bitmap {
        val output = source.copy(Bitmap.Config.ARGB_8888, true)
        val canvas = Canvas(output)
        val wick = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 1f }
        val box = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 1.5f }
        val label = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 10f; color = Color.WHITE }
        candles.forEachIndexed { index, candle ->
            val color = if (candle.temporary) Color.YELLOW else if (candle.direction == "hijau") Color.rgb(30, 235, 90) else Color.rgb(255, 65, 65)
            wick.color = color
            box.color = color
            canvas.drawLine(candle.centerX, candle.topY.toFloat(), candle.centerX, candle.bottomY.toFloat(), wick)
            val bodyTop = min(candle.bodyTopY, candle.bodyBottomY).toFloat()
            val bodyBottom = max(candle.bodyTopY, candle.bodyBottomY).toFloat()
            canvas.drawRect(candle.centerX - 4f, bodyTop, candle.centerX + 4f, max(bodyTop + 1f, bodyBottom), box)
            canvas.drawText((index + 1).toString(), candle.centerX - 3f, max(10f, candle.topY - 3f), label)
            if (candle.clipped) {
                label.color = Color.YELLOW
                canvas.drawText("C", candle.centerX + 3f, max(10f, candle.bottomY - 2f), label)
                label.color = Color.WHITE
            }
        }
        return output
    }

    private fun parseSeconds(timer: String): Int? {
        val parts = timer.split(":")
        if (parts.size != 2) return null
        val minutes = parts[0].toIntOrNull() ?: return null
        val seconds = parts[1].toIntOrNull() ?: return null
        if (minutes !in 0..99 || seconds !in 0..59) return null
        return minutes * 60 + seconds
    }

    private fun failure(message: String) = CandleDetectionResult(emptyList(), 0f, 0, 0, null, message, null)
}
