package com.trades84.botstockity

import android.app.Activity
import android.content.ContentValues
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.app.AlertDialog
import android.widget.TextView
import android.widget.TableLayout
import android.widget.TableRow
import android.widget.TableLayout
import android.widget.TableRow
import android.widget.Toast
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private data class PerformanceSignal(
    val scanId: String,
    var time: String = "",
    var market: String = "",
    var apkVersion: String = "",
    var payout: Double? = null,
    var signal: String = "",
    var score: Double? = null,
    var outcome: String = "",
    var outcomeMode: String = "",
    val factors: MutableMap<String, Double> = mutableMapOf()
)

class PerformanceAnalysisActivity : Activity() {
    private val backgroundColor = Color.rgb(10, 17, 29)
    private val cardColor = Color.rgb(22, 34, 52)
    private val accentColor = Color.rgb(35, 205, 220)
    private val mutedColor = Color.rgb(155, 170, 190)
    private lateinit var content: LinearLayout
    private val testPrefs by lazy { getSharedPreferences("performance_test_session", MODE_PRIVATE) }
    private val factorColumns = linkedMapOf(
        "Trend" to "trend",
        "Price Action" to "priceAction",
        "Support / Resistance" to "supportResistance",
        "Momentum" to "momentum",
        "Candlestick" to "candlestick",
        "Bollinger + EMA" to "bollingerEma"
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(16), dp(16), dp(24))
            setBackgroundColor(backgroundColor)
        }
        body.addView(text("ANALISIS PERFORMA", 23, accentColor, true))
        body.addView(text(
            "Laporan read-only dari stockity_signal_log.csv. Tidak mengubah SCAN, faktor, bobot, atau keputusan sinyal.",
            12, mutedColor
        ))
        val actions = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        actions.addView(actionButton("MUAT ULANG") { render() }, LinearLayout.LayoutParams(0, dp(48), 1f))
        actions.addView(actionButton("EKSPOR LAPORAN") { exportReport() }, LinearLayout.LayoutParams(0, dp(48), 1f).apply {
            marginStart = dp(8)
        })
        body.addView(actions)
        body.addView(actionButton("MULAI UJI 100 SINYAL") { confirmNewTestSession() })
        content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        body.addView(content)
        val scroll = ScrollView(this).apply {
            isFillViewport = true
            setBackgroundColor(backgroundColor)
            addView(body)
        }
        setContentView(scroll)
        render()
    }

    override fun onResume() {
        super.onResume()
        if (::content.isInitialized) render()
    }

    private fun readSignals(): List<PerformanceSignal> {
        val file = File(filesDir, "stockity_signal_log.csv")
        if (!file.exists() || file.length() == 0L) return emptyList()
        val rows = parseCsv(file.readText(Charsets.UTF_8))
        if (rows.size < 2) return emptyList()
        val header = rows.first().mapIndexed { index, name -> name.trim() to index }.toMap()
        fun value(row: List<String>, key: String): String =
            header[key]?.let { row.getOrNull(it).orEmpty().trim() }.orEmpty()
        val byId = linkedMapOf<String, PerformanceSignal>()
        rows.drop(1).forEach { row ->
            if (row.isEmpty()) return@forEach
            val event = value(row, "eventType").uppercase(Locale.US)
            val id = value(row, "scanId")
            if (id.isBlank()) return@forEach
            when (event) {
                "SCAN" -> {
                    val signal = PerformanceSignal(
                        scanId = id,
                        time = value(row, "time"),
                        market = value(row, "market"),
                        apkVersion = value(row, "apkVersion"),
                        payout = value(row, "payout").replace("%", "").toDoubleOrNull()?.let { if (it > 1.0) it / 100.0 else it },
                        signal = value(row, "signal").uppercase(Locale.US),
                        score = value(row, "score").toDoubleOrNull()
                    )
                    factorColumns.forEach { (name, column) ->
                        value(row, column).toDoubleOrNull()?.let { signal.factors[name] = it }
                    }
                    val previous = byId[id]
                    if (previous != null && previous.outcome.isNotBlank()) {
                        signal.outcome = previous.outcome
                        signal.outcomeMode = previous.outcomeMode
                    }
                    byId[id] = signal
                }
                "OUTCOME" -> {
                    val signal = byId.getOrPut(id) {
                        PerformanceSignal(
                            scanId = id,
                            time = value(row, "time"),
                            market = value(row, "market"),
                            signal = value(row, "signal").uppercase(Locale.US)
                        )
                    }
                    // CSV lama: OUTCOME pernah ditulis satu kolom lebih awal.
                    val knownOutcomes = setOf("MENANG", "KALAH", "BATAL")
                    val outcome = value(row, "outcome").uppercase(Locale.US).takeIf { it in knownOutcomes }
                        ?: row.firstOrNull { it.trim().uppercase(Locale.US) in knownOutcomes }
                            ?.trim()?.uppercase(Locale.US).orEmpty()
                    if (outcome.isNotBlank()) {
                        signal.outcome = outcome
                        val outcomeIndex = row.indexOfFirst { it.trim().uppercase(Locale.US) == outcome }
                        signal.outcomeMode = value(row, "outcomeMode").ifBlank {
                            row.getOrNull(outcomeIndex + 1).orEmpty().trim()
                        }
                    }
                }
            }
        }
        return byId.values.sortedBy { it.time }
    }

    private fun parseCsv(source: String): List<List<String>> {
        val records = mutableListOf<List<String>>()
        val row = mutableListOf<String>()
        val field = StringBuilder()
        var quoted = false
        var index = 0
        while (index < source.length) {
            val char = source[index]
            when {
                char == '"' && quoted && index + 1 < source.length && source[index + 1] == '"' -> {
                    field.append('"'); index++
                }
                char == '"' -> quoted = !quoted
                char == ',' && !quoted -> {
                    row.add(field.toString()); field.setLength(0)
                }
                (char == '\n' || char == '\r') && !quoted -> {
                    if (char == '\r' && index + 1 < source.length && source[index + 1] == '\n') index++
                    row.add(field.toString()); field.setLength(0)
                    if (row.any { it.isNotEmpty() }) records.add(row.toList())
                    row.clear()
                }
                else -> field.append(char)
            }
            index++
        }
        if (field.isNotEmpty() || row.isNotEmpty()) {
            row.add(field.toString())
            if (row.any { it.isNotEmpty() }) records.add(row.toList())
        }
        return records
    }

    private fun render() {
        if (!::content.isInitialized) return
        content.removeAllViews()
        val allSignals = readSignals()
        val sessionStart = testPrefs.getLong("session_start_ms", 0L)
        val signals = allSignals
        val sessionSignals = if (sessionStart > 0L) allSignals.filter { parseTimeMillis(it.time) >= sessionStart } else emptyList()
        if (signals.isEmpty()) {
            addSection("BELUM ADA DATA", listOf(
                "Belum ditemukan stockity_signal_log.csv atau file belum berisi catatan SCAN.",
                "Buka panel Bot Stockity dan lakukan SCAN untuk mulai mengumpulkan data."
            ))
            return
        }
        val buySell = signals.filter { it.signal == "BUY" || it.signal == "SELL" }
        val sessionBuySell = sessionSignals.filter { it.signal == "BUY" || it.signal == "SELL" }
        val sessionCount = sessionBuySell.size
        val sessionCompleted = sessionBuySell.count { it.outcome == "MENANG" || it.outcome == "KALAH" || it.outcome == "BATAL" }
        val sessionPending = sessionCount - sessionCompleted
        val wins = buySell.count { it.outcome == "MENANG" }
        val losses = buySell.count { it.outcome == "KALAH" }
        val cancelled = buySell.count { it.outcome == "BATAL" }
        val completed = wins + losses
        val pending = buySell.size - completed - cancelled
        val winRate = if (completed > 0) wins * 100.0 / completed else null
        addTableSection("UJI 100 SINYAL", listOf("Keterangan", "Hasil"), listOf(
            listOf("Sesi dimulai", if (sessionStart > 0L) SimpleDateFormat("dd-MM-yyyy HH:mm:ss", Locale.US).format(Date(sessionStart)) else "Belum ada sesi aktif"),
            listOf("Progres", "${sessionCount.coerceAtMost(100)}/100 sinyal BUY/SELL"),
            listOf("Selesai", sessionCompleted.toString()),
            listOf("Menunggu", sessionPending.coerceAtLeast(0).toString()),
            listOf("Status", if (sessionCount >= 100 && sessionPending == 0) "100 sinyal selesai; siap dievaluasi" else "Pengujian berjalan"),
            listOf("Aturan", "WAIT tidak dihitung. BATAL selesai, bernilai 0, dan tidak masuk win rate.")
        ))
        addTableSection("RINGKASAN", listOf("Metrik", "Nilai"), listOf(
            listOf("Total SCAN", signals.size.toString()),
            listOf("BUY", signals.count { it.signal == "BUY" }.toString()),
            listOf("SELL", signals.count { it.signal == "SELL" }.toString()),
            listOf("WAIT", signals.count { it.signal == "WAIT" }.toString()),
            listOf("MENANG", wins.toString()),
            listOf("KALAH", losses.toString()),
            listOf("BATAL", cancelled.toString()),
            listOf("Belum ada hasil", pending.coerceAtLeast(0).toString()),
            listOf("Win rate", winRate?.let { "%.2f%%".format(Locale.US, it) } ?: "belum tersedia"),
            listOf("Sampel hasil selesai", completed.toString())
        ))
        addTableSection("HASIL PER VERSI APK (SELURUH RIWAYAT)",
            listOf("Versi APK", "Status", "Net", "WIN", "LOSS", "BATAL", "Pending"),
            versionPerformanceRows(allSignals.filter { it.signal == "BUY" || it.signal == "SELL" }))
        addTableSection("BUY VS SELL", listOf("Sinyal", "WIN", "LOSS", "Win rate", "Sampel"), listOf(
            outcomeTableRow("BUY", buySell.filter { it.signal == "BUY" }),
            outcomeTableRow("SELL", buySell.filter { it.signal == "SELL" })
        ))
        val completedSignals = buySell.filter { it.outcome == "MENANG" || it.outcome == "KALAH" }
        val scoreRanges = listOf(
            "0,15–0,20" to { v: Double -> v >= 0.15 && v < 0.20 },
            "0,20–0,30" to { v: Double -> v >= 0.20 && v < 0.30 },
            "0,30–0,40" to { v: Double -> v >= 0.30 && v < 0.40 },
            "≥ 0,40" to { v: Double -> v >= 0.40 }
        )
        val scoreLines = scoreRanges.map { (label, test) ->
            val group = completedSignals.filter { it.score != null && test(kotlin.math.abs(it.score!!)) }
            val w = group.count { it.outcome == "MENANG" }
            val l = group.count { it.outcome == "KALAH" }
            val rate = if (w + l > 0) "%.1f%%".format(Locale.US, w * 100.0 / (w + l)) else "—"
            "$label: WIN $w • LOSS $l • win rate $rate • n=${group.size}"
        } + listOf("Pengelompokan memakai nilai absolut SCORE dan hanya hasil MENANG/KALAH.")
        addTableSection("SCORE VS OUTCOME", listOf("Rentang SCORE", "WIN", "LOSS", "Win rate", "Sampel"),
            scoreRanges.map { (label, test) ->
                val group = completedSignals.filter { it.score != null && test(kotlin.math.abs(it.score!!)) }
                val w = group.count { it.outcome == "MENANG" }
                val l = group.count { it.outcome == "KALAH" }
                listOf(label, w.toString(), l.toString(),
                    if (w + l > 0) "%.1f%%".format(Locale.US, w * 100.0 / (w + l)) else "—", group.size.toString())
            })
        val factorLines = factorColumns.keys.map { name ->
            val w = completedSignals.filter { it.outcome == "MENANG" && isAligned(it, name) }
            val l = completedSignals.filter { it.outcome == "KALAH" && isAligned(it, name) }
            val winTotal = completedSignals.count { it.outcome == "MENANG" }
            val lossTotal = completedSignals.count { it.outcome == "KALAH" }
            val wp = if (winTotal > 0) "%.1f%%".format(Locale.US, w.size * 100.0 / winTotal) else "—"
            val lp = if (lossTotal > 0) "%.1f%%".format(Locale.US, l.size * 100.0 / lossTotal) else "—"
            "$name: searah pada WIN $wp • searah pada LOSS $lp"
        } + listOf("Persentase menunjukkan frekuensi faktor searah sinyal pada kelompok hasil, bukan kontribusi kausal.")
        addTableSection("ENAM FAKTOR VS HASIL", listOf("Faktor", "Searah pada WIN", "Searah pada LOSS"),
            factorColumns.keys.map { name ->
                val w = completedSignals.count { it.outcome == "MENANG" && isAligned(it, name) }
                val l = completedSignals.count { it.outcome == "KALAH" && isAligned(it, name) }
                val winTotal = completedSignals.count { it.outcome == "MENANG" }
                val lossTotal = completedSignals.count { it.outcome == "KALAH" }
                listOf(name,
                    if (winTotal > 0) "%.1f%%".format(Locale.US, w * 100.0 / winTotal) else "—",
                    if (lossTotal > 0) "%.1f%%".format(Locale.US, l * 100.0 / lossTotal) else "—")
            } + listOf(listOf("Catatan", "Frekuensi faktor searah sinyal", "Bukan kontribusi kausal")))
        val history = signals.asReversed().take(30).map { item ->
            val score = item.score?.let { "%+.4f".format(Locale.US, it) } ?: "—"
            val result = item.outcome.ifBlank { if (item.signal == "WAIT") "WAIT" else "MENUNGGU" }
            "${item.time}  •  ${item.signal}  •  SCORE $score  •  $result  •  ${item.market}"
        }
        addTableSection("RIWAYAT TERBARU (MAKS. 30)",
            listOf("Waktu", "Sinyal", "SCORE", "Hasil", "Market"),
            signals.asReversed().take(30).map { item ->
                listOf(item.time, item.signal,
                    item.score?.let { "%+.4f".format(Locale.US, it) } ?: "—",
                    item.outcome.ifBlank { if (item.signal == "WAIT") "WAIT" else "MENUNGGU" },
                    item.market)
            }.ifEmpty { listOf(listOf("—", "—", "—", "Belum ada riwayat", "—")) })
        addSection("CATATAN DATA", listOf(
            "Data dibaca dari file lokal aplikasi dan tidak dikirim ke Stockity.",
            "SCAN dan OUTCOME dipasangkan menggunakan scanId. Baris lama dengan jumlah kolom berbeda dibaca berdasarkan nama kolom header.",
            "Hasil otomatis tetap merupakan klasifikasi berdasarkan harga yang tercatat; bukan konfirmasi order sungguhan.",
            "Net adalah estimasi unit taruhan: WIN = payout per sinyal, LOSS = -1, BATAL = 0; bukan saldo akun aktual.",
            "Memulai sesi baru tidak menghapus riwayat CSV lama.",
            "Analisis ini tidak mengubah formula faktor, bobot, ambang, keputusan BUY/SELL/WAIT, atau proses SCAN."
        ))
    }

    private fun confirmNewTestSession() {
        AlertDialog.Builder(this).setTitle("Mulai sesi uji 100 sinyal?")
            .setMessage("Sesi dimulai sekarang. CSV lama tidak dihapus; hanya sinyal BUY/SELL setelah waktu mulai dihitung.")
            .setNegativeButton("BATAL", null)
            .setPositiveButton("MULAI") { _, _ ->
                testPrefs.edit().putLong("session_start_ms", System.currentTimeMillis()).apply()
                render()
                Toast.makeText(this, "Sesi uji dimulai.", Toast.LENGTH_SHORT).show()
            }.show()
    }

    private fun parseTimeMillis(value: String): Long {
        if (value.isBlank()) return 0L
        try { return java.time.OffsetDateTime.parse(value).toInstant().toEpochMilli() } catch (_: Exception) {}
        try { return SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).parse(value)?.time ?: 0L } catch (_: Exception) {}
        return 0L
    }

    private fun addTableSection(title: String, headers: List<String>, rows: List<List<String>>) {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(10), dp(12), dp(12))
            background = GradientDrawable().apply {
                setColor(cardColor)
                cornerRadius = dp(13).toFloat()
            }
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) }
        }
        card.addView(text(title, 13, accentColor, true))
        val table = TableLayout(this).apply {
            isStretchAllColumns = true
            setPadding(0, dp(6), 0, 0)
        }
        fun addRow(values: List<String>, header: Boolean) {
            val row = TableRow(this)
            values.forEach { value ->
                val cell = TextView(this).apply {
                    text = value
                    textSize = if (header) 10f else 11f
                    setTextColor(if (header) accentColor else Color.WHITE)
                    if (header) setTypeface(typeface, android.graphics.Typeface.BOLD)
                    setPadding(dp(6), dp(8), dp(6), dp(8))
                    gravity = Gravity.START or Gravity.CENTER_VERTICAL
                    minWidth = dp(52)
                }
                row.addView(cell, TableRow.LayoutParams(0, -2, 1f))
            }
            table.addView(row, TableLayout.LayoutParams(-1, -2))
            val divider = android.view.View(this).apply { setBackgroundColor(Color.rgb(48, 64, 84)) }
            table.addView(divider, TableLayout.LayoutParams(-1, dp(1)))
        }
        addRow(headers, true)
        rows.forEach { values -> addRow(headers.indices.map { values.getOrNull(it).orEmpty() }, false) }
        val horizontal = android.widget.HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = true
            addView(table)
        }
        card.addView(horizontal)
        content.addView(card)
    }

    private fun outcomeTableRow(label: String, rows: List<PerformanceSignal>): List<String> {
        val w = rows.count { it.outcome == "MENANG" }
        val l = rows.count { it.outcome == "KALAH" }
        val n = w + l
        val rate = if (n > 0) "%.1f%%".format(Locale.US, w * 100.0 / n) else "—"
        return listOf(label, w.toString(), l.toString(), rate, n.toString())
    }

    private fun versionPerformanceRows(rows: List<PerformanceSignal>): List<List<String>> {
        if (rows.isEmpty()) return listOf(listOf("—", "Belum ada data", "—", "0", "0", "0", "0"))
        return rows.groupBy { it.apkVersion.ifBlank { "Versi tidak tercatat" } }.toSortedMap().map { (version, group) ->
            val wins = group.filter { it.outcome == "MENANG" }
            val losses = group.count { it.outcome == "KALAH" }
            val cancels = group.count { it.outcome == "BATAL" }
            val pending = group.count { it.outcome.isBlank() }
            val missingPayout = wins.count { it.payout == null }
            val net = wins.mapNotNull { it.payout }.sum() - losses
            val completed = wins.size + losses + cancels
            val verdict = if (completed < 100 || pending > 0 || missingPayout > 0) "BELUM CUKUP DATA" else if (net > 0.0) "POSITIF" else if (net < 0.0) "NEGATIF" else "IMPAS"
            val netLabel = if (missingPayout == 0) String.format(Locale.US, "%+.2f unit", net) else "payout WIN tidak lengkap"
            listOf(version, verdict, netLabel, wins.size.toString(), losses.toString(), cancels.toString(), pending.toString())
        }
    }

    private fun versionPerformanceLines(rows: List<PerformanceSignal>): List<String> {
        if (rows.isEmpty()) return listOf("Belum ada sinyal BUY/SELL.")
        return rows.groupBy { it.apkVersion.ifBlank { "Versi tidak tercatat" } }.toSortedMap().map { (version, group) ->
            val wins = group.filter { it.outcome == "MENANG" }
            val losses = group.count { it.outcome == "KALAH" }
            val cancels = group.count { it.outcome == "BATAL" }
            val pending = group.count { it.outcome.isBlank() }
            val missingPayout = wins.count { it.payout == null }
            val net = wins.mapNotNull { it.payout }.sum() - losses
            val completed = wins.size + losses + cancels
            val verdict = if (completed < 100 || pending > 0 || missingPayout > 0) "BELUM CUKUP DATA" else if (net > 0.0) "POSITIF" else if (net < 0.0) "NEGATIF" else "IMPAS"
            val netLabel = if (missingPayout == 0) String.format(Locale.US, "%+.2f unit", net) else "payout WIN tidak lengkap"
            version + ": " + verdict + " • net " + netLabel + " • WIN " + wins.size + " • LOSS " + losses + " • BATAL " + cancels + " • pending " + pending
        }
    }
    private fun outcomeLine(label: String, rows: List<PerformanceSignal>): String {
        val w = rows.count { it.outcome == "MENANG" }
        val l = rows.count { it.outcome == "KALAH" }
        val n = w + l
        val rate = if (n > 0) "%.1f%%".format(Locale.US, w * 100.0 / n) else "—"
        return "$label: WIN $w • LOSS $l • win rate $rate • sampel $n"
    }

    private fun isAligned(signal: PerformanceSignal, factor: String): Boolean {
        val value = signal.factors[factor] ?: return false
        return if (signal.signal == "BUY") value > 0.0 else if (signal.signal == "SELL") value < 0.0 else false
    }

    private fun addSection(title: String, lines: List<String>) {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(12), dp(14), dp(14))
            background = GradientDrawable().apply {
                setColor(cardColor)
                cornerRadius = dp(13).toFloat()
            }
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) }
        }
        card.addView(text(title, 13, accentColor, true))
        lines.forEach { card.addView(text(it, 12, Color.WHITE)) }
        content.addView(card)
    }

    private fun exportReport() {
        val signals = readSignals()
        if (signals.isEmpty()) {
            Toast.makeText(this, "Belum ada data untuk diekspor.", Toast.LENGTH_SHORT).show()
            return
        }
        val rows = mutableListOf(
            Stage6Engine.csvRow(listOf("scanId", "time", "market", "apkVersion", "payout", "signal", "score", "outcome", "outcomeMode") + factorColumns.keys)
        )
        signals.forEach { item ->
            rows.add(Stage6Engine.csvRow(listOf(
                item.scanId, item.time, item.market, item.apkVersion, item.payout?.toString().orEmpty(), item.signal,
                item.score?.toString().orEmpty(), item.outcome, item.outcomeMode
            ) + factorColumns.keys.map { item.factors[it]?.toString().orEmpty() }))
        }
        val filename = "botstockity_performance_" + SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date()) + ".csv"
        try {
            if (Build.VERSION.SDK_INT >= 29) {
                val values = ContentValues().apply {
                    put(MediaStore.MediaColumns.DISPLAY_NAME, filename)
                    put(MediaStore.MediaColumns.MIME_TYPE, "text/csv")
                    put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/BotStockity")
                    put(MediaStore.MediaColumns.IS_PENDING, 1)
                }
                val uri = contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                    ?: throw IllegalStateException("Tidak dapat membuat file di Download.")
                contentResolver.openOutputStream(uri)?.bufferedWriter(Charsets.UTF_8)?.use { it.write(rows.joinToString("\n")) }
                    ?: throw IllegalStateException("Tidak dapat menulis file.")
                contentResolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
            } else {
                val directory = getExternalFilesDir(Environment.DIRECTORY_DOCUMENTS) ?: filesDir
                File(directory, filename).writeText(rows.joinToString("\n"), Charsets.UTF_8)
            }
            Toast.makeText(this, "Laporan tersimpan: Download/BotStockity/$filename", Toast.LENGTH_LONG).show()
        } catch (error: Exception) {
            Toast.makeText(this, "Ekspor gagal: ${error.message ?: "kesalahan tidak diketahui"}", Toast.LENGTH_LONG).show()
        }
    }

    private fun actionButton(title: String, action: () -> Unit) = Button(this).apply {
        text = title
        textSize = 11f
        isAllCaps = false
        setTextColor(Color.WHITE)
        background = GradientDrawable().apply {
            setColor(Color.rgb(0, 115, 145))
            cornerRadius = dp(10).toFloat()
        }
        setOnClickListener { action() }
        layoutParams = LinearLayout.LayoutParams(-1, dp(48))
    }

    private fun text(value: String, size: Int, color: Int, bold: Boolean = false) = TextView(this).apply {
        text = value
        textSize = size.toFloat()
        setTextColor(color)
        if (bold) setTypeface(typeface, android.graphics.Typeface.BOLD)
        gravity = Gravity.START
        setPadding(dp(2), dp(5), dp(2), dp(5))
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density + 0.5f).toInt()
}
