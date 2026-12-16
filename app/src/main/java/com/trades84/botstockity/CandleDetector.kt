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
    val openYPrecise: Double = Double.NaN, val closeYPrecise: Double = Double.NaN,
    val bodyMarkerWidthPx: Int = 0
)

data class CandleDetectionResult(
    val candles: List<DetectedCandle>, val medianSpacing: Float,
    val minSpacing: Float, val maxSpacing: Float, val hasOverlap: Boolean,
    val wickCount: Int, val leftClipped: Boolean,
    val greenCount: Int, val redCount: Int, val lastAgeSeconds: Int?,
    val timerReadable: Boolean, val error: String?, val annotated: Bitmap?,
    val chartTop: Int = 0, val chartBottom: Int = 0, val chartBoundsSource: String = "proporsi",
    val originalChartTop: Int = chartTop, val originalChartBottom: Int = chartBottom, val boundsExpanded: Boolean = false,
    val rejectedTimerSummary: String = "ditolak: 0",
    val internalDiagnostics: String = "",
    val rejectedCandidates: List<DetectedCandle> = emptyList()
) {
    fun summary(): String {
        candles.lastOrNull() ?: return error ?: "Data candle kurang"
        val age = if (timerReadable) lastAgeSeconds?.let { "$it dtk" } ?: "umur tidak dihitung" else "timer tidak terbaca"
        val base = "Candle ${candles.size} (H$greenCount M$redCount) • ${"%.1f".format(java.util.Locale.US, medianSpacing)} px • akhir sementara $age"
        return if (internalDiagnostics.isBlank()) "$base • $rejectedTimerSummary" else "$base\n$rejectedTimerSummary\n$internalDiagnostics\nLegenda: X = kandidat ditolak (garis timer)"
    }
    fun validationLog(): String =
        "validasi candle: jumlah=${candles.size}, median=${"%.2f".format(java.util.Locale.US, medianSpacing)} px, " +
        "min=${"%.2f".format(java.util.Locale.US, minSpacing)} px, max=${"%.2f".format(java.util.Locale.US, maxSpacing)} px, " +
        "bertumpuk=$hasOverlap, tepiKiriTerpotong=$leftClipped, wickTerbaca=$wickCount/${candles.size} " +
        "(${if (candles.isEmpty()) "0.0" else "%.1f".format(java.util.Locale.US, wickCount * 100.0 / candles.size)}%)"
}

