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
    val centerX: Float, val leftX: Int, val rightX: Int, val direction: String,
    val topY: Int, val bottomY: Int,
    val bodyTopY: Int, val bodyBottomY: Int,
    val openY: Int, val closeY: Int,
    val confidence: Float, val clipped: Boolean, val temporary: Boolean,
    val clippedTop: Boolean = false, val clippedBottom: Boolean = false,
    val topYPrecise: Double = Double.NaN, val bottomYPrecise: Double = Double.NaN,
    val bodyTopYPrecise: Double = Double.NaN, val bodyBottomYPrecise: Double = Double.NaN,
    val openYPrecise: Double = Double.NaN, val closeYPrecise: Double = Double.NaN
)

data class CandleDetectionResult(
    val candles: List<DetectedCandle>, val medianSpacing: Float,
    val minSpacing: Float, val maxSpacing: Float, val hasOverlap: Boolean,
    val wickCount: Int, val leftClipped: Boolean,
    val greenCount: Int, val redCount: Int, val lastAgeSeconds: Int?,
    val timerReadable: Boolean, val error: String?, val annotated: Bitmap?,
    val chartTop: Int = 0, val chartBottom: Int = 0, val chartBoundsSource: String = "proporsi",
    val originalChartTop: Int = chartTop, val originalChartBottom: Int = chartBottom, val boundsExpanded: Boolean = false
) {
    fun summary(): String {
        candles.lastOrNull() ?: return error ?: "Data candle kurang"
        val age = if (timerReadable) lastAgeSeconds?.let { "$it dtk" } ?: "umur tidak dihitung" else "timer tidak terbaca"
        return "Candle ${candles.size} (H$greenCount M$redCount) • ${"%.1f".format(java.util.Locale.US, medianSpacing)} px • akhir sementara $age"
    }
    fun validationLog(): String =
        "validasi candle: jumlah=${candles.size}, median=${"%.2f".format(java.util.Locale.US, medianSpacing)} px, " +
        "min=${"%.2f".format(java.util.Locale.US, minSpacing)} px, max=${"%.2f".format(java.util.Locale.US, maxSpacing)} px, " +
        "bertumpuk=$hasOverlap, tepiKiriTerpotong=$leftClipped, wickTerbaca=$wickCount/${candles.size} " +
        "(${if (candles.isEmpty()) "0.0" else "%.1f".format(java.util.Locale.US, wickCount * 100.0 / candles.size)}%)"
}

/**
 * Geometric guard against non-candle chart overlays (notably Stockity's vertical timer).
 * Kept pure so the rejection rules can be unit-tested without image fixtures.
 */
internal fun isValidCandleCandidateGeometry(
    groupWidth: Int,
    verticalSpan: Int,
    roiHeight: Int,
    bodyRows: Int
): Boolean {
    if (groupWidth < 3 || verticalSpan <= 0 || roiHeight <= 0 || bodyRows < 2) return false
    val tallThinLine = groupWidth <= 6 && verticalSpan >= (roiHeight * 0.55f).roundToInt()
    return !tallThinLine
}

