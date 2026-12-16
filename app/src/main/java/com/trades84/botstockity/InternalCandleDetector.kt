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

internal fun isValidCandleCandidateGeometry(
    groupWidth: Int,
    verticalSpan: Int,
    roiHeight: Int,
    bodyRows: Int,
    minimumWidth: Int = 3
): Boolean {
    if (groupWidth < minimumWidth || verticalSpan <= 0 || roiHeight <= 0 || bodyRows < 2) return false
    return verticalSpan <= (roiHeight * 0.60f).roundToInt()
}

internal fun isTimerLineCandidate(groupWidth: Int, verticalSpan: Int, roiHeight: Int): Boolean =
    groupWidth in 1..3 && roiHeight > 0 && verticalSpan > (roiHeight * 0.70f).roundToInt()

internal fun isCandleRangeReasonable(verticalSpan: Int, roiHeight: Int, medianRange: Int): Boolean =
    verticalSpan > 0 && roiHeight > 0 && medianRange > 0 &&
        verticalSpan <= (roiHeight * 0.60f).roundToInt() &&
        verticalSpan <= medianRange * 4

object InternalCandleDetector {
    @Volatile private var lastCandidateDiagnostics =
        "Kandidat ditolak: tanpa badan 0 • terlalu tinggi 0 • garis timer 0"

    fun diagnosticsSummary(): String = lastCandidateDiagnostics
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

        // Deteksi garis timer berbasis kolom piksel, bukan warna tertentu.
        // Kolom tipis yang berbeda nyata dari tetangga dan memanjang >70% ROI
        // ditandai sebagai timer; area teks vertikal/lingkaran di sekitarnya
        // ikut dikeluarkan dari pemindaian candle.
        val timerMask = BooleanArray(roiWidth)
        val timerCenters = mutableListOf<Int>()
        for (x in 0 until roiWidth) {
            var linePixels = 0
            for (row in 0 until roiHeight) {
                val y = top + row
                val pixel = pixels[y * width + x]
                val leftPixel = pixels[y * width + (x - 1).coerceAtLeast(0)]
                val rightPixel = pixels[y * width + (x + 1).coerceAtMost(width - 1)]
                val r = Color.red(pixel); val g = Color.green(pixel); val b = Color.blue(pixel)
                val nr = (Color.red(leftPixel) + Color.red(rightPixel)) / 2
                val ng = (Color.green(leftPixel) + Color.green(rightPixel)) / 2
                val nb = (Color.blue(leftPixel) + Color.blue(rightPixel)) / 2
                val localContrast = max(abs(r - nr), max(abs(g - ng), abs(b - nb)))
                Color.colorToHSV(pixel, hsv)
                val visibleLinePixel = (hsv[1] >= 0.12f && hsv[2] >= 0.14f) || localContrast >= 38
                if (visibleLinePixel) linePixels++
            }
            if (linePixels > roiHeight * 0.70f) timerCenters.add(x)
        }
        // Gabungkan kolom timer yang berdekatan, lalu abaikan beberapa piksel
        // di kedua sisi. Area countdown dan teks vertikal berada di sekitar
        // garis yang sama sehingga tidak dapat menjadi kandidat candle.
        timerCenters.forEach { center ->
            // Garis timer dan teks vertikal di sisinya dikeluarkan sepanjang chart.
            for (x in (center - 8).coerceAtLeast(0)..(center + 8).coerceAtMost(roiWidth - 1)) {
                timerMask[x] = true
            }
            // Lingkaran countdown berada di atas garis: hapus hanya area atas
            // di sekitar garis, bukan candle yang berada di bawahnya.
            val overlayRows = (roiHeight * 0.18f).roundToInt().coerceAtMost(roiHeight)
            for (x in (center - 28).coerceAtLeast(0)..(center + 28).coerceAtMost(roiWidth - 1)) {
                for (row in 0 until overlayRows) {
                    greenByColumn[x][row] = 0
                    redByColumn[x][row] = 0
                }
            }
        }
        // Hitung ulang jumlah warna per kolom setelah area countdown dibuang.
        for (x in 0 until roiWidth) {
            greenColumns[x] = 0
            redColumns[x] = 0
            for (row in 0 until roiHeight) {
                greenColumns[x] += greenByColumn[x][row]
                redColumns[x] += redByColumn[x][row]
            }
        }

        data class CandidateGeometry(
            val group: IntRange,
            val width: Int,
            val span: Int,
            val bodyRows: Int,
            val hasBody: Boolean,
            val timerLine: Boolean
        )
        val preliminary = rawGroups.map { group ->
            val groupWidth = group.last - group.first + 1
            val rowCounts = IntArray(roiHeight)
            for (column in group) {
                for (row in 0 until roiHeight) {
                    rowCounts[row] += greenByColumn[column][row] + redByColumn[column][row]
                }
            }
            val topRow = rowCounts.indexOfFirst { it > 0 }
            val bottomRow = rowCounts.indexOfLast { it > 0 }
            val span = if (topRow >= 0 && bottomRow >= topRow) bottomRow - topRow + 1 else 0
            val bodyThreshold = max(2, ceil(groupWidth * 0.55).toInt())
            val bodyRows = rowCounts.count { it >= bodyThreshold }
            val maxBodySupport = rowCounts.maxOrNull() ?: 0
            val hasBody = groupWidth >= 3 && bodyRows >= 2 &&
                maxBodySupport >= bodyThreshold
            val intersectsTimer = group.any { timerMask[it] }
            CandidateGeometry(group, groupWidth, span, bodyRows, hasBody,
                intersectsTimer || isTimerLineCandidate(groupWidth, span, roiHeight))
        }
        val widthSamples = preliminary.filter { it.hasBody && !it.timerLine }.map { it.width }.sorted()
        val medianBodyWidth = widthSamples.getOrNull(widthSamples.size / 2) ?: 3
        val minimumBodyWidth = max(3, ceil(medianBodyWidth * 0.55).toInt())
        val rangeSamples = preliminary.filter {
            it.hasBody && !it.timerLine && it.width >= minimumBodyWidth &&
                it.span <= (roiHeight * 0.60f).roundToInt()
        }.map { it.span }.sorted()
        val medianRange = rangeSamples.getOrNull(rangeSamples.size / 2) ?: 1

        var rejectedNoBody = 0
        var rejectedTooTall = 0
        var rejectedTimer = 0
        val groups = preliminary.filter { candidate ->
            val accepted = when {
                candidate.timerLine -> { rejectedTimer++; false }
                !candidate.hasBody || candidate.width < minimumBodyWidth -> { rejectedNoBody++; false }
                !isCandleRangeReasonable(candidate.span, roiHeight, medianRange) -> { rejectedTooTall++; false }
                else -> true
            }
            accepted
        }.map { it.group }
        lastCandidateDiagnostics =
            "Kandidat ditolak: tanpa badan $rejectedNoBody • terlalu tinggi $rejectedTooTall • garis timer $rejectedTimer"
        android.util.Log.i("CandleDetector",
            "CANDIDATE_FILTER | raw=${rawGroups.size}, valid=${groups.size}, " +
                "noBody=$rejectedNoBody, tooTall=$rejectedTooTall, timerLine=$rejectedTimer, " +
                "medianWidth=$medianBodyWidth, medianRange=$medianRange, timerColumns=${timerCenters.size}")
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