object CandleDetector {
    fun detect(source: Bitmap, buyTimer: String, chartTopInput: Int? = null, chartBottomInput: Int? = null, boundsSource: String = "proporsi", candlePeriodSeconds: Int = 60, phoneCandleAgeSeconds: Int? = null, internalFiltering: Boolean = false): CandleDetectionResult {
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

        val groups = mutableListOf<IntRange>()
        var cx = 0
        while (cx < roiWidth) {
            if (greenColumns[cx] + redColumns[cx] == 0) { cx++; continue }
            val start = cx
            while (cx + 1 < roiWidth && greenColumns[cx + 1] + redColumns[cx + 1] > 0) cx++
            groups.add(start..cx)
            cx++
        }
        // Node aksesibilitas dan screenshot dapat memakai origin/inset layar berbeda.
        // Jika ROI node menghasilkan kurang dari minimum, ulangi sekali memakai fallback
        // proporsional pada bitmap penuh agar salah skala node tidak mengosongkan deteksi.
        if (groups.size < 25 && boundsSource == "node") {
            android.util.Log.w("CandleDetector",
                "ROI node tidak cukup: groups=${groups.size}, top=${top}, bottom=${bottom}, bitmap=${width}x${height}; retry proporsi")
            return detect(source, buyTimer, null, null, "proporsi", candlePeriodSeconds, phoneCandleAgeSeconds, internalFiltering)
        }
        android.util.Log.i("CandleDetector",
            "ROI source=${boundsSource}, bounds=${left},${top}-${right},${bottom}, bitmap=${width}x${height}, groups=${groups.size}")
        val minimumGroups = if (internalFiltering) 2 else 25
        if (groups.size < minimumGroups) return failure(
            if (internalFiltering) "Candle ${groups.size}/25 (butuh 25), perkecil chart dengan tombol -"
            else "Data candle kurang: terdeteksi ${groups.size}, minimum 25 (ROI ${boundsSource} y=${top}..${bottom})"
        )

        val rejectedTimerXs = mutableListOf<Int>()
        val rejectedTimerGroups = mutableListOf<IntRange>()
        val timerRejectionReasons = mutableListOf<String>()
        val timerCandidateDetails = mutableListOf<String>()
        fun groupRowCounts(group: IntRange): IntArray {
            val rowCounts = IntArray(roiHeight)
            for (column in group) for (row in 0 until roiHeight) rowCounts[row] += greenByColumn[column][row] + redByColumn[column][row]
            return rowCounts
        }
        fun groupBodyShape(group: IntRange): Pair<Int, Int> {
            var bestRun = 0
            var bodyRows = 0
            for (row in 0 until roiHeight) {
                var run = 0
                var rowBest = 0
                for (column in group) {
                    if (greenByColumn[column][row] + redByColumn[column][row] > 0) { run++; rowBest = max(rowBest, run) } else run = 0
                }
                bestRun = max(bestRun, rowBest)
                if (rowBest >= 3) bodyRows++
            }
            return bestRun to bodyRows
        }
        fun groupHorizontalRunAtRow(group: IntRange, absoluteY: Int?): Int {
            if (absoluteY == null || absoluteY !in top..bottom) return 0
            val row = absoluteY - top
            var best = 0; var run = 0
            for (column in group) {
                if (greenByColumn[column][row] + redByColumn[column][row] > 0) { run++; best = max(best, run) } else run = 0
            }
            return best
        }
        val priceLineY = if (internalFiltering) findPriceLineY(pixels, width, right, top, bottom) else null
        val groupTopBottom = groups.map { group ->
            val rows = (0 until roiHeight).filter { row -> group.any { greenByColumn[it][row] + redByColumn[it][row] > 0 } }
            (rows.minOrNull() ?: 0) to (rows.maxOrNull() ?: 0)
        }
        // A confirmed timer stroke must be a narrow, near-full-height vertical line.
        // Short/tall real candles are not timer candidates merely because of their height.
        val timerLineIndex = if (internalFiltering) groups.indices.filter { i ->
            val groupWidth = groups[i].last - groups[i].first + 1
            val groupHeight = groupTopBottom[i].second - groupTopBottom[i].first + 1
            groupWidth in 1..6 && groupHeight.toFloat() / roiHeight.coerceAtLeast(1) >= 0.70f
        }.maxByOrNull { groupTopBottom[it].second - groupTopBottom[it].first } else null
        val timerLineX = timerLineIndex?.let { ((groups[it].first + groups[it].last) / 2f).roundToInt() }
        val timerLineWidth = timerLineIndex?.let { groups[it].last - groups[it].first + 1 } ?: 0
        val timerLikeColumns = groups.indices.filter { i ->
            val groupWidth = groups[i].last - groups[i].first + 1
            val groupHeight = groupTopBottom[i].second - groupTopBottom[i].first + 1
            groupWidth in 1..6 && groupHeight.toFloat() / roiHeight.coerceAtLeast(1) >= 0.35f
        }.map { i -> ((groups[i].first + groups[i].last) / 2f).roundToInt() }
        val circleDetection = if (internalFiltering) findCountdownCircleDetectionNearColumns(pixels, width, height, timerLikeColumns)
            else CountdownCircleDetection(null, null, 0, 0)
        val timerCircleX = circleDetection.centerX
        val bodyShapes = groups.map { groupBodyShape(it) }
        val bodyWidths = bodyShapes.map { it.first }
        val bodyRowCounts = bodyShapes.map { it.second }
        val priceLineBodyWidths = groups.map { groupHorizontalRunAtRow(it, priceLineY) }
        val priceAnchorIndex = if (internalFiltering && priceLineY != null) groups.indices.filter { i ->
            val (t, b) = groupTopBottom[i]
            priceLineY in (top + t)..(top + b) && priceLineBodyWidths[i] >= 4 && (groups[i].last - groups[i].first + 1) >= 4
        }.maxOrNull() else null
        val candidateGroups = if (internalFiltering) groups.filterIndexed { index, group ->
            val center = (group.first + group.last) / 2f
            val widthPx = group.last - group.first + 1
            val (topRow, bottomRow) = groupTopBottom[index]
            val heightPx = bottomRow - topRow + 1
            val inCountdownMask = isInsideCountdownMask(center, top + topRow, top + bottomRow, timerCircleX, circleDetection.centerY, circleDetection.radius, 5)
            // ROI may expand upward to include colored countdown digits. Reject only
            // candidates fully above the original chart boundary, not real candles that
            // merely touch the chart's top edge.
            val aboveChartTop = top + bottomRow < originalTop
            val timerHalfWidth = timerLineWidth / 2f
            val alignedWithTimer = isConfirmedTimerStrokeCandidate(center, widthPx, timerLineX, timerLineWidth)
            val reason = when {
                alignedWithTimer -> "TIMER"
                inCountdownMask || aboveChartTop -> "COUNTDOWN"
                else -> null
            }
            if (inCountdownMask || alignedWithTimer || (widthPx in 1..6 && heightPx.toFloat() / roiHeight.coerceAtLeast(1) >= 0.35f)) {
                timerCandidateDetails.add("x=${center.roundToInt()} h=$heightPx w=$widthPx ${reason ?: "lolos"}")
            }
            if (reason != null) {
                rejectedTimerXs.add(center.roundToInt())
                rejectedTimerGroups.add(group)
                timerRejectionReasons.add(reason)
                false
            } else true
        } else groups
        if (candidateGroups.size < 2) return failure("Candle ${candidateGroups.size}/25 (butuh 25), perkecil chart dengan tombol -")
        val centers = candidateGroups.map { (it.first + it.last) / 2f }
        val spacing = centers.zipWithNext { a, b -> b - a }.sorted()
        val median = spacing[spacing.size / 2]
        val minSpacing = spacing.minOrNull() ?: 0f
        val maxSpacing = spacing.maxOrNull() ?: 0f
        if (median <= 0f) return failure("Validasi jarak candle gagal")
        val deviations = spacing.map { abs(it - median) }.sorted()
        val mad = deviations[deviations.size / 2]
        if (mad / median > 0.45f) return failure("Validasi jarak candle gagal: jarak tidak konsisten")
        var hasOverlap = false
        for (i in 1 until candidateGroups.size) {
            if (centers[i] <= centers[i - 1] || candidateGroups[i].first <= candidateGroups[i - 1].last) {
                hasOverlap = true
                return failure("Validasi urutan/duplikasi candle gagal")
            }
        }

        val periodSeconds = candlePeriodSeconds.coerceAtLeast(1)
        val age = phoneCandleAgeSeconds?.coerceIn(0, periodSeconds - 1)
        val medianCandleRange = candidateGroups.map { group ->
            val originalIndex = groups.indexOf(group)
            groupTopBottom[originalIndex].let { it.second - it.first + 1 }
        }.sorted().let { it[it.size / 2].toFloat() }
        val liveCenterX = (candidateGroups.last().last + candidateGroups.last().first) / 2f
        val timerMaskIndex = rejectedTimerXs.indices.minByOrNull { abs(rejectedTimerXs[it] - liveCenterX) }
        val timerMaskCenterX = timerMaskIndex?.let { rejectedTimerXs[it] }
        val timerMaskHalfWidth = timerMaskIndex?.let { (rejectedTimerGroups[it].last - rejectedTimerGroups[it].first + 1) / 2 } ?: 0
        val candles = candidateGroups.mapIndexed { index, group ->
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
            val bodyMarkerWidthPx = bodyWidths[groups.indexOf(group)]
            val bodyRows = rowCounts.indices.filter { rowCounts[it] >= bodyThreshold }
            val bodyTop = bodyRows.firstOrNull() ?: topRow
            val bodyBottom = bodyRows.lastOrNull() ?: bottomRow
            val maxWickRange = boundedWickRange(roiHeight, medianCandleRange)
            val wickBounds = if (internalFiltering) traceCandleWick(
                pixels, width, height, (group.first + group.last) / 2f, top + bodyTop, top + bodyBottom,
                if (isGreen) "hijau" else "merah", timerMaskCenterX,
                timerMaskHalfWidth,
                maxWickRange,
                circleDetection.centerX, circleDetection.centerY, circleDetection.radius, 5
            ) else WickBounds(top + topRow, top + bottomRow, false, false)
            topRow = (wickBounds.top - top).coerceIn(0, roiHeight - 1)
            bottomRow = (wickBounds.bottom - top).coerceIn(0, roiHeight - 1)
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
                clipped = group.first == left, temporary = index == candidateGroups.lastIndex,
                bodyMarkerWidthPx = bodyMarkerWidthPx,
                // INTERNAL: a candle touching the detector's chart-ROI boundary is not
                // automatically clipped; the wick trace inspects the full bitmap. Only
                // an actual bitmap-edge hit is a clipping condition. Keep default behavior.
                // Wick tracing can follow same-hue pixels beyond this candle and reach
                // the bitmap edge. That is not proof that the candle itself is cropped.
                // For INTERNAL, only the candle BODY touching the physical bitmap edge
                // is grounds for clipping; chart-ROI edges and wick trace flags are not.
                clippedTop = isCandleClipped(top + bodyTop <= 0, topRow == 0, internalFiltering),
                clippedBottom = isCandleClipped(top + bodyBottom >= height - 1, bottomRow == roiHeight - 1, internalFiltering)
            )
        }
        // All non-countdown candidates have already passed the strict timer-line gate above.
        // Do not run the former tall/thin audit again: it discarded legitimate live candles.
        val filterAuditBase = InternalFilterAudit(candles, emptyList(), emptyMap())
        val timerRejected = rejectedTimerGroups.map { group ->
            val index = groups.indexOf(group)
            val (topRow, bottomRow) = groupTopBottom[index]
            val green = group.sumOf { greenColumns[it] }; val red = group.sumOf { redColumns[it] }
            DetectedCandle((group.first + group.last) / 2f, group.first, group.last, if (green >= red) "hijau" else "merah",
                top + topRow, top + bottomRow, top + topRow, top + topRow, top + topRow, top + bottomRow,
                0f, false, false, bodyMarkerWidthPx = bodyWidths[index])
        }
        val timerCount = timerRejectionReasons.count { it == "TIMER" }
        val countdownCount = timerRejectionReasons.count { it == "COUNTDOWN" }
        val filterAudit = if (internalFiltering && timerRejected.isNotEmpty()) InternalFilterAudit(
            filterAuditBase.accepted, filterAuditBase.rejected + timerRejected,
            mapOf("TIMER" to timerCount, "COUNTDOWN" to countdownCount)
        ) else filterAuditBase
        val acceptedCandles = filterAudit.accepted
        val liveCandles = acceptedCandles.mapIndexed { index, candle -> candle.copy(temporary = index == acceptedCandles.lastIndex) }
        val wickCount = liveCandles.count { it.topY < it.bodyTopY || it.bottomY > it.bodyBottomY }
        return CandleDetectionResult(
            candles = liveCandles, medianSpacing = median, minSpacing = minSpacing, maxSpacing = maxSpacing,
            hasOverlap = hasOverlap, wickCount = wickCount, leftClipped = liveCandles.firstOrNull()?.clipped == true,
            greenCount = liveCandles.count { it.direction == "hijau" },
            redCount = liveCandles.count { it.direction == "merah" },
            lastAgeSeconds = age, timerReadable = age != null, error = null,
            annotated = drawEvidence(source, liveCandles, median, if (internalFiltering) filterAudit.rejected else emptyList(), internalFiltering), chartTop = top, chartBottom = bottom, chartBoundsSource = boundsSource, originalChartTop = originalTop, originalChartBottom = originalBottom, boundsExpanded = (top != originalTop || bottom != originalBottom),
            rejectedTimerSummary = if (internalFiltering) "Ditolak: ${filterAudit.rejected.size} (timer ${filterAudit.reasonCounts["TIMER"] ?: 0}, countdown ${filterAudit.reasonCounts["COUNTDOWN"] ?: 0})" else "ditolak: 0",
            internalDiagnostics = if (internalFiltering) buildString {
                val rejectedInfo = timerCandidateDetails.joinToString(";").ifBlank { "tidak terdeteksi" }
                append("Cincin x=${timerCircleX ?: "tidak ditemukan"} y=${circleDetection.centerY ?: "n/a"} r=${circleDetection.radius} skor ${circleDetection.bestScore}/32")
                append(" • Timer $rejectedInfo")
                liveCandles.lastOrNull()?.let { live ->
                    append(" • Live tinggi=${(live.bodyTopY - live.topY).coerceAtLeast(0)}px rendah=${(live.bottomY - live.bodyBottomY).coerceAtLeast(0)}px sumbuPotong=${live.clippedTop || live.clippedBottom}")
                }
            } else "",
            rejectedCandidates = filterAudit.rejected
        )
    }


    internal data class CountdownCircleDetection(val centerX: Int?, val centerY: Int? = null, val radius: Int = 0, val bestScore: Int)

    // Countdown ring finder returns its measured score so a miss is diagnosable.
    internal fun findCountdownCircleDetection(pixels: IntArray, width: Int, height: Int, maxX: Int): CountdownCircleDetection {
        if (width < 100 || height < 100 || pixels.size < width * height) return CountdownCircleDetection(null, null, 0, 0)
        val scale = 4
        val sw = width / scale; val sh = height / scale
        if (sw < 25 || sh < 25) return CountdownCircleDetection(null, null, 0, 0)
        val small = IntArray(sw * sh)
        for (y in 0 until sh) { val srcRow = (y * scale) * width; val dstRow = y * sw; for (x in 0 until sw) small[dstRow + x] = pixels[srcRow + x * scale] }
        fun neutralBright(x: Int, y: Int): Boolean {
            if (x !in 0 until sw || y !in 0 until sh) return false
            val color = small[y * sw + x]
            val high = maxOf(Color.red(color), Color.green(color), Color.blue(color))
            val low = minOf(Color.red(color), Color.green(color), Color.blue(color))
            return high >= 90 && high - low <= 95
        }
        var bestX = -1; var bestY = -1; var bestRadius = 0; var bestScore = 0
        val xStart = (width * 0.04f / scale).toInt()
        val xEnd = (maxX.coerceAtMost(width - 1) / scale).coerceAtMost(sw - 1)
        val yStart = (height * 0.02f / scale).toInt()
        val yEnd = (height * 0.40f / scale).toInt().coerceAtMost(sh - 1)
        val angles = DoubleArray(24) { it * Math.PI / 12.0 }
        for (radius in 3..14) for (cy in (yStart + radius)..(yEnd - radius) step 1) for (cx in (xStart + radius)..(xEnd - radius) step 1) {
            var score = 0
            for (angle in angles) {
                val px = cx + (radius * kotlin.math.cos(angle)).roundToInt()
                val py = cy + (radius * kotlin.math.sin(angle)).roundToInt()
                if (neutralBright(px, py)) score++
            }
            if (score > bestScore) { bestScore = score; bestX = cx; bestY = cy; bestRadius = radius }
        }
        return CountdownCircleDetection(if (bestScore >= 9) bestX * scale else null, if (bestScore >= 9) bestY * scale else null, bestRadius * scale, bestScore)
    }

    internal fun findCountdownCircleDetectionNearColumns(pixels: IntArray, width: Int, height: Int, candidateXs: List<Int>): CountdownCircleDetection {
        if (width < 100 || height < 100 || pixels.size < width * height || candidateXs.isEmpty()) return CountdownCircleDetection(null, null, 0, 0)
        val angles = DoubleArray(32) { it * Math.PI / 16.0 }
        val minRadius = max(10, (width * 0.025f).roundToInt())
        val maxRadius = max(minRadius + 2, (width * 0.050f).roundToInt())
        val minY = (height * 0.10f).roundToInt()
        val maxY = (height * 0.30f).roundToInt().coerceAtMost(height - maxRadius - 1)
        var bestX: Int? = null; var bestY: Int? = null; var bestRadius = 0; var bestScore = 0
        for (candidateX in candidateXs.distinct()) {
            for (centerY in (minY + maxRadius)..maxY step 2) for (radius in minRadius..maxRadius step 2) {
                var score = 0
                for (angle in angles) {
                    val x = candidateX + (radius * kotlin.math.cos(angle)).roundToInt()
                    val y = centerY + (radius * kotlin.math.sin(angle)).roundToInt()
                    if (x !in 0 until width || y !in 0 until height) continue
                    val color = pixels[y * width + x]
                    val high = maxOf(Color.red(color), Color.green(color), Color.blue(color))
                    val low = minOf(Color.red(color), Color.green(color), Color.blue(color))
                    if (high in 45..200 && high - low <= 45) score++
                }
                if (score > bestScore) { bestScore = score; bestX = candidateX; bestY = centerY; bestRadius = radius }
            }
        }
        return CountdownCircleDetection(if (bestScore >= 12) bestX else null, if (bestScore >= 12) bestY else null, bestRadius, bestScore)
    }
    internal fun findCountdownCircleCenterX(pixels: IntArray, width: Int, height: Int, maxX: Int): Int? =
        findCountdownCircleDetection(pixels, width, height, maxX).centerX
    internal fun isInsideCountdownMask(candidateCenterX: Float, candidateTopY: Int, candidateBottomY: Int,
        circleCenterX: Int?, circleCenterY: Int?, circleRadius: Int, margin: Int): Boolean {
        if (circleCenterX == null || circleCenterY == null || circleRadius <= 0) return false
        val radius = circleRadius + margin
        val dx = candidateCenterX - circleCenterX
        val top = min(candidateTopY, candidateBottomY)
        val bottom = max(candidateTopY, candidateBottomY)
        // Reject only a compact candidate fully contained by the countdown ring.
        // A real candle may touch/overlap the ring edge while its body and wick extend
        // down into the chart; intersection alone must never discard that candle.
        val farthestY = max(abs(top - circleCenterY), abs(bottom - circleCenterY))
        return dx * dx + farthestY * farthestY <= radius * radius
    }

    internal data class WickBounds(val top: Int, val bottom: Int, val clippedTop: Boolean, val clippedBottom: Boolean)

    // Trace only the candle's own x column (±1 px), preserving its hue family and allowing gaps up to 3 px.
    internal fun traceCandleWick(
        pixels: IntArray, width: Int, height: Int, centerX: Float, bodyTop: Int, bodyBottom: Int,
        direction: String, timerCenterX: Int?, timerHalfWidth: Int, maxRange: Int,
        countdownCenterX: Int? = null, countdownCenterY: Int? = null,
        countdownRadius: Int = 0, countdownMargin: Int = 5
    ): WickBounds {
        if (width <= 0 || height <= 0 || pixels.size < width * height) return WickBounds(bodyTop, bodyBottom, false, false)
        val cx = centerX.roundToInt()
        fun candleColor(x: Int, y: Int): Boolean {
            if (x !in 0 until width || y !in 0 until height) return false
            if (timerCenterX != null && abs(x - timerCenterX) <= timerHalfWidth + 2) return false
            // Mask only pixels inside the measured countdown ring, not the whole
            // candle column; this prevents a live wick from visually entering the timer.
            if (countdownCenterX != null && countdownCenterY != null && countdownRadius > 0) {
                val radius = countdownRadius + countdownMargin
                val dx = x - countdownCenterX
                val dy = y - countdownCenterY
                if (dx * dx + dy * dy <= radius * radius) return false
            }
            val color = pixels[y * width + x]
            val red = (color ushr 16) and 0xff
            val green = (color ushr 8) and 0xff
            val blue = color and 0xff
            val high = max(red, max(green, blue))
            val low = min(red, min(green, blue))
            if (high < 40 || high == 0 || (high - low).toFloat() / high < 0.12f) return false
            val greenWick = direction == "hijau" && green > red * 1.12f && green > blue * 1.05f
            val redWick = direction != "hijau" && red > green * 1.12f && red > blue * 1.05f
            // Some live Stockity candles render their wick in yellow/gold while the body
            // remains green/red. Accept that hue only in the candle's own x-column band;
            // countdown-ring detection remains neutral/low-saturation and cannot use it.
            val yellowWick = red >= green * 0.88f && green > blue * 1.18f &&
                red - blue >= 35 && green - blue >= 35
            return greenWick || redWick || yellowWick
        }
        fun trace(startY: Int, step: Int): Pair<Int, Boolean> {
            var y = startY; var lastHit = startY - step; var gap = 0; var distance = 0; var found = false
            while (y in 0 until height && distance < maxRange) {
                var hit = false
                for (x in (cx - 1)..(cx + 1)) if (candleColor(x, y)) { hit = true; break }
                if (hit) { lastHit = y; gap = 0; found = true } else {
                    gap++
                    // Allow a two-pixel antialias gap from the body, but do not bridge
                    // a separate three-pixel gap into an unrelated timer stroke.
                    if (gap > 2) return (if (found) lastHit else startY - step) to found
                }
                y += step; distance++
            }
            // Hitting the configured wick-search cap is not chart clipping.
            // Mark clipped only when the trace actually runs into the bitmap edge.
            return (if (found) lastHit else startY - step) to (found && y !in 0 until height)
        }
        val upper = trace(bodyTop - 1, -1)
        val lower = trace(bodyBottom + 1, 1)
        return WickBounds(upper.first, lower.first, upper.second, lower.second)
    }

    internal fun isCandleClipped(bitmapEdgeHit: Boolean, chartRoiEdgeHit: Boolean, internalFiltering: Boolean): Boolean =
        bitmapEdgeHit || (!internalFiltering && chartRoiEdgeHit)

    internal fun boundedWickRange(maxSideRange: Int, medianRange: Float): Int =
        min(maxSideRange.coerceAtLeast(0), max(1, (medianRange * 1.5f).roundToInt()))
    // Row counts are measured across the candle body, not vertically along the wick.
    internal fun hasHorizontalBodyMarker(rowWidths: IntArray): Boolean = rowWidths.any { it >= 3 }

    internal fun isConfirmedTimerStrokeCandidate(candidateCenterX: Float, candidateWidthPx: Int, timerCenterX: Int?, timerWidthPx: Int): Boolean {
        if (timerCenterX == null || timerWidthPx <= 0 || candidateWidthPx <= 0) return false
        return abs(candidateCenterX - timerCenterX) <= timerWidthPx / 2f + 2f &&
            candidateWidthPx <= timerWidthPx + 2
    }

    internal fun isHorizontalBodyShape(maxRun: Int, rowsWithBody: Int, chartHeight: Int): Boolean =
        maxRun >= 3 && rowsWithBody in 1..max(3, (chartHeight * 0.30f).roundToInt())

    // Detect the white current-price label band at the right edge of the chart pane.
    internal fun findPriceLineY(pixels: IntArray, width: Int, maxX: Int, top: Int, bottom: Int): Int? {
        if (width <= 0 || pixels.size < width * (bottom + 1) || maxX < 20 || bottom <= top) return null
        val scanStartX = (maxX * 0.65f).roundToInt().coerceIn(0, maxX - 1)
        val scanEndX = (maxX - 1).coerceAtLeast(scanStartX + 1)
        var bestY = -1; var bestCount = 0
        for (y in top..bottom) {
            var count = 0
            for (x in scanStartX..scanEndX) {
                val color = pixels[y * width + x]
                val red = (color ushr 16) and 0xff; val green = (color ushr 8) and 0xff; val blue = color and 0xff
                val high = maxOf(red, green, blue); val low = minOf(red, green, blue)
                if (high >= 180 && high - low <= 45) count++
            }
            if (count > bestCount) { bestCount = count; bestY = y }
        }
        return if (bestCount >= max(5, (scanEndX - scanStartX) / 5)) bestY else null
    }

    internal data class InternalFilterAudit(
        val accepted: List<DetectedCandle>,
        val rejected: List<DetectedCandle>,
        val reasonCounts: Map<String, Int>
    )

    // Secondary INTERNAL audit: use the vertical extent of the actual horizontal body marker,
    // not candle body height relative to a median. Doji bodies remain valid.
    internal fun auditInternalCandidates(candidates: List<DetectedCandle>, chartHeight: Int, countdownCenterX: Int? = null): InternalFilterAudit {
        if (candidates.isEmpty() || chartHeight <= 0) return InternalFilterAudit(emptyList(), emptyList(), emptyMap())
        val accepted = mutableListOf<DetectedCandle>()
        val rejected = mutableListOf<DetectedCandle>()
        val reasons = linkedMapOf<String, Int>()
        candidates.forEach { candle ->
            val rangeHeight = (candle.bottomY - candle.topY + 1).coerceAtLeast(1)
            val bodyHeight = (abs(candle.bodyBottomY - candle.bodyTopY) + 1).coerceAtLeast(1)
            val width = (candle.rightX - candle.leftX + 1).coerceAtLeast(1)
            // Candidate-level timer rejection is performed against a measured full-height
            // timer stroke before candle construction. Never reject a candle by height alone here.
            accepted.add(candle)
        }
        return InternalFilterAudit(accepted.mapIndexed { index, candle -> candle.copy(temporary = index == accepted.lastIndex) }, rejected, reasons)
    }
    internal fun filterInternalCandidates(candidates: List<DetectedCandle>, chartHeight: Int, countdownCenterX: Int? = null): List<DetectedCandle> =
        auditInternalCandidates(candidates, chartHeight, countdownCenterX).accepted

    // Periodicity of the raw colored-column signal, independent of detected candle centers.
    internal fun estimateColumnPeriod(green: IntArray, red: IntArray): Float {
        if (green.isEmpty() || green.size != red.size) return 0f
        val active = BooleanArray(green.size) { green[it] + red[it] > 0 }
        var bestLag = 0
        var bestScore = 0f
        val minLag = 4
        val maxLag = min(80, active.size / 3)
        for (lag in minLag..maxLag) {
            var same = 0
            var compared = 0
            for (i in 0 until active.size - lag) {
                if (active[i] || active[i + lag]) {
                    compared++
                    if (active[i] && active[i + lag]) same++
                }
            }
            val score = if (compared == 0) 0f else same.toFloat() / compared
            if (score > bestScore) { bestScore = score; bestLag = lag }
        }
        return if (bestScore >= 0.18f) bestLag.toFloat() else 0f
    }

    private fun drawEvidence(source: Bitmap, candles: List<DetectedCandle>, medianSpacing: Float, rejected: List<DetectedCandle> = emptyList(), numberAllCandles: Boolean = false): Bitmap {
        val output = source.copy(Bitmap.Config.ARGB_8888, true)
        val canvas = Canvas(output)
        val wickOutline = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 4f; color = Color.BLACK }
        val wick = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 2.5f; color = Color.rgb(255, 245, 80) }
        val box = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 1.8f }
        val outline = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 1f; color = Color.WHITE }
        val label = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 10f; color = Color.WHITE; setShadowLayer(2f, 0f, 0f, Color.BLACK) }
        val rejectedBox = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 2.2f; color = Color.MAGENTA }
        val rejectedLabel = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 9f; color = Color.MAGENTA; setShadowLayer(2f, 0f, 0f, Color.BLACK) }
        rejected.forEachIndexed { index, candle ->
            canvas.drawRect((candle.leftX - 3).coerceAtLeast(0).toFloat(), (candle.topY - 2).coerceAtLeast(0).toFloat(), (candle.rightX + 3).coerceAtMost(source.width - 1).toFloat(), (candle.bottomY + 2).coerceAtMost(source.height - 1).toFloat(), rejectedBox)
            canvas.drawText("X${index + 1}", candle.centerX + 3f, (candle.topY - 3).coerceAtLeast(9).toFloat(), rejectedLabel)
        }
        var previousLabelY = -100f
        val sparse = medianSpacing < 10f
        candles.forEachIndexed { index, candle ->
            val showNumber = numberAllCandles || !sparse || (index + 1) % 5 == 0 || candle.temporary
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