object CandleDetector {
    fun detect(source: Bitmap, buyTimer: String, chartTopInput: Int? = null, chartBottomInput: Int? = null, boundsSource: String = "proporsi", candlePeriodSeconds: Int = 60, phoneCandleAgeSeconds: Int? = null): CandleDetectionResult {
        val width = source.width
        val height = source.height
        if (width < 200 || height < 300) return failure("Data candle kurang: gambar terlalu kecil")

        // Batas chart dinormalisasi ke dimensi gambar, bukan koordinat piksel tetap.
        // Landmarks layout Stockity: timer di atas chart, skala harga di kanan,
        // label waktu di bawah chart, dan tombol transaksi di bawahnya.
        val left = 0
        val right = (width * 0.77f).roundToInt().coerceIn(1, width)
        // Fallback mengikuti pane chart, bukan ROI lama 19%-64% yang memotong candle.
        // Nilai node (jika tersedia) sudah harus dalam koordinat bitmap.
        val originalTop = (chartTopInput ?: (height * 0.18f).roundToInt()).coerceIn(0, height - 2)
        val originalBottom = (chartBottomInput ?: (height * 0.72f).roundToInt()).coerceIn(originalTop + 1, height - 1)
        val pixels = IntArray(width * height)
        source.getPixels(pixels, 0, width, 0, 0, width, height)
        val rowHasColor = BooleanArray(height)
        val probeHsv = FloatArray(3)
        for (y in 0 until height) {
            for (x in 0 until right) {
                Color.colorToHSV(pixels[y * width + x], probeHsv)
                if (probeHsv[1] >= 0.12f && probeHsv[2] >= 0.16f &&
                    (probeHsv[0] in 75f..165f || probeHsv[0] <= 22f || probeHsv[0] >= 338f)) {
                    rowHasColor[y] = true
                    break
                }
            }
        }
        var top = originalTop
        var bottom = originalBottom
        var expanded = true
        while (expanded) {
            expanded = false
            val topHit = if (top > 0) ((top - 30).coerceAtLeast(0) until top).filter { rowHasColor[it] }.minOrNull() else null
            if (topHit != null && topHit < top) { top = topHit; expanded = true }
            val bottomHit = if (bottom < height - 1) ((bottom + 1)..(bottom + 30).coerceAtMost(height - 1)).filter { rowHasColor[it] }.maxOrNull() else null
            if (bottomHit != null && bottomHit > bottom) { bottom = bottomHit; expanded = true }
        }
        android.util.Log.i("CandleDetector", "BOUNDARY_CHECK | original=" + originalTop + ".." + originalBottom +
            " | expanded=" + top + ".." + bottom + " | boundsExpanded=" + (top != originalTop || bottom != originalBottom))
        val roiWidth = right - left
        val roiHeight = bottom - top
        val greenByColumn = Array(roiWidth) { IntArray(roiHeight) }
        val redByColumn = Array(roiWidth) { IntArray(roiHeight) }
        val greenColumns = IntArray(roiWidth)
        val redColumns = IntArray(roiWidth)
        val hsv = FloatArray(3)

        for (cx in 0 until roiWidth) for (row in 0 until roiHeight) {
            Color.colorToHSV(pixels[(top + row) * width + cx], hsv)
            // Wick Stockity sering hanya 1–2 px dan lebih pucat daripada body.
            if (hsv[1] < 0.12f || hsv[2] < 0.16f) continue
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

        val rawGroups = mutableListOf<IntRange>()
        var cx = 0
        while (cx < roiWidth) {
            if (greenColumns[cx] + redColumns[cx] == 0) { cx++; continue }
            val start = cx
            while (cx + 1 < roiWidth && greenColumns[cx + 1] + redColumns[cx + 1] > 0) cx++
            rawGroups.add(start..cx)
            cx++
        }

        // Timer Stockity dapat berupa garis vertikal merah/hijau yang ikut lolos
        // klasifikasi warna. Candle asli harus memiliki body dengan dukungan
        // beberapa kolom; garis timer yang tipis dan memanjang bukan candle.
        val groups = rawGroups.filter { group ->
            val groupWidth = group.last - group.first + 1
            if (groupWidth < 3) return@filter false

            val rowCounts = IntArray(roiHeight)
            for (column in group) {
                for (row in 0 until roiHeight) {
                    rowCounts[row] += greenByColumn[column][row] + redByColumn[column][row]
                }
            }
            val topRow = rowCounts.indexOfFirst { it > 0 }
            val bottomRow = rowCounts.indexOfLast { it > 0 }
            if (topRow < 0 || bottomRow < topRow) return@filter false

            val bodyThreshold = max(2, ceil(groupWidth * 0.50).toInt())
            val bodyRows = rowCounts.count { it >= bodyThreshold }
            val verticalSpan = bottomRow - topRow + 1
            val tallThinLine = groupWidth <= 6 &&
                verticalSpan >= (roiHeight * 0.55f).roundToInt()

            isValidCandleCandidateGeometry(groupWidth, verticalSpan, roiHeight, bodyRows) &&
                !tallThinLine
        }
        val rejectedGroups = rawGroups.size - groups.size
        android.util.Log.i("CandleDetector",
            "CANDIDATE_FILTER | raw=${rawGroups.size}, valid=${groups.size}, rejected=$rejectedGroups (thin/timer/no-body)")
        // Node aksesibilitas dan screenshot dapat memakai origin/inset layar berbeda.
        // Jika ROI node menghasilkan kurang dari minimum, ulangi sekali memakai fallback
        // proporsional pada bitmap penuh agar salah skala node tidak mengosongkan deteksi.
        if (groups.size < 25 && boundsSource == "node") {
            android.util.Log.w("CandleDetector",
                "ROI node tidak cukup: groups=${groups.size}, top=${top}, bottom=${bottom}, bitmap=${width}x${height}; retry proporsi")
            return detect(source, buyTimer, null, null, "proporsi", candlePeriodSeconds, phoneCandleAgeSeconds)
        }
        android.util.Log.i("CandleDetector",
            "ROI source=${boundsSource}, bounds=${left},${top}-${right},${bottom}, bitmap=${width}x${height}, groups=${groups.size}")
        if (groups.size < 25) return failure("Data candle kurang: terdeteksi ${groups.size}, minimum 25 (ROI ${boundsSource} y=${top}..${bottom})")

        val centers = groups.map { (it.first + it.last) / 2f }
        val spacing = centers.zipWithNext { a, b -> b - a }.sorted()
        val median = spacing[spacing.size / 2]
        val minSpacing = spacing.minOrNull() ?: 0f
        val maxSpacing = spacing.maxOrNull() ?: 0f
        if (median <= 0f) return failure("Validasi jarak candle gagal")
        val deviations = spacing.map { abs(it - median) }.sorted()
        val mad = deviations[deviations.size / 2]
        if (mad / median > 0.45f) return failure("Validasi jarak candle gagal: jarak tidak konsisten")
        var hasOverlap = false
        for (i in 1 until groups.size) {
            if (centers[i] <= centers[i - 1] || groups[i].first <= groups[i - 1].last) {
                hasOverlap = true
                return failure("Validasi urutan/duplikasi candle gagal")
            }
        }

        val periodSeconds = candlePeriodSeconds.coerceAtLeast(1)
        val age = phoneCandleAgeSeconds?.coerceIn(0, periodSeconds - 1)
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
            // Wick 1–2 kolom tidak boleh ikut dianggap body; body perlu dukungan lintas kolom.
            val bodyThreshold = max(2, ceil(groupWidth * 0.50).toInt())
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
                leftX = group.first, rightX = group.last,
                direction = if (isGreen) "hijau" else "merah",
                topY = top + topRow, bottomY = top + bottomRow,
                bodyTopY = top + bodyTop, bodyBottomY = top + bodyBottom,
                openY = top + openY, closeY = top + closeY,
                // Gunakan batas setengah-piksel, bukan pembulatan titik tengah piksel.
                topYPrecise = top + topRow - 0.5, bottomYPrecise = top + bottomRow + 0.5,
                bodyTopYPrecise = top + bodyTop - 0.5, bodyBottomYPrecise = top + bodyBottom + 0.5,
                openYPrecise = if (isGreen) top + bodyBottom + 0.5 else top + bodyTop - 0.5,
                closeYPrecise = if (isGreen) top + bodyTop - 0.5 else top + bodyBottom + 0.5,
                confidence = (0.55f * purity + 0.45f * widthScore).coerceIn(0f, 1f),
                clipped = group.first == left, temporary = index == groups.lastIndex,
                clippedTop = topRow == 0, clippedBottom = bottomRow == roiHeight - 1
            )
        }
        val wickCount = candles.count { it.topY < it.bodyTopY || it.bottomY > it.bodyBottomY }
        return CandleDetectionResult(
            candles = candles, medianSpacing = median, minSpacing = minSpacing, maxSpacing = maxSpacing,
            hasOverlap = hasOverlap, wickCount = wickCount, leftClipped = candles.firstOrNull()?.clipped == true,
            greenCount = candles.count { it.direction == "hijau" },
            redCount = candles.count { it.direction == "merah" },
            lastAgeSeconds = age, timerReadable = age != null, error = null,
            annotated = drawEvidence(source, candles, median), chartTop = top, chartBottom = bottom, chartBoundsSource = boundsSource, originalChartTop = originalTop, originalChartBottom = originalBottom, boundsExpanded = (top != originalTop || bottom != originalBottom)
        )
    }

    private fun drawEvidence(source: Bitmap, candles: List<DetectedCandle>, medianSpacing: Float): Bitmap {
        val output = source.copy(Bitmap.Config.ARGB_8888, true)
        val canvas = Canvas(output)
        val wickOutline = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 4f; color = Color.BLACK }
        val wick = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 2.5f; color = Color.rgb(255, 245, 80) }
        val box = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 1.8f }
        val outline = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 1f; color = Color.WHITE }
        val label = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 10f; color = Color.WHITE; setShadowLayer(2f, 0f, 0f, Color.BLACK) }
        var previousLabelY = -100f
        val sparse = medianSpacing < 10f
        candles.forEachIndexed { index, candle ->
            val showNumber = !sparse || (index + 1) % 5 == 0 || candle.temporary
            val color = if (candle.temporary) Color.YELLOW else if (candle.direction == "hijau") Color.rgb(30, 235, 90) else Color.rgb(255, 65, 65)
            val x1 = (candle.leftX - 2).coerceAtLeast(0).toFloat()
            val x2 = (candle.rightX + 2).coerceAtMost(source.width - 1).toFloat()
            val bodyTop = min(candle.bodyTopY, candle.bodyBottomY).toFloat()
            val bodyBottom = max(candle.bodyTopY, candle.bodyBottomY).toFloat()
            // Y lebih kecil adalah harga lebih tinggi: wick atas berada di antara topY dan bodyTopY.
            if (candle.topY < bodyTop.toInt()) {
                canvas.drawLine(candle.centerX, candle.topY.toFloat(), candle.centerX, bodyTop, wickOutline)
                canvas.drawLine(candle.centerX, candle.topY.toFloat(), candle.centerX, bodyTop, wick)
            }
            // Y lebih besar adalah harga lebih rendah: wick bawah berada di antara bodyBottomY dan bottomY.
            if (candle.bottomY > bodyBottom.toInt()) {
                canvas.drawLine(candle.centerX, bodyBottom, candle.centerX, candle.bottomY.toFloat(), wickOutline)
                canvas.drawLine(candle.centerX, bodyBottom, candle.centerX, candle.bottomY.toFloat(), wick)
            }
            val rectTop = max(0f, bodyTop - 2f)
            val rectBottom = min((source.height - 1).toFloat(), max(bodyTop + 1f, bodyBottom + 2f))
            box.color = color
            canvas.drawRect(max(0f, x1 - 1f), max(0f, rectTop - 1f), min((source.width - 1).toFloat(), x2 + 1f), min((source.height - 1).toFloat(), rectBottom + 1f), box)
            // Outline pucat di bagian dalam menjaga kontras tanpa menutupi warna arah candle.
            canvas.drawRect(x1, rectTop, x2, rectBottom, outline)
            if (showNumber) {
                var labelY = (candle.topY - 4).coerceAtLeast(10).toFloat()
                if (abs(labelY - previousLabelY) < 11f) labelY = previousLabelY - 11f
                if (labelY < 10f) labelY = (candle.bottomY + 12).toFloat().coerceAtMost((source.height - 2).toFloat())
                label.color = if (candle.temporary) Color.YELLOW else Color.WHITE
                canvas.drawText((index + 1).toString(), candle.centerX - 3f, labelY, label)
                previousLabelY = labelY
            }
            if (candle.clipped) {
                label.color = Color.YELLOW
                canvas.drawText("C", candle.centerX + 3f, (candle.bottomY - 2).coerceAtLeast(10).toFloat(), label)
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

    private fun failure(message: String) = CandleDetectionResult(
        candles = emptyList(), medianSpacing = 0f, minSpacing = 0f, maxSpacing = 0f,
        hasOverlap = false, wickCount = 0, leftClipped = false, greenCount = 0, redCount = 0,
        lastAgeSeconds = null, timerReadable = false, error = message, annotated = null
    )
}
