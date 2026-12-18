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
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.HorizontalScrollView
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Spinner
import android.widget.ArrayAdapter
import android.widget.Toast
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private data class PerformanceSignal(
    val scanId: String,
    var time: String = "",
    var market: String = "",
    var signal: String = "",
    var score: Double? = null,
    var outcome: String = "",
    var outcomeMode: String = "",
    var activeFactors: Set<String>? = null,
    val factors: MutableMap<String, Double> = mutableMapOf()
)

class PerformanceAnalysisActivity : Activity() {
    private val backgroundColor = Color.rgb(10, 17, 29)
    private val cardColor = Color.rgb(22, 34, 52)
    private val accentColor = Color.rgb(35, 205, 220)
    private val mutedColor = Color.rgb(155, 170, 190)
    private val greenColor = Color.rgb(48, 211, 151)
    private val redColor = Color.rgb(255, 101, 117)
    private val surfaceColor = Color.rgb(29, 45, 67)
    private lateinit var content: LinearLayout
    private lateinit var sourceSpinner: Spinner
    private val sourcePrefs by lazy { getSharedPreferences("performance_analysis_settings", MODE_PRIVATE) }
    private var selectedSourceMode: String = "EKSTERNAL"
    // EKSTERNAL menampilkan seluruh 10 faktor strategi. activeFactors menentukan
    // faktor mana yang benar-benar dipakai pada masing-masing SCAN.
    private val externalFactorColumns = linkedMapOf(
        "Trend" to "trend", "Price Action" to "priceAction",
        "Support / Resistance" to "supportResistance", "Momentum" to "momentum",
        "Candlestick" to "candlestick", "Bollinger + EMA" to "bollingerEma",
        "RSI (14)" to "rsi14", "MACD (12,26,9)" to "macd12269",
        "Stochastic (14,3,3)" to "stochastic1433", "ADX (14)" to "adx14"
    )
    private val internalFactorColumns = linkedMapOf(
        "Trend" to "trend", "Price Action" to "priceAction",
        "Support / Resistance" to "supportResistance", "Momentum" to "momentum",
        "Candlestick" to "candlestick", "Bollinger + EMA" to "bollingerEma",
        "RSI (14)" to "rsi14", "MACD (12,26,9)" to "macd12269",
        "Stochastic (14,3,3)" to "stochastic1433", "ADX (14)" to "adx14"
    )
    private val factorColumns: Map<String, String>
        get() = if (selectedSourceMode == "INTERNAL") internalFactorColumns else externalFactorColumns

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(18), dp(18), dp(28))
            setBackgroundColor(backgroundColor)
        }
        body.addView(text("ANALISIS PERFORMA", 25, accentColor, true).apply {
            letterSpacing = 0.015f
            setPadding(dp(2), dp(4), dp(2), dp(2))
        })
        body.addView(text(
            "Dashboard evaluasi hasil SCAN  •  READ ONLY\nLaporan lokal sesuai sumber mode yang dipilih. Tidak mengubah SCAN, faktor, bobot, atau keputusan sinyal.",
            12, mutedColor
        ).apply { setPadding(dp(2), dp(4), dp(2), dp(5)) })
        body.addView(text("SUMBER DATA", 10, mutedColor, true))
        sourceSpinner = Spinner(this).apply {
            adapter = ArrayAdapter(this@PerformanceAnalysisActivity, android.R.layout.simple_spinner_dropdown_item,
                listOf("EKSTERNAL", "INTERNAL"))
            selectedSourceMode = sourcePrefs.getString("source_mode", "EKSTERNAL") ?: "EKSTERNAL"
            setSelection(if (selectedSourceMode == "INTERNAL") 1 else 0)
        }
        body.addView(sourceSpinner, LinearLayout.LayoutParams(-1, dp(48)))
        sourceSpinner.onItemSelectedListener = object : android.widget.AdapterView.OnItemSelectedListener {
            override fun onNothingSelected(parent: android.widget.AdapterView<*>?) = Unit
            override fun onItemSelected(parent: android.widget.AdapterView<*>?, view: View?, position: Int, id: Long) {
                val next = if (position == 1) "INTERNAL" else "EKSTERNAL"
                if (selectedSourceMode != next) {
                    selectedSourceMode = next
                    sourcePrefs.edit().putString("source_mode", next).apply()
                    render()
                }
            }
        }
        val actions = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        actions.addView(actionButton("↻  MUAT ULANG") { render() }, LinearLayout.LayoutParams(0, dp(48), 1f))
        actions.addView(actionButton("↓  EKSPOR CSV") { exportReport() }, LinearLayout.LayoutParams(0, dp(48), 1f).apply {
            marginStart = dp(9)
        })
        body.addView(actions)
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
        val filename = if (selectedSourceMode == "INTERNAL") "internal_stockity_signal_log.csv" else "stockity_signal_log.csv"
        val file = File(filesDir, filename)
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
                        signal = value(row, "signal").uppercase(Locale.US),
                        score = value(row, "score").toDoubleOrNull(),
                        activeFactors = value(row, "activeFactors").takeIf { it.isNotBlank() }
                            ?.split("|")?.map { it.trim() }?.filter { it.isNotBlank() }?.toSet()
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
                    val primaryOutcome = value(row, "outcome").uppercase(Locale.US)
                    // Backward compatibility: earlier builds wrote OUTCOME one column late.
                    val shiftedOutcome = value(row, "outcomeMode").uppercase(Locale.US)
                    val outcome = if (primaryOutcome in setOf("MENANG", "KALAH", "BATAL")) primaryOutcome
                        else shiftedOutcome.takeIf { it in setOf("MENANG", "KALAH", "BATAL") }.orEmpty()
                    if (outcome.isNotBlank()) {
                        signal.outcome = outcome
                        signal.outcomeMode = if (primaryOutcome == outcome) value(row, "outcomeMode")
                            else value(row, "expiryPrice").ifBlank { "legacy-kolom-bergeser" }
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
        val signals = readSignals()
        if (signals.isEmpty()) {
            addSection("BELUM ADA DATA", listOf(
                "Belum ditemukan " + (if (selectedSourceMode == "INTERNAL") "internal_stockity_signal_log.csv" else "stockity_signal_log.csv") + " atau file belum berisi catatan SCAN.",
                "Buka panel Bot Stockity dan lakukan SCAN untuk mulai mengumpulkan data."
            ))
            return
        }
        val buySell = signals.filter { it.signal == "BUY" || it.signal == "SELL" }
        // Semua angka laporan berasal dari satu sumber: baris SCAN/OUTCOME
        // di stockity_signal_log.csv yang dipasangkan menggunakan scanId.
        // Akumulasi SharedPreferences lama tidak dapat dipetakan ke skor/faktor/arah
        // per sinyal, sehingga tidak boleh dicampur ke tabel analisis.
        val totalBuy = signals.count { it.signal == "BUY" }
        val totalSell = signals.count { it.signal == "SELL" }
        val totalWait = signals.count { it.signal == "WAIT" }
        val totalSignals = buySell.size
        val wins = buySell.count { it.outcome == "MENANG" }
        val losses = buySell.count { it.outcome == "KALAH" }
        val cancelled = buySell.count { it.outcome == "BATAL" }
        val completed = wins + losses
        val pending = (totalSignals - completed - cancelled).coerceAtLeast(0)
        val winRate = if (completed > 0) wins * 100.0 / completed else null
        addSummarySection(
            totalScans = signals.size, totalSignals = totalSignals,
            buy = totalBuy, sell = totalSell, wait = totalWait,
            wins = wins, losses = losses, cancelled = cancelled,
            pending = pending, completed = completed, winRate = winRate
        )
        val buySellLines = listOf(
            outcomeLine("BUY", buySell.filter { it.signal == "BUY" }),
            outcomeLine("SELL", buySell.filter { it.signal == "SELL" })
        )
        addTableSection("BUY VS SELL", listOf("ARAH", "WIN", "LOSS", "WIN RATE", "SAMPEL"),
            buySellLines.map { line ->
                val parts = line.split(": ", limit = 2)
                val values = Regex("""WIN (\d+) • LOSS (\d+) • win rate ([^ ]+) • sampel (\d+)""").find(parts.getOrElse(1) { "" })
                listOf(parts[0], values?.groupValues?.get(1) ?: "0", values?.groupValues?.get(2) ?: "0",
                    values?.groupValues?.get(3) ?: "—", values?.groupValues?.get(4) ?: "0")
            }, "Hasil BATAL dan belum tercatat tidak dimasukkan ke perhitungan win rate.")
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
        addTableSection("SCORE VS OUTCOME", listOf("RENTANG SCORE", "WIN", "LOSS", "WIN RATE", "SAMPEL"),
            scoreLines.filter { it.contains(": WIN ") }.map { line ->
                val label = line.substringBefore(": ")
                val values = Regex("""WIN (\d+) • LOSS (\d+) • win rate ([^ ]+) • n=(\d+)""").find(line)
                listOf(label, values?.groupValues?.get(1) ?: "0", values?.groupValues?.get(2) ?: "0",
                    values?.groupValues?.get(3) ?: "—", values?.groupValues?.get(4) ?: "0")
            }, "Pengelompokan memakai nilai absolut SCORE dan hanya hasil MENANG/KALAH.")
        val factorRows = factorColumns.keys.map { name ->
            // Kedua sumber memakai aturan yang sama: hanya SCAN yang mencatat faktor
            // aktif yang masuk penyebut WIN/LOSS. Tidak aktif = Belum digunakan.
            val eligible = completedSignals.filter { it.activeFactors?.contains(name) == true }
            val winTotal = eligible.count { it.outcome == "MENANG" }
            val lossTotal = eligible.count { it.outcome == "KALAH" }
            val w = eligible.count { it.outcome == "MENANG" && isAligned(it, name) }
            val l = eligible.count { it.outcome == "KALAH" && isAligned(it, name) }
            val unknownActivation = completedSignals.any { it.activeFactors == null } && eligible.isEmpty()
            val notUsed = completedSignals.isNotEmpty() && eligible.isEmpty() && !unknownActivation
            val wp = when {
                unknownActivation -> "Data lama"
                notUsed -> "Belum digunakan"
                winTotal > 0 -> "%.1f%%".format(Locale.US, w * 100.0 / winTotal)
                else -> "—"
            }
            val lp = when {
                unknownActivation -> "Data lama"
                notUsed -> "Belum digunakan"
                lossTotal > 0 -> "%.1f%%".format(Locale.US, l * 100.0 / lossTotal)
                else -> "—"
            }
            "$name: searah pada WIN $wp • searah pada LOSS $lp"
        }
        addTableSection(if (selectedSourceMode == "INTERNAL") "FAKTOR AKTIF VS HASIL" else "FAKTOR VS HASIL",
            listOf("FAKTOR", "SEARAH PADA WIN", "SEARAH PADA LOSS"),
            factorRows.map { line ->
                val label = line.substringBefore(": ")
                val values = Regex("""searah pada WIN (.*?) • searah pada LOSS (.*)""").find(line)
                listOf(label, values?.groupValues?.get(1) ?: "—", values?.groupValues?.get(2) ?: "—")
            },
            "Hanya SCAN yang mencatat faktor aktif dihitung. 'Belum digunakan' berarti faktor tidak dipakai pada hasil SCAN yang tersedia; 'Data lama' berarti catatan aktivasi belum tersedia. Persentase menunjukkan frekuensi faktor searah sinyal, bukan kontribusi kausal.")
        val history = signals.asReversed().take(30).map { item ->
            val score = item.score?.let { "%+.4f".format(Locale.US, it) } ?: "—"
            val result = item.outcome.ifBlank { if (item.signal == "WAIT") "WAIT" else "MENUNGGU" }
            "${item.time}  •  ${item.signal}  •  SCORE $score  •  $result  •  ${item.market}"
        }
        addTableSection("RIWAYAT TERBARU (MAKS. 30)", listOf("WAKTU", "MARKET", "SIGNAL", "SCORE", "HASIL"),
            signals.asReversed().take(30).map { item ->
                listOf(item.time.ifBlank { "—" }, item.market.ifBlank { "—" }, item.signal.ifBlank { "—" },
                    item.score?.let { "%+.4f".format(Locale.US, it) } ?: "—",
                    item.outcome.ifBlank { if (item.signal == "WAIT") "WAIT" else "MENUNGGU" })
            }.ifEmpty { listOf(listOf("—", "—", "—", "—", "Belum ada riwayat")) })
        addSection("CATATAN DATA", listOf(
            "Data dibaca dari file lokal aplikasi dan tidak dikirim ke Stockity.",
            "Sumber aktif: " + (if (selectedSourceMode == "INTERNAL") "internal_stockity_signal_log.csv" else "stockity_signal_log.csv") + ".",
            "SCAN dan OUTCOME dipasangkan menggunakan scanId. Baris lama dengan jumlah kolom berbeda dibaca berdasarkan nama kolom header.",
            "Hasil otomatis tetap merupakan klasifikasi berdasarkan harga yang tercatat; bukan konfirmasi order sungguhan.",
            "Analisis ini tidak mengubah formula faktor, bobot, ambang, keputusan BUY/SELL/WAIT, atau proses SCAN."
        ))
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

    private fun addSummarySection(totalScans: Int, totalSignals: Int, buy: Int, sell: Int, wait: Int,
        wins: Int, losses: Int, cancelled: Int, pending: Int, completed: Int, winRate: Double?) {
        val card = sectionCard()
        card.addView(sectionHeading("RINGKASAN", "STATISTIK UTAMA"))
        val first = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        first.addView(metricTile("TOTAL SCAN", totalScans.toString(), Color.WHITE), weightedMetric())
        first.addView(metricTile("TOTAL SINYAL", totalSignals.toString(), accentColor), weightedMetric().apply { marginStart = dp(8) })
        val second = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        second.addView(metricTile("BUY", buy.toString(), greenColor), weightedMetric())
        second.addView(metricTile("SELL", sell.toString(), redColor), weightedMetric().apply { marginStart = dp(8) })
        card.addView(first)
        card.addView(second, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })
        card.addView(text("DISTRIBUSI HASIL SCAN", 10, mutedColor, true).apply { setPadding(0, dp(14), 0, dp(5)) })
        card.addView(distributionBar(buy, sell, wait))
        val legend = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        legend.addView(text("BUY $buy", 10, greenColor), LinearLayout.LayoutParams(0, -2, 1f))
        legend.addView(text("SELL $sell", 10, redColor), LinearLayout.LayoutParams(0, -2, 1f))
        legend.addView(text("WAIT $wait", 10, mutedColor).apply { gravity = Gravity.END }, LinearLayout.LayoutParams(0, -2, 1f))
        card.addView(legend)
        card.addView(View(this).apply { setBackgroundColor(Color.rgb(48, 64, 86)) },
            LinearLayout.LayoutParams(-1, dp(1)).apply { topMargin = dp(12); bottomMargin = dp(8) })
        card.addView(text("MENANG  $wins     •     KALAH  $losses     •     BATAL  $cancelled", 12, Color.WHITE, true))
        card.addView(text("Belum ada hasil: $pending     •     Sampel hasil selesai: $completed", 11, mutedColor))
        card.addView(text("WIN RATE", 10, mutedColor, true).apply { setPadding(0, dp(10), 0, 0) })
        card.addView(text(winRate?.let { "%.2f%%".format(Locale.US, it) } ?: "Belum tersedia",
            22, if (winRate == null) mutedColor else greenColor, true))
        card.addView(text("Perhitungan hanya MENANG / (MENANG + KALAH). BATAL dan hasil belum tercatat tidak dihitung.",
            10, mutedColor))
        content.addView(card)
    }

    private fun sectionCard() = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(16), dp(15), dp(16), dp(16))
        background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(Color.rgb(25, 40, 61), cardColor)).apply {
            cornerRadius = dp(17).toFloat()
            setStroke(dp(1), Color.argb(45, 115, 155, 190))
        }
        layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(13) }
    }

    private fun sectionHeading(title: String, subtitle: String? = null): LinearLayout =
        LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(text(title, 14, accentColor, true).apply { letterSpacing = 0.015f; setPadding(0, 0, 0, dp(2)) })
            if (subtitle != null) addView(text(subtitle, 9, mutedColor, true))
            addView(View(this@PerformanceAnalysisActivity).apply { setBackgroundColor(Color.argb(100, 35, 205, 220)) },
                LinearLayout.LayoutParams(dp(34), dp(2)).apply { topMargin = dp(8); bottomMargin = dp(8) })
        }

    private fun metricTile(label: String, value: String, color: Int) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(11), dp(9), dp(8), dp(9))
        background = GradientDrawable().apply { setColor(surfaceColor); cornerRadius = dp(11).toFloat() }
        addView(text(label, 9, mutedColor, true))
        addView(text(value, 23, color, true).apply { setPadding(0, dp(2), 0, 0) })
    }

    private fun weightedMetric() = LinearLayout.LayoutParams(0, -2, 1f)

    private fun distributionBar(buy: Int, sell: Int, wait: Int): LinearLayout =
        LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            background = GradientDrawable().apply { setColor(Color.rgb(54, 69, 88)); cornerRadius = dp(5).toFloat() }
            clipToOutline = true
            if (buy > 0) addView(View(this@PerformanceAnalysisActivity).apply { setBackgroundColor(greenColor) },
                LinearLayout.LayoutParams(0, dp(9), buy.toFloat()))
            if (sell > 0) addView(View(this@PerformanceAnalysisActivity).apply { setBackgroundColor(redColor) },
                LinearLayout.LayoutParams(0, dp(9), sell.toFloat()))
            if (wait > 0) addView(View(this@PerformanceAnalysisActivity).apply { setBackgroundColor(Color.rgb(101, 119, 143)) },
                LinearLayout.LayoutParams(0, dp(9), wait.toFloat()))
        }

    private fun addTableSection(title: String, headers: List<String>, rows: List<List<String>>, note: String? = null) {
        val card = sectionCard()
        card.addView(sectionHeading(title, "TABEL RINGKASAN"))
        val horizontal = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = true
            clipToPadding = false
            addView(LinearLayout(this@PerformanceAnalysisActivity).apply {
                orientation = LinearLayout.VERTICAL
                val widths = when (headers.size) {
                    5 -> listOf(104, 62, 62, 92, 72)
                    3 -> listOf(148, 128, 128)
                    else -> headers.map { 100 }
                }
                addTableRow(headers, widths, true)
                rows.forEachIndexed { index, row -> addTableRow(row, widths, false, index) }
            })
        }
        card.addView(horizontal)
        if (note != null) card.addView(text(note, 10, mutedColor).apply {
            setPadding(0, dp(10), 0, 0)
            setLineSpacing(dp(2).toFloat(), 1f)
        })
        content.addView(card)
    }

    private fun LinearLayout.addTableRow(cells: List<String>, widths: List<Int>, header: Boolean, index: Int = 0) {
        val row = LinearLayout(this@PerformanceAnalysisActivity).apply {
            orientation = LinearLayout.HORIZONTAL
            setBackgroundColor(when {
                header -> Color.rgb(13, 91, 112)
                index % 2 == 0 -> Color.rgb(31, 48, 70)
                else -> Color.rgb(25, 40, 60)
            })
        }
        cells.forEachIndexed { column, value ->
            val cell = TextView(this@PerformanceAnalysisActivity).apply {
                text = value
                textSize = if (header) 9f else 11f
                setTextColor(when {
                    header -> Color.WHITE
                    value.equals("BUY", true) || value == "MENANG" -> greenColor
                    value.equals("SELL", true) || value == "KALAH" -> redColor
                    else -> Color.rgb(226, 234, 243)
                })
                if (header) setTypeface(typeface, android.graphics.Typeface.BOLD)
                gravity = if (column == 0) Gravity.START or Gravity.CENTER_VERTICAL else Gravity.CENTER
                setPadding(dp(9), dp(11), dp(9), dp(11))
                maxLines = 2
            }
            row.addView(cell, LinearLayout.LayoutParams(dp(widths.getOrElse(column) { 100 }), -2))
        }
        addView(row, LinearLayout.LayoutParams(-2, -2).apply { bottomMargin = dp(1) })
    }

    private fun addSection(title: String, lines: List<String>) {
        val card = sectionCard()
        card.addView(sectionHeading(title))
        lines.forEachIndexed { index, line ->
            val color = when {
                line.startsWith("BUY:") -> greenColor
                line.startsWith("SELL:") -> redColor
                else -> Color.rgb(226, 234, 243)
            }
            card.addView(text(line, 12, color).apply {
                setPadding(0, dp(6), 0, dp(6))
                setLineSpacing(dp(2).toFloat(), 1f)
            })
            if (index < lines.lastIndex) card.addView(View(this).apply {
                setBackgroundColor(Color.argb(30, 150, 175, 205))
            }, LinearLayout.LayoutParams(-1, dp(1)))
        }
        content.addView(card)
    }

    private fun exportReport() {
        val signals = readSignals()
        if (signals.isEmpty()) {
            Toast.makeText(this, "Belum ada data untuk diekspor.", Toast.LENGTH_SHORT).show()
            return
        }
        val rows = mutableListOf(
            Stage6Engine.csvRow(listOf("scanId", "time", "market", "signal", "score", "outcome", "outcomeMode") + factorColumns.keys)
        )
        signals.forEach { item ->
            rows.add(Stage6Engine.csvRow(listOf(
                item.scanId, item.time, item.market, item.signal,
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
        background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(Color.rgb(0, 137, 164), Color.rgb(0, 103, 132))).apply {
            cornerRadius = dp(12).toFloat()
            setStroke(dp(1), Color.argb(45, 100, 225, 235))
        }
        setOnTouchListener { view, event ->
            when (event.actionMasked) {
                android.view.MotionEvent.ACTION_DOWN -> view.animate()
                    .scaleX(0.975f).scaleY(0.975f).alpha(0.92f).setDuration(75L).start()
                android.view.MotionEvent.ACTION_UP, android.view.MotionEvent.ACTION_CANCEL -> view.animate()
                    .scaleX(1f).scaleY(1f).alpha(1f).setDuration(130L).start()
            }
            false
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
