package com.trades84.botstockity

import android.app.Service
import android.app.AlertDialog
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.ContentValues
import android.graphics.Color
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.animation.ValueAnimator
import android.graphics.Bitmap
import android.util.Log
import android.content.res.ColorStateList
import android.graphics.drawable.RippleDrawable
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.SystemClock
import android.os.IBinder
import android.provider.Settings
import android.provider.MediaStore
import android.os.Environment
import android.net.Uri
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.atomic.AtomicBoolean
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.ProgressBar
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Switch
import android.media.AudioManager
import android.media.ToneGenerator
import android.widget.ImageView
import java.io.File

class InternalOverlayService : Service() {
    private lateinit var wm: WindowManager
    private var panel: View? = null
    private var panelLayoutParams: WindowManager.LayoutParams? = null
    @Volatile private var hostVisible = true
    private var panelAttached = false
    private var expanded = false
    private var market = "Belum terbaca"
    private var payout = "--"
    private var marketActive = false
    private var status = "Menunggu layanan pembaca"
    private var statusTextView: TextView? = null
    private var compactInfoTextView: TextView? = null
    private var compactSignalTextView: TextView? = null
    private var compactCountdownTextView: TextView? = null
    private var compactMarketTextView: TextView? = null
    private var marketTextView: TextView? = null
    private var marketRegimeTextView: TextView? = null
    private var payoutTextView: TextView? = null
    private var timingTextView: TextView? = null
    private var captureStatusView: TextView? = null
    private var captureThumbnail: ImageView? = null
    private var readerDiagnosticTextView: TextView? = null
    private var readerSource = "menunggu"
    private var readerPreview = "Belum ada teks yang terbaca"
    private var readerRawText = "—"
    private var readerCleanText = "—"
    private var readerDomDiagnosis = "DOM belum diperiksa"
    private var readerReadAtWall = 0L
    private var readerDomRaw = "—"
    private var readerOcrRaw = "—"
    private var readerCandidates = "0 kandidat"
    private var readerParserBefore = "—"
    private var readerParserAfter = "—"
    private var readerParserReason = "Belum ada hasil parser"
    private var readerStatusReason = "Halaman belum diperiksa"
    private var readerPageAlive = false
    private var readerConsecutiveFailures = 0
    private var chartLeftRatio = -1f
    private var chartTopRatio = -1f
    private var chartRightRatio = -1f
    private var chartBottomRatio = -1f
    private var captureResultText = "Belum ada tangkapan"
    private var detectionFile = "—"
    private var captureBitmap: Bitmap? = null
    private var detectionBitmap: Bitmap? = null
    private var lastCaptureFile = "—"
    private var scanInProgress = false
    private var scanButtonView: View? = null
    private var scanButtonPulseAnimator: android.animation.ObjectAnimator? = null
    private var lastAutoScanAttemptAt = 0L
    private var signalToneGenerator: ToneGenerator? = null
    private var lastMarketReadAt = 0L
    private var lastScanDebug = "SCAN belum dijalankan"
    private var layoutAuditSummary = "Audit belum berjalan"
    private val marketFilterViews = mutableMapOf<String, TextView>()
    private val factorValueViews = mutableMapOf<String, TextView>()
    private val factorLabelViews = mutableMapOf<String, TextView>()
    private val factorDetails = mutableMapOf<String, String>()
    private val factorProgressViews = mutableMapOf<String, SplitProgressView>()
    private val signalValueViews = mutableMapOf<String, TextView>()
    private val signalProgressViews = mutableMapOf<String, SplitProgressView>()
    private var signalReasonView: TextView? = null
    private var lastStage6Result: Stage6Result? = null
    private val payoutReferencePrefs by lazy { getSharedPreferences("internal_panel_stockity_payout_reference", MODE_PRIVATE) }
    private val marketFilterPrefs by lazy { getSharedPreferences("internal_panel_market_filter_settings", MODE_PRIVATE) }
    private val signalScorePrefs by lazy { getSharedPreferences("internal_panel_signal_score_settings", MODE_PRIVATE) }
    private val factorSelectionPrefs by lazy { getSharedPreferences("internal_panel_factor_selection", MODE_PRIVATE) }
    private val defaultFactorNames = listOf("Trend", "Price Action", "Support / Resistance", "Momentum", "Candlestick", "Bollinger + EMA")
    private fun selectedFactorNames(): List<String> {
        val raw = factorSelectionPrefs.getString("selected_factors", null) ?: return defaultFactorNames
        return try {
            val parsed = JSONArray(raw).let { array -> (0 until array.length()).map { array.getString(it) } }
            parsed.takeIf { it.size in 4..6 && it.distinct().size == it.size && it.all { name -> name in Stage6Engine.ALL_FACTOR_NAMES } } ?: defaultFactorNames
        } catch (_: Exception) { defaultFactorNames }
    }
    private fun saveSelectedFactorNames(names: List<String>) {
        factorSelectionPrefs.edit().putString("selected_factors", JSONArray(names).toString()).apply()
    }

    // Maksimal lima strategi favorit, disimpan khusus INTERNAL.
    private data class FavoriteFactorStrategy(val name: String, val factors: List<String>)

    private fun favoriteFactorStrategies(): MutableList<FavoriteFactorStrategy> {
        val raw = factorSelectionPrefs.getString("favorite_strategies", null) ?: return mutableListOf()
        return try {
            val array = JSONArray(raw)
            MutableList(array.length()) { index ->
                val item = array.getJSONObject(index)
                val factorsJson = item.optJSONArray("factors") ?: JSONArray()
                val factors = (0 until factorsJson.length()).map { factorsJson.getString(it) }
                    .filter { it in Stage6Engine.ALL_FACTOR_NAMES }.distinct()
                FavoriteFactorStrategy(item.optString("name").ifBlank { "Strategi ${index + 1}" }, factors)
            }.filter { it.factors.size in 4..6 }.toMutableList()
        } catch (_: Exception) { mutableListOf() }
    }

    private fun saveFavoriteFactorStrategies(items: List<FavoriteFactorStrategy>) {
        val array = JSONArray()
        items.take(5).forEach { item ->
            array.put(JSONObject().apply {
                put("name", item.name)
                put("factors", JSONArray(item.factors))
            })
        }
        factorSelectionPrefs.edit().putString("favorite_strategies", array.toString()).apply()
    }

    private fun showInternalOverlayDialog(dialog: AlertDialog, width: Int? = null, height: Int? = null) {
        // Set overlay type before show; otherwise AlertDialog may attach with a null Activity token.
        dialog.window?.setType(WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY)
        if (width != null || height != null) dialog.window?.setLayout(width ?: -2, height ?: -2)
        try { dialog.show() } catch (error: WindowManager.BadTokenException) {
            Log.e("BotStockityDialog", "Gagal menampilkan dialog overlay", error)
            android.widget.Toast.makeText(this, "Dialog tidak dapat dibuka. Coba lagi.", android.widget.Toast.LENGTH_SHORT).show()
        }
    }

    private fun showFavoriteStrategiesDialog() {
        val favorites = favoriteFactorStrategies()
        val labels = favorites.mapIndexed { index, item ->
            "${index + 1}. ${item.name} (${item.factors.size} faktor)"
        }.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle("STRATEGI FAVORIT")
            .setItems(labels) { _, which ->
                val chosen = favorites.getOrNull(which) ?: return@setItems
                saveSelectedFactorNames(chosen.factors)
                android.widget.Toast.makeText(this, "Strategi ${chosen.name} diterapkan.", android.widget.Toast.LENGTH_SHORT).show()
                render()
            }
            .setPositiveButton("KELOLA") { _, _ -> showManageFavoriteStrategiesDialog() }
            .setNegativeButton("TUTUP", null)
            .create().also { showInternalOverlayDialog(it) }
    }

    private fun showManageFavoriteStrategiesDialog() {
        val favorites = favoriteFactorStrategies()
        val labels = arrayOf("＋ Tambah strategi") + favorites.mapIndexed { index, item ->
            "${index + 1}. ${item.name} • ${item.factors.size} faktor"
        }.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle("KELOLA STRATEGI FAVORIT")
            .setItems(labels) { _, which ->
                if (which == 0) {
                    if (favorites.size >= 5) {
                        android.widget.Toast.makeText(this, "Maksimal 5 strategi favorit.", android.widget.Toast.LENGTH_SHORT).show()
                    } else {
                        showFavoriteStrategyNameDialog("Strategi ${favorites.size + 1}") { name ->
                            showFavoriteStrategyFactorDialog(selectedFactorNames()) { factors ->
                                favorites.add(FavoriteFactorStrategy(name, factors))
                                saveFavoriteFactorStrategies(favorites)
                                showManageFavoriteStrategiesDialog()
                            }
                        }
                    }
                } else {
                    val index = which - 1
                    val item = favorites.getOrNull(index) ?: return@setItems
                    AlertDialog.Builder(this)
                        .setTitle(item.name)
                        .setItems(arrayOf("GANTI NAMA", "UBAH FAKTOR", "HAPUS STRATEGI")) { _, action ->
                            when (action) {
                                0 -> showFavoriteStrategyNameDialog(item.name) { name ->
                                    favorites[index] = item.copy(name = name)
                                    saveFavoriteFactorStrategies(favorites)
                                    showManageFavoriteStrategiesDialog()
                                }
                                1 -> showFavoriteStrategyFactorDialog(item.factors) { factors ->
                                    favorites[index] = item.copy(factors = factors)
                                    saveFavoriteFactorStrategies(favorites)
                                    showManageFavoriteStrategiesDialog()
                                }
                                2 -> {
                                    favorites.removeAt(index)
                                    saveFavoriteFactorStrategies(favorites)
                                    showManageFavoriteStrategiesDialog()
                                }
                            }
                        }
                        .setNegativeButton("BATAL", null)
                        .create().also { showInternalOverlayDialog(it) }
                }
            }
            .setNegativeButton("SELESAI", null)
            .create().also { showInternalOverlayDialog(it) }
    }

    private fun showFavoriteStrategyNameDialog(initial: String, onSave: (String) -> Unit) {
        val input = android.widget.EditText(this).apply {
            setText(initial)
            hint = "Nama strategi"
            setSingleLine(true)
            setPadding(dp(14), dp(10), dp(14), dp(10))
        }
        AlertDialog.Builder(this)
            .setTitle("NAMA STRATEGI")
            .setView(input)
            .setNegativeButton("BATAL", null)
            .setPositiveButton("LANJUT") { _, _ ->
                val name = input.text?.toString()?.trim().orEmpty()
                if (name.isBlank()) {
                    android.widget.Toast.makeText(this, "Nama strategi tidak boleh kosong.", android.widget.Toast.LENGTH_SHORT).show()
                } else onSave(name.take(28))
            }
            .create().also { showInternalOverlayDialog(it) }
    }

    private fun showFavoriteStrategyFactorDialog(initial: List<String>, onSave: (List<String>) -> Unit) {
        val names = Stage6Engine.ALL_FACTOR_NAMES
        val selected = initial.filter { it in names }.toMutableSet()
        val checked = BooleanArray(names.size) { names[it] in selected }
        lateinit var dialog: AlertDialog
        dialog = AlertDialog.Builder(this)
            .setTitle("FAKTOR STRATEGI (4–6)")
            .setMultiChoiceItems(names.toTypedArray(), checked) { _, which, isChecked ->
                if (isChecked) {
                    if (selected.size >= 6) {
                        dialog.listView.setItemChecked(which, false)
                        android.widget.Toast.makeText(this, "Maksimal 6 faktor.", android.widget.Toast.LENGTH_SHORT).show()
                    } else selected.add(names[which])
                } else {
                    if (selected.size <= 4) {
                        dialog.listView.setItemChecked(which, true)
                        android.widget.Toast.makeText(this, "Minimal 4 faktor.", android.widget.Toast.LENGTH_SHORT).show()
                    } else selected.remove(names[which])
                }
            }
            .setNegativeButton("BATAL", null)
            .setPositiveButton("SIMPAN", null)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                if (selected.size !in 4..6) {
                    android.widget.Toast.makeText(this, "Pilih 4 sampai 6 faktor.", android.widget.Toast.LENGTH_SHORT).show()
                    return@setOnClickListener
                }
                onSave(names.filter { it in selected })
                dialog.dismiss()
            }
        }
        showInternalOverlayDialog(dialog)
    }

    private fun minimumSignalDifferencePoints(): Int = signalScorePrefs.getInt("minimum_difference_points", Stage6Engine.DEFAULT_SCORE_DIFFERENCE_POINTS).coerceIn(1, 50)
    private val buyTimePrefs by lazy { getSharedPreferences("internal_panel_buy_time_settings", MODE_PRIVATE) }
    private fun isMinimumBuyTimeEnabled(): Boolean = buyTimePrefs.getBoolean("minimum_buy_time_enabled", true)
    private fun minimumBuyTimeSeconds(): Int = buyTimePrefs.getInt("minimum_buy_time_seconds", Stage6Engine.MIN_BUY_SECONDS).coerceIn(1, 59)
    private fun isSidewaysFilterEnabled(): Boolean = marketFilterPrefs.getBoolean("sideways_filter_enabled", true)
    private fun payoutReference(marketName: String = market): String = payoutReferencePrefs.getString("reference:$marketName", "").orEmpty()
    private fun normalizedPayout(value: String): Double? = value.trim().replace("%", "").replace(",", ".").toDoubleOrNull()?.let { if (it <= 1.0) it * 100.0 else it }?.takeIf { it in 1.0..100.0 }
    // Semua instrumen yang berhasil dibaca MarketParser dari layar Stockity valid,
    // bukan hanya Crypto IDX. Tetap wajib ada nama market, pembacaan segar, dan payout valid.
    private fun validTargetMarket(): Boolean = marketActive && hasFreshMarketRead() &&
        market.trim().isNotEmpty() && normalizedPayout(payout) != null
    private fun marketPayoutMismatch(): Boolean = !validTargetMarket() || (payoutReference().isNotBlank() && normalizedPayout(payout) != normalizedPayout(payoutReference()))
    private fun establishPayoutReference(): Boolean {
        if (!validTargetMarket()) return false
        payoutReferencePrefs.edit().putString("reference:$market", payout).commit()
        refreshCompactBar()
        return true
    }
    private val lastScanDisplayState = LastScanDisplayState()
    private var latestPriceText = ""
    private var latestPriceReason = "harga sumbu kanan belum terbaca"
    private var latestPriceReadAt = 0L
    private var lastScanPrice: Double? = null
    private var lastScanPriceText = ""
    private var lastScanPriceReason = "harga sumbu kanan belum terbaca"
    private var lastScanId = ""
    private var lastScanStartedElapsed = 0L
    private var pendingScanId = ""
    private var pendingSignal: String? = null
    private var pendingMarket = ""
    private var pendingPayout = ""
    private var pendingEntryPrice: Double? = null
    private var pendingEntryStartAt = 0L
    private var pendingExpiryAt = 0L
    private var pendingEntryStartWallAt = 0L
    private var pendingExpiryWallAt = 0L
    private var pendingManualReady = false
    private var pendingManualOnly = false
    private var pendingOutcomeRecorded = false
    private val pendingOutcomePrefs by lazy { getSharedPreferences("internal_panel_pending_signal_outcome", MODE_PRIVATE) }
    private var lastOutcomeDisplay = ""
    private var lastAnalysis: MarketAnalysisResult? = null
    private var totalFilterScans = 0
    private val filterScanCounts = mutableMapOf<String, Int>()
    private var totalFactorScans = 0
    private val factorZeroCounts = mutableMapOf<String, Int>()
    private val factorScanCounts = mutableMapOf<String, Int>()
    private var lastDetectedCandles: List<DetectedCandle> = emptyList()
    private var lastFactorCandleIndices: List<Int> = emptyList()
    private var lastBitmapWidth = 0
    private var lastBitmapHeight = 0
    private var lastChartTop = 0
    private var lastChartBottom = 0
    private var lastChartBoundsSource = "proporsi"
    private var nodeChartTopScreen = -1
    private var nodeChartBottomScreen = -1
    private var nodeScreenWidth = 0
    private var nodeScreenHeight = 0
    private var scanBuyTime = "tidak terbaca"
    private var scanExpiryTime = "tidak terbaca"
    private var scanStartedAtIso = "tidak terbaca"
    private var lastBoundaryOriginalTop = 0
    private var lastBoundaryOriginalBottom = 0
    private var lastBoundsExpanded = false
    private var lastStage5BDiagnostics: Map<String, Any> = emptyMap()
    private var lastStage5CDiagnostics: Map<String, Any> = emptyMap()
    // Simpan hasil Stage 5C agar kartu tetap terisi setelah panel mini dibuka kembali.
    private val lastStage5CReadings = mutableMapOf<String, Stage5CReading>()
    private val lastOptionalFactorReadings = mutableMapOf<String, FactorReading>()
    private var lastTemporaryAgeAtScan: Int? = null
    private var lastPhoneClockAtScanMillis: Long? = null
    private var lastScanCandlePeriodSeconds: Int = 60
    private var lastTimerReadableAtScan = false
    private var lastBuyTimerArgument = "tidak terbaca"
    private var lastExpiryTimerArgument = "tidak terbaca"
    private lateinit var handler: Handler
    private var lastRenderedCountdown = ""
    // Countdown UI dipisahkan dari pekerjaan timer/Auto Scan agar refresh berat
    // tidak menggeser pembaruan angka di panel mini.
    private val countdownTick = object : Runnable {
        override fun run() {
            val label = compactCountdownLabel()
            if (label != lastRenderedCountdown) {
                compactCountdownTextView?.text = label
                lastRenderedCountdown = label
            }
            val now = System.currentTimeMillis()
            val delayToNextSecond = 1000L - Math.floorMod(now, 1000L)
            handler.postDelayed(this, delayToNextSecond.coerceIn(50L, 1000L))
        }
    }

    private val timerTick = object : Runnable {
        override fun run() {
            updateMarketFreshness()
            if (marketActive) refreshMarketFilterTimers()
            checkPendingSignalExpiry()
            checkAutoScanSchedule()
            refreshLastScanDisplayAge()
            handler.postDelayed(this, 1000L)
        }
    }

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                InternalMarketActions.ACTION_MARKET -> {
                    val nextMarket = intent.getStringExtra("market") ?: "UNKNOWN"
                    val nextPayout = intent.getStringExtra("payout") ?: "--"
                    readerSource = intent.getStringExtra("reader_source") ?: "DOM"
                    readerPreview = intent.getStringExtra("reader_preview").orEmpty().take(200)
                    readerRawText = intent.getStringExtra("reader_raw").orEmpty().take(100).ifBlank { readerPreview.take(100) }
                    readerCleanText = intent.getStringExtra("reader_clean").orEmpty().take(100).ifBlank { nextMarket + " " + nextPayout }
                    readerDomDiagnosis = intent.getStringExtra("reader_dom_diagnosis") ?: readerDomDiagnosis
                    readerReadAtWall = intent.getLongExtra("reader_read_at_wall", readerReadAtWall)
                    readerDomRaw = intent.getStringExtra("reader_dom_raw") ?: readerDomRaw
                    readerOcrRaw = intent.getStringExtra("reader_ocr_raw") ?: readerOcrRaw
                    readerCandidates = intent.getStringExtra("reader_candidates") ?: readerCandidates
                    readerParserBefore = intent.getStringExtra("reader_parser_before") ?: readerParserBefore
                    readerParserAfter = intent.getStringExtra("reader_parser_after") ?: readerParserAfter
                    readerParserReason = intent.getStringExtra("reader_parser_reason") ?: readerParserReason
                    readerStatusReason = intent.getStringExtra("reader_status_reason") ?: readerStatusReason
                    readerPageAlive = intent.getBooleanExtra("reader_page_alive", true)
                    readerConsecutiveFailures = intent.getIntExtra("reader_failures", 0)
                    chartLeftRatio = intent.getFloatExtra("chart_left_ratio", chartLeftRatio)
                    chartTopRatio = intent.getFloatExtra("chart_top_ratio", chartTopRatio)
                    chartRightRatio = intent.getFloatExtra("chart_right_ratio", chartRightRatio)
                    chartBottomRatio = intent.getFloatExtra("chart_bottom_ratio", chartBottomRatio)
                    latestPriceText = intent.getStringExtra("price_text").orEmpty()
                    latestPriceReason = intent.getStringExtra("price_reason") ?: "harga sumbu kanan tidak ditemukan"
                    latestPriceReadAt = intent.getLongExtra("price_read_at", SystemClock.elapsedRealtime())
                    nodeChartTopScreen = intent.getIntExtra("chart_top_screen", -1)
                    nodeChartBottomScreen = intent.getIntExtra("chart_bottom_screen", -1)
                    nodeScreenWidth = intent.getIntExtra("screen_width", 0)
                    nodeScreenHeight = intent.getIntExtra("screen_height", 0)
                    if (!expanded) handler.post { alignMiniPanelToChartLine() }
                    if (market == nextMarket && payout == nextPayout && status == "Market terbaca") {
                        lastMarketReadAt = intent.getLongExtra("read_at", SystemClock.elapsedRealtime())
                        marketActive = true
                        status = "Market terbaca"
                        refreshReaderDiagnostic()
                        if (expanded) refreshExpandedPanel() else refreshCompactBar()
                        return
                    }
                    market = nextMarket
                    payout = nextPayout
                    lastMarketReadAt = intent.getLongExtra("read_at", SystemClock.elapsedRealtime())
                    marketActive = true
                    refreshReaderDiagnostic()
                    status = "Market terbaca"
                    if (expanded) refreshExpandedPanel() else refreshCompactBar()
                }
                InternalMarketActions.ACTION_STATUS -> {
                    val nextStatus = intent.getStringExtra("status") ?: "Pembacaan belum berhasil"
                    readerSource = intent.getStringExtra("reader_source") ?: readerSource
                    readerPreview = intent.getStringExtra("reader_preview").orEmpty().take(200)
                    readerRawText = intent.getStringExtra("reader_raw").orEmpty().take(100).ifBlank { readerPreview.take(100) }
                    readerCleanText = intent.getStringExtra("reader_clean").orEmpty().take(100)
                    readerDomDiagnosis = intent.getStringExtra("reader_dom_diagnosis") ?: readerDomDiagnosis
                    readerReadAtWall = intent.getLongExtra("reader_read_at_wall", readerReadAtWall)
                    readerDomRaw = intent.getStringExtra("reader_dom_raw") ?: readerDomRaw
                    readerOcrRaw = intent.getStringExtra("reader_ocr_raw") ?: readerOcrRaw
                    readerCandidates = intent.getStringExtra("reader_candidates") ?: readerCandidates
                    readerParserBefore = intent.getStringExtra("reader_parser_before") ?: readerParserBefore
                    readerParserAfter = intent.getStringExtra("reader_parser_after") ?: readerParserAfter
                    readerParserReason = intent.getStringExtra("reader_parser_reason") ?: readerParserReason
                    readerStatusReason = intent.getStringExtra("reader_status_reason") ?: readerStatusReason
                    readerPageAlive = intent.getBooleanExtra("reader_page_alive", false)
                    readerConsecutiveFailures = intent.getIntExtra("reader_failures", readerConsecutiveFailures)
                    // Jangan pernah mempertahankan nama/payout lama ketika chip aktif gagal dibaca.
                    market = "Market tidak terbaca"
                    payout = "--"
                    marketActive = false
                    lastMarketReadAt = 0L
                    status = if (readerPageAlive) "Market tidak terbaca" else "Stockity tidak aktif"
                    refreshReaderDiagnostic()
                    if (expanded) refreshExpandedPanel() else refreshCompactBar()
                }
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_SET_HOST_VISIBLE) {
            setHostVisible(intent.getBooleanExtra(EXTRA_HOST_VISIBLE, false))
            return START_STICKY
        }
        if (intent?.getBooleanExtra("start_mini_panel", false) == true && expanded) {
            expanded = false
            render()
        }
        return START_STICKY
    }

    private fun setHostVisible(visible: Boolean) {
        hostVisible = visible
        val currentPanel = panel ?: return
        if (!visible) {
            if (panelAttached) {
                try {
                    // Remove the actual overlay window now; GONE can still leave it
                    // composited over Home/Recents during the transition.
                    wm.removeViewImmediate(currentPanel)
                } catch (_: Exception) {
                    try { wm.removeView(currentPanel) } catch (_: Exception) {}
                } finally {
                    panelAttached = false
                }
            }
            return
        }
        if (!panelAttached && Settings.canDrawOverlays(this)) {
            val params = panelLayoutParams ?: (currentPanel.layoutParams as? WindowManager.LayoutParams)
            if (params != null) {
                try {
                    wm.addView(currentPanel, params)
                    panelAttached = true
                    if (!expanded) currentPanel.post { alignMiniPanelToChartLine() }
                } catch (e: Exception) {
                    Log.w("InternalOverlayService", "Panel attach failed", e)
                }
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        activeInstance = this
        isRunning = true
        handler = Handler(mainLooper)
        wm = getSystemService(WINDOW_SERVICE) as WindowManager
        loadCumulativeStats()
        restorePendingSignal()
        val filter = IntentFilter().apply {
            addAction(InternalMarketActions.ACTION_MARKET)
            addAction(InternalMarketActions.ACTION_STATUS)
        }
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(receiver, filter, RECEIVER_NOT_EXPORTED)
        else {
            @Suppress("DEPRECATION")
            registerReceiver(receiver, filter)
        }
        render()
        handler.post(timerTick)
        handler.post(countdownTick)
    }

    private fun render() {
        if (!Settings.canDrawOverlays(this)) { stopSelf(); return }
        panel?.let { old ->
            if (panelAttached) {
                try { wm.removeViewImmediate(old) } catch (_: Exception) {}
                panelAttached = false
            }
        }
        compactInfoTextView = null
        // Keep the last full-panel SCAN control as a detached action trigger while
        // the mini panel is active. Its click handler runs the same capture pipeline
        // against the current panel window, without expanding the UI.
        if (expanded) scanButtonView = null
        compactSignalTextView = null
        compactCountdownTextView = null
        marketTextView = null
        marketRegimeTextView = null
        payoutTextView = null
        timingTextView = null
        captureStatusView = null
        captureThumbnail = null
        readerDiagnosticTextView = null
        marketFilterViews.clear()
        factorValueViews.clear()
        factorLabelViews.clear()
        factorDetails.clear()
        factorProgressViews.clear()
        signalValueViews.clear()
        signalProgressViews.clear()
        signalReasonView = null

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.rgb(9, 15, 27))
            setPadding(dp(8), dp(1), dp(8), dp(2))
        }
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        header.addView(text("BOT STOCKITY", 14, CYAN).apply { includeFontPadding = false; maxLines = 1 },
            LinearLayout.LayoutParams(0, dp(28), 1f))
        val versionView = text("APK v" + (packageManager.getPackageInfo(packageName, 0).versionName ?: "--"), 11, MUTED).apply {
            gravity = Gravity.CENTER
            includeFontPadding = false
            setPadding(dp(8), dp(7), dp(8), dp(7))
            isClickable = true
            isLongClickable = true
            isFocusable = true
        }
        installVersionDebugGesture(versionView, root)
        header.addView(versionView)
        header.addView(headerControl(if (expanded) "−" else "BUKA", if (expanded) "Minimalkan panel" else "Buka kembali panel") {
            if (expanded) minimizePanel() else expandPanel()
        }, LinearLayout.LayoutParams(if (expanded) dp(40) else dp(54), dp(32)).apply { marginStart = dp(5) })
        if (expanded) header.addView(headerControl("×", "Tutup panel") {
            getSharedPreferences(PREFS_HOST, MODE_PRIVATE).edit().putBoolean(KEY_PANEL_ENABLED, false).apply()
            stopSelf()
        }, LinearLayout.LayoutParams(dp(34), dp(28)).apply { marginStart = dp(4) })
        if (expanded) root.addView(header)

        if (expanded) {
            val compact = resources.displayMetrics.heightPixels / resources.displayMetrics.density < 700f || resources.configuration.fontScale > 1.15f
            val gap = if (compact) dp(2) else dp(4)
            root.setPadding(dp(7), dp(3), dp(7), dp(4))
            root.setOnApplyWindowInsetsListener { view, insets ->
                val top = if (Build.VERSION.SDK_INT >= 30) insets.getInsets(android.view.WindowInsets.Type.statusBars() or android.view.WindowInsets.Type.displayCutout()).top else 0
                val bottom = if (Build.VERSION.SDK_INT >= 30) insets.getInsets(android.view.WindowInsets.Type.navigationBars() or android.view.WindowInsets.Type.displayCutout()).bottom else 0
                view.setPadding(dp(7), top, dp(7), bottom + dp(4)); insets
            }
            val body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(0, gap, 0, gap) }
            val marketCard = card("MARKET").apply {
                val row = horizontalRow().apply { setPadding(dp(4), dp(3), dp(4), dp(4)) }
                val identity = LinearLayout(this@InternalOverlayService).apply {
                    orientation = LinearLayout.VERTICAL
                    gravity = Gravity.CENTER_VERTICAL
                }
                marketTextView = text(market, if (compact) 14 else 16, if (marketActive) Color.WHITE else MUTED).apply {
                    maxLines = 2
                    ellipsize = android.text.TextUtils.TruncateAt.END
                    includeFontPadding = false
                    letterSpacing = 0.01f
                    typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.BOLD)
                }
                statusTextView = text(marketStatusLabel(), 10, if (marketActive) GREEN else MUTED).apply {
                    gravity = Gravity.CENTER
                    maxLines = 1
                    includeFontPadding = false
                    setPadding(dp(8), dp(3), dp(8), dp(3))
                    background = GradientDrawable().apply {
                        setColor(if (marketActive) Color.argb(30, 72, 205, 135) else Color.argb(24, 145, 160, 180))
                        cornerRadius = dp(20).toFloat()
                    }
                }
                identity.addView(marketTextView)
                identity.addView(statusTextView, LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(4) })
                marketRegimeTextView = text(marketRegimeLabel(), 10, marketRegimeColor()).apply {
                    maxLines = 1
                    includeFontPadding = false
                    typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.BOLD)
                    setPadding(0, dp(3), 0, 0)
                }
                identity.addView(marketRegimeTextView)
                // Diagnostik DOM/OCR tetap dipelihara untuk log/debug, tetapi tidak ditampilkan di kartu MARKET.
                readerDiagnosticTextView = null
                row.addView(identity, LinearLayout.LayoutParams(0, -1, 1f))
                val payoutPanel = LinearLayout(this@InternalOverlayService).apply {
                    orientation = LinearLayout.VERTICAL
                    gravity = Gravity.CENTER or Gravity.END
                    setPadding(dp(12), dp(5), dp(12), dp(5))
                    background = GradientDrawable().apply {
                        setColor(Color.argb(25, 72, 205, 135))
                        cornerRadius = dp(12).toFloat()
                        setStroke(dp(1), Color.argb(65, 72, 205, 135))
                    }
                }
                payoutPanel.addView(text("PAYOUT", 9, MUTED).apply {
                    gravity = Gravity.CENTER
                    letterSpacing = 0.12f
                    includeFontPadding = false
                    typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.BOLD)
                })
                payoutTextView = text(payout, if (compact) 18 else 21, GREEN).apply {
                    gravity = Gravity.CENTER
                    maxLines = 1
                    includeFontPadding = false
                    typeface = android.graphics.Typeface.create("sans-serif", android.graphics.Typeface.BOLD)
                    setPadding(0, dp(2), 0, 0)
                }
                payoutPanel.addView(payoutTextView)
                row.addView(payoutPanel, LinearLayout.LayoutParams(dp(104), -1).apply { marginStart = dp(6) })
                row.minimumHeight = dp(if (compact) 58 else 64)
                addView(row, LinearLayout.LayoutParams(-1, 0, 1f))
                minimumHeight = dp(if (compact) 76 else 82)
            }
            marketCard.setOnClickListener { showMarketCardMenuDialog() }
            addWeightedCard(body, marketCard, 1.15f, gap)
            val signalCard = card("SINYAL").apply {
                fun cell(label: String, value: String, color: Int = Color.WHITE) = miniValueCard(label, value, color, compact)
                val top = horizontalRow()
                top.addView(cell("SIGNAL", "WAIT"), weightedCell()); top.addView(cell("SCORE", "--"), weightedCell())
                val time = cell("BELI / EXP", if (marketActive) "${formatTimer(phoneCycleRemainingSeconds(activeCandlePeriodSeconds()))} / --:--" else "-- / --")
                timingTextView = (time as LinearLayout).getChildAt(1) as TextView
                top.addView(time, weightedCell()); addView(top, LinearLayout.LayoutParams(-1, 0, 1f))
                val bottom = horizontalRow()
                bottom.addView(cell("BUY", "--", GREEN), weightedCell()); bottom.addView(cell("SELISIH", "--"), weightedCell()); bottom.addView(cell("SELL", "--", RED), weightedCell())
                addView(bottom, LinearLayout.LayoutParams(-1, 0, 1f))
                setOnClickListener { showSignalDialog() }
            }
            addWeightedCard(body, signalCard, 1.7f, gap)
            val factorCard = card("FAKTOR").apply {
                val selector = Button(this@InternalOverlayService).apply {
                    text = "ATUR 4–6 FAKTOR AKTIF"
                    textSize = 10f
                    isAllCaps = false
                    setTextColor(Color.WHITE)
                    background = GradientDrawable().apply { setColor(Color.rgb(8, 105, 137)); cornerRadius = dp(9).toFloat() }
                    setOnClickListener { showFactorSelectionDialog() }
                }
                addView(selector, LinearLayout.LayoutParams(-1, dp(38)).apply { bottomMargin = dp(4) })
                selectedFactorNames().chunked(2).forEach { pair ->
                    val row = horizontalRow()
                    pair.forEach { name -> row.addView(factorTile(name, compact, true), LinearLayout.LayoutParams(0, -1, 1f).apply { marginStart = dp(3); marginEnd = dp(3) }) }
                    if (pair.size == 1) row.addView(View(this@InternalOverlayService), LinearLayout.LayoutParams(0, -1, 1f))
                    addView(row, LinearLayout.LayoutParams(-1, 0, 1f).apply { topMargin = dp(2); bottomMargin = dp(2) })
                }
            }
            addWeightedCard(body, factorCard, 3.0f, gap)
            val liveAge = CandleAgeClock.ageSeconds(System.currentTimeMillis(), activeCandlePeriodSeconds())
            val marketFilter = card("MARKET FILTER").apply {
                addFactor(this, "Status", compactFilterStatus(lastAnalysis, marketStatusLabel()))
                    .also { marketFilterViews["status"] = it }
                addFactor(this, "Candle", candleStatusText(lastAnalysis, liveAge, marketActive))
                    .also { marketFilterViews["candle"] = it }
                setOnClickListener {
                    val analysis = lastAnalysis
                    val currentPeriod = activeCandlePeriodSeconds()
                    val currentAge = CandleAgeClock.ageSeconds(System.currentTimeMillis(), currentPeriod)
                    val phoneRemaining = phoneCycleRemainingSeconds(currentPeriod)
                    val message = buildString {
                        append("Filter Sideways: ").append(if (isSidewaysFilterEnabled()) "ON" else "OFF")
                        append("\nStatus: ").append(analysis?.filterReason ?: marketStatusLabel())
                        append("\nSisa candle (jam HP): ").append(formatTimer(phoneRemaining))
                        append("\nUmur candle (jam HP): ").append("${currentAge} detik")
                        append("\nUmur candle saat SCAN: ").append(analysis?.candleAgeSeconds?.let { "${it} detik" } ?: "belum dipindai")
                        append("\nKeputusan candle: ").append(analysis?.temporaryDecision ?: "Belum dipindai")
                        if (analysis != null) {
                            append("\nATR: ").append("%.3f".format(Locale.US, analysis.atr))
                            append("\nMedian ATR: ").append("%.3f".format(Locale.US, analysis.medianAtr))
                            append("\nKemiringan EMA/ATR: ").append("%.4f".format(Locale.US, analysis.emaSlopeAtr))
                            append("\nAmbang sideways EMA/ATR: ").append("%.4f".format(Locale.US, analysis.emaFlatSlopeAtrThreshold))
                            append("\nADX: ").append(analysis.adx?.let { "%.2f".format(Locale.US, it) } ?: "—")
                            append("\nAmbang ADX sideways: ").append("%.2f".format(Locale.US, analysis.adxSidewaysThreshold))
                        }
                    }
                    showMarketFilterDetailDialog(message)
                }
            }
            addWeightedCard(body, marketFilter, 0.8f, gap)
            val captureCard = card("HASIL TANGKAPAN").apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.TOP
                minimumHeight = dp(136)
                val captureContent = LinearLayout(this@InternalOverlayService).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    captureStatusView = text(captureResultText, 10, if (captureResultText.startsWith("OK")) GREEN else MUTED).apply {
                        gravity = Gravity.CENTER_VERTICAL
                        maxLines = 6
                        minHeight = dp(90)
                        includeFontPadding = false
                    }
                    addView(captureStatusView, LinearLayout.LayoutParams(0, -1, 1f))
                    captureThumbnail = ImageView(this@InternalOverlayService).apply {
                        scaleType = ImageView.ScaleType.FIT_CENTER
                        visibility = if (captureBitmap != null && captureBitmap?.isRecycled == false) View.VISIBLE else View.GONE
                        setImageBitmap(captureBitmap?.takeUnless { it.isRecycled })
                        contentDescription = "Thumbnail hasil deteksi candle"
                        setOnClickListener { showDetectionDialog() }
                    }
                    addView(captureThumbnail, LinearLayout.LayoutParams(dp(if (compact) 48 else 62), dp(if (compact) 48 else 62)).apply { marginStart = dp(5) })
                }
                addView(captureContent, LinearLayout.LayoutParams(-1, 0, 1f))
            }
            addWeightedCard(body, captureCard, 1.0f, gap)
            val scanButton = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER
                isClickable = true
                isFocusable = true
                elevation = dp(3).toFloat()
                val buttonShape = GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
                    intArrayOf(Color.rgb(0, 151, 184), Color.rgb(0, 111, 151))).apply {
                    cornerRadius = dp(12).toFloat()
                    setStroke(dp(1), Color.rgb(55, 194, 211))
                }
                background = RippleDrawable(ColorStateList.valueOf(Color.argb(75, 255, 255, 255)), buttonShape, null)
                val scanIcon = text("◎", 19, Color.WHITE).apply {
                    gravity = Gravity.CENTER
                    includeFontPadding = false
                    typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.BOLD)
                }
                val label = text("SCAN SEKARANG", 14, Color.WHITE).apply {
                    gravity = Gravity.CENTER
                    includeFontPadding = false
                    letterSpacing = 0.06f
                    typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.BOLD)
                }
                val progress = ProgressBar(this@InternalOverlayService, null, android.R.attr.progressBarStyleSmall).apply {
                    indeterminateTintList = ColorStateList.valueOf(Color.WHITE)
                    visibility = View.GONE
                }
                addView(scanIcon)
                addView(label, LinearLayout.LayoutParams(-2, -1).apply { marginStart = dp(8) })
                addView(progress, LinearLayout.LayoutParams(dp(18), dp(18)).apply { marginStart = dp(9) })
                val scanButtonContainer = this
                setOnClickListener {
                    if (!marketActive || !hasFreshMarketRead()) {
                        lastScanDisplayState.clear()
                        captureResultText = if (lastMarketReadAt > 0L) "GAGAL: data market usang saat SCAN (pembacaan terakhir lebih dari 3 detik)" else "GAGAL: ${marketStatusLabel()}"
                        scanStartedAtIso = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ssXXX", Locale.US).format(Date())
                        lastScanStartedElapsed = SystemClock.elapsedRealtime()
                        lastScanId = scanStartedAtIso.replace(Regex("[^0-9]"), "") + "-" + lastScanStartedElapsed
                        scanBuyTime = "tidak terbaca"
                        scanExpiryTime = "tidak terbaca"
                        lastScanPrice = null
                        lastScanPriceReason = "harga tidak dibaca karena Stockity tidak aktif"
                        recordRejectedScan(captureResultText)
                        captureBitmap?.takeUnless { it.isRecycled }?.recycle(); captureBitmap = null
                        bindCaptureResult(); Log.i("BotStockityCapture", captureResultText)
                        status = captureResultText; statusTextView?.text = status
                        return@setOnClickListener
                    }
                    if (!isEnabled || scanInProgress) return@setOnClickListener
                    if (isAnalysisLocked()) {
                        val remaining = ((pendingExpiryAt - SystemClock.elapsedRealtime() + 999L) / 1000L)
                            .coerceAtLeast(0L).toInt()
                        val lockMessage = when {
                            pendingExpiryAt > SystemClock.elapsedRealtime() ->
                                "Hasil $pendingSignal masih dikunci sampai EXP selesai (${formatTimer(remaining)})."
                            pendingManualReady ->
                                "Hasil $pendingSignal belum tercatat. Buka dialog Sinyal untuk konfirmasi WIN/LOSS/BATAL."
                            else ->
                                "Hasil $pendingSignal masih dikunci. Timer EXP tidak terbaca; konfirmasi EXP selesai melalui dialog sinyal."
                        }
                        android.widget.Toast.makeText(this@InternalOverlayService, lockMessage, android.widget.Toast.LENGTH_SHORT).show()
                        return@setOnClickListener
                    }
                    // Freeze market/payout validation at the instant the user presses SCAN.
                    // The capture and analysis may take longer than the live-read freshness window.
                    val scanMarketName = market.trim()
                    val scanPayoutValue = payout.trim()
                    // Terima semua market yang berhasil dibaca dari Stockity.
                    val scanMarketValidAtStart = marketActive &&
                        hasFreshMarketRead() &&
                        scanMarketName.isNotBlank() &&
                        normalizedPayout(scanPayoutValue) != null
                    val scanStartedAt = SystemClock.elapsedRealtime()
                    lastScanDisplayState.clear()
                    lastScanStartedElapsed = scanStartedAt
                    scanBuyTime = formatTimer(phoneCycleRemainingSeconds(lastScanCandlePeriodSeconds))
                    scanExpiryTime = "01:00"
                    lastScanCandlePeriodSeconds = activeCandlePeriodSeconds()
                    lastPhoneClockAtScanMillis = System.currentTimeMillis()
                    lastTemporaryAgeAtScan = CandleAgeClock.ageSeconds(lastPhoneClockAtScanMillis!!, lastScanCandlePeriodSeconds)
                    scanStartedAtIso = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ssXXX", Locale.US).format(Date(lastPhoneClockAtScanMillis!!))
                    lastScanId = scanStartedAtIso.replace(Regex("[^0-9]"), "") + "-" + SystemClock.elapsedRealtime()
                    val priceFresh = latestPriceReadAt > 0L && SystemClock.elapsedRealtime() - latestPriceReadAt <= 3000L
                    lastScanPriceText = if (priceFresh) latestPriceText else ""
                    lastScanPrice = lastScanPriceText.takeIf { it.isNotBlank() }?.let(::parsePriceValue)
                    lastScanPriceReason = when {
                        !priceFresh -> "harga sumbu kanan tidak terbaca pada saat SCAN: $latestPriceReason"
                        latestPriceText.isBlank() -> "harga sumbu kanan tidak terbaca: $latestPriceReason"
                        lastScanPrice == null -> "teks harga sumbu kanan tidak dapat diparse: $latestPriceText"
                        else -> "terbaca dari node aksesibilitas sumbu kanan: $lastScanPriceText"
                    }
                    stopScanButtonPulse()
                    isEnabled = false; scanInProgress = true; label.text = "MEMINDAI..."; progress.visibility = View.VISIBLE
                    val target = panel
                    if (target == null) {
                        captureResultText = "GAGAL: panel internal tidak tersedia"; captureBitmap = null
                        recordRejectedScan(captureResultText)
                        bindCaptureResult(); Log.i("BotStockityCapture", captureResultText)
                        finishScanUi(this, label, progress, captureResultText); return@setOnClickListener
                    }
                    // PixelCopy menangkap Window Activity yang memuat WebView, bukan display penuh.
                    // Window overlay panel mini berada terpisah sehingga tidak masuk ke bitmap.
                    val useWindowCapture = true
                    val hiddenAt = SystemClock.elapsedRealtime()
                    var hiddenMsAtReattach = 0L
                    var capturedWebViewHeight = 0
                    val completed = AtomicBoolean(false)
                    val panelRestored = AtomicBoolean(true)
                    lateinit var timeout: Runnable
                    lateinit var processingTimeout: Runnable
                    fun restorePanel() {
                        // Tidak perlu menyembunyikan panel: PixelCopy mengambil Window Activity WebView saja.
                    }
                    fun finishCapture(bitmap: Bitmap?, failure: String?, captureMs: Long) {
                        if (!completed.compareAndSet(false, true)) {
                            bitmap?.takeUnless { it.isRecycled }?.recycle()
                            return
                        }
                        handler.removeCallbacks(timeout)
                        handler.removeCallbacks(processingTimeout)
                        restorePanel()
                        val hiddenMs = if (useWindowCapture) 0L else if (hiddenMsAtReattach >= 0L) hiddenMsAtReattach else SystemClock.elapsedRealtime() - hiddenAt
                        var factorMs = 0L
                        var resultBitmap = bitmap?.takeUnless { it.isRecycled }
                        var reason = failure
                        var candleLine = ""
                        var detectionMs = 0L
                        var detectionValidation = "validasi candle tidak tersedia"
                        var capturedWidth = 0
                        var capturedHeight = 0
                        if (resultBitmap != null) {
                            reason = validateCaptureBitmap(resultBitmap)
                            if (reason == null) {
                                val original = resultBitmap
                                capturedWidth = original.width
                                capturedHeight = original.height
                                lastBitmapWidth = original.width
                                lastBitmapHeight = original.height
                                if (captureSavingEnabled()) {
                                    val saved = saveCaptureToGallery(original)
                                    if (saved.first == null) lastCaptureFile = "Galeri gagal: ${saved.second ?: "tidak diketahui"}"
                                    else lastCaptureFile = "Pictures/BotStockity/${saved.first!!}"
                                } else {
                                    lastCaptureFile = "Tidak disimpan (pengaturan OFF)"
                                }

                                // Tahap 4 hanya mendeteksi bentuk/warna candle dari bitmap hasil SCAN.
                                val detectionStartedAt = SystemClock.elapsedRealtime()
                                // Canvas chart WebView dilaporkan sebagai rasio viewport oleh DOM reader.
                                // Jika tersedia, potong area grafik dari bitmap WebView; fallback tetap
                                // memakai kalibrasi proporsional CandleDetector yang sudah ada.
                                val chartCrop = cropInternalChart(original, capturedWebViewHeight)
                                val detectionSource = chartCrop ?: original
                                val detection = if (chartCrop != null) {
                                    CandleDetector.detect(
                                        detectionSource, scanBuyTime, 0,
                                        detectionSource.height - 1, "proporsi",
                                        lastScanCandlePeriodSeconds, lastTemporaryAgeAtScan, true
                                    )
                                } else {
                                    CandleDetector.detect(
                                        original, scanBuyTime, null, null, "proporsi",
                                        lastScanCandlePeriodSeconds, lastTemporaryAgeAtScan, true
                                    )
                                }
                                chartCrop?.takeUnless { it.isRecycled }?.recycle()
                                lastChartTop = detection.chartTop
                                lastChartBottom = detection.chartBottom
                                lastBoundaryOriginalTop = detection.originalChartTop
                                lastBoundaryOriginalBottom = detection.originalChartBottom
                                lastBoundsExpanded = detection.boundsExpanded
                                lastChartBoundsSource = detection.chartBoundsSource
                                lastDetectedCandles = detection.candles.toList()
                                lastTimerReadableAtScan = detection.timerReadable
                                lastBuyTimerArgument = scanBuyTime
                                lastExpiryTimerArgument = scanExpiryTime
                                lastFactorCandleIndices = detection.candles.mapIndexedNotNull { index, candle -> index.takeUnless { candle.clippedTop || candle.clippedBottom } }
                                val factorCandles = lastFactorCandleIndices.map { detection.candles[it] }
                                detectionMs = SystemClock.elapsedRealtime() - detectionStartedAt
                                candleLine = detection.summary()
                                detectionValidation = detection.validationLog()
                                Log.i("InternalCandleFilter", "INTERNAL filtered candle count=${detection.candles.size}; source=${detection.chartBoundsSource}; ${detection.validationLog()}")
                                val factorStartedAt = SystemClock.elapsedRealtime()
                                val candleAgePrefs = getSharedPreferences("internal_panel_signal_validity_settings", MODE_PRIVATE)
                                val scanTimeframeKey = if (lastScanCandlePeriodSeconds == 300) "m5" else "m1"
                                val candleAgeLimit = if (candleAgePrefs.getBoolean("candle_age_enabled_$scanTimeframeKey", true))
                                    candleAgePrefs.getInt("candle_age_seconds_$scanTimeframeKey", 45).coerceIn(1, if (lastScanCandlePeriodSeconds == 300) 299 else 59) else 0
                                lastAnalysis = MarketAnalysis.evaluate(
                                    factorCandles, detection.timerReadable, scanBuyTime,
                                    MarketAnalysis.Config(temporaryMinAgeSeconds = candleAgeLimit, candlePeriodSeconds = lastScanCandlePeriodSeconds, phoneCandleAgeSeconds = lastTemporaryAgeAtScan, sidewaysFilterEnabled = isSidewaysFilterEnabled())
                                )
                                val stage5b = Stage5BAnalysis.evaluate(factorCandles, lastAnalysis!!.atr,
                                    lastAnalysis!!.temporaryDecision.contains("ikut"))
                                lastAnalysis = lastAnalysis!!.copy(priceAction = stage5b.priceAction, supportResistance = stage5b.supportResistance)
                                lastStage5BDiagnostics = stage5b.diagnostics
                                val stage5cCandlestick = Stage5CAnalysis.candlestick(factorCandles, lastAnalysis!!.candleAgeSeconds, candleAgeLimit)
                                val stage5cBollinger = Stage5CAnalysis.bollingerEma(factorCandles, lastAnalysis!!.candleAgeSeconds, candleAgeLimit)
                                updateStage5CTile("Candlestick", stage5cCandlestick)
                                updateStage5CTile("Bollinger + EMA", stage5cBollinger)
                                lastStage5CDiagnostics = mapOf("candlestick" to stage5cCandlestick.diagnostics, "bollingerEma" to stage5cBollinger.diagnostics)
                                factorDetails["Candlestick"] = stage5cCandlestick.detail
                                factorDetails["Bollinger + EMA"] = stage5cBollinger.detail
                                val indicatorCandles = factorCandles.filterIndexed { index, candle ->
                                    !(candle.temporary && index == factorCandles.lastIndex) ||
                                        lastAnalysis!!.temporaryDecision.contains("ikut")
                                }
                                val optionalReadings = OptionalFactorAnalysis.evaluate(indicatorCandles)
                                lastOptionalFactorReadings.clear()
                                lastOptionalFactorReadings.putAll(optionalReadings)
                                optionalReadings.forEach { (name, reading) ->
                                    factorDetails[name] = reading.detail
                                    factorValueViews[name]?.text = "BUY ${reading.buy} | SELL ${reading.sell}"
                                    factorLabelViews[name]?.text = reading.label
                                    factorLabelViews[name]?.setTextColor(directionColor(reading.label, reading.strength))
                                    factorProgressViews[name]?.setSplit(reading.buy.toFloat(), reading.sell.toFloat())
                                }
                                val allStrengths = linkedMapOf(
                                    "Trend" to (lastAnalysis!!.trend?.strength ?: 0.0),
                                    "Price Action" to stage5b.priceAction.strength,
                                    "Support / Resistance" to stage5b.supportResistance.strength,
                                    "Momentum" to (lastAnalysis!!.momentum?.strength ?: 0.0),
                                    "Candlestick" to stage5cCandlestick.strength,
                                    "Bollinger + EMA" to stage5cBollinger.strength
                                )
                                optionalReadings.forEach { (name, reading) -> allStrengths[name] = reading.strength }
                                val activeFactors = selectedFactorNames()
                                val stage6Strengths = defaultFactorNames.map { allStrengths[it] ?: 0.0 }
                                lastStage6Result = Stage6Engine.evaluateSelected(allStrengths, activeFactors,
                                    lastAnalysis!!.filterPassed, parseTimerSeconds(scanBuyTime),
                                    minimumSignalDifferencePoints(), if (isMinimumBuyTimeEnabled()) minimumBuyTimeSeconds() else 0)
                                // Payout selalu mengikuti nilai terbaru yang terbaca saat SCAN.
                                // Simpan nilai valid sebagai acuan terkini; perubahan payout normal
                                // tidak boleh memaksa sinyal WAIT hanya karena acuan lama berbeda.
                                val currentPayoutNumber = normalizedPayout(scanPayoutValue)
                                if (scanMarketValidAtStart && currentPayoutNumber != null) {
                                    payoutReferencePrefs.edit()
                                        .putString("reference:$scanMarketName", scanPayoutValue)
                                        .commit()
                                }
                                if (!scanMarketValidAtStart || currentPayoutNumber == null) {
                                    lastStage6Result = lastStage6Result!!.copy(
                                        signal = "WAIT", waitReason = "market/payout tidak valid saat SCAN"
                                    )
                                }
                                playSignalAlert(lastStage6Result!!.signal)
                                updateSignalViews()
                                recordSignalScan(stage6Strengths, lastStage6Result!!)
                                factorMs = SystemClock.elapsedRealtime() - factorStartedAt
                                totalFilterScans++
                                filterScanCounts[lastAnalysis!!.filterReason] = (filterScanCounts[lastAnalysis!!.filterReason] ?: 0) + 1
                                applyStage5A(lastAnalysis!!)
                                if (detection.candles.size < 25) {
                                    val count = Regex("Candle\\s+(\\d+)").find(detection.error.orEmpty())
                                        ?.groupValues?.getOrNull(1)?.toIntOrNull() ?: detection.candles.size
                                    val shortage = "Candle $count/25, perkecil chart (-)"
                                    listOf("Trend", "Momentum", "Price Action", "Support / Resistance", "Candlestick", "Bollinger + EMA").forEach { name ->
                                        factorValueViews[name]?.text = shortage
                                        factorLabelViews[name]?.text = shortage
                                        factorLabelViews[name]?.setTextColor(MUTED)
                                        factorProgressViews[name]?.setSplit(0f, 0f)
                                        factorDetails[name] = shortage
                                    }
                                    marketFilterViews["status"]?.text = "WAIT: data kurang"
                                    marketFilterViews["candle"]?.text = shortage
                                }
                                totalFactorScans++
                                listOf("Trend" to lastAnalysis!!.trend, "Momentum" to lastAnalysis!!.momentum,
                                    "Price Action" to lastAnalysis!!.priceAction, "Support / Resistance" to lastAnalysis!!.supportResistance)
                                    .forEach { (name, reading) ->
                                        if (reading != null) {
                                            factorScanCounts[name] = (factorScanCounts[name] ?: 0) + 1
                                            if (reading.strength == 0.0) factorZeroCounts[name] = (factorZeroCounts[name] ?: 0) + 1
                                        }
                                    }
                                listOf("Candlestick" to stage5cCandlestick.strength, "Bollinger + EMA" to stage5cBollinger.strength).forEach { (name, strength) ->
                                    factorScanCounts[name] = (factorScanCounts[name] ?: 0) + 1
                                    if (strength == 0.0) factorZeroCounts[name] = (factorZeroCounts[name] ?: 0) + 1
                                }
                                saveCumulativeStats()
                                Log.i("BotStockityStage5C", "netralPerScan=" + listOf("Trend" to (lastAnalysis!!.trend?.strength ?: 0.0), "Momentum" to (lastAnalysis!!.momentum?.strength ?: 0.0), "Price Action" to (lastAnalysis!!.priceAction?.strength ?: 0.0), "Support / Resistance" to (lastAnalysis!!.supportResistance?.strength ?: 0.0), "Candlestick" to stage5cCandlestick.strength, "Bollinger + EMA" to stage5cBollinger.strength).joinToString(";") { it.first + ":" + if (it.second == 0.0) "100%" else "0%" } + " | kumulatif=" + factorNeutralStats())
                                Log.i("BotStockityStage5B", stage5ALog(lastAnalysis!!, detection.candles.size) + ", netral=" +
                                    listOf("Trend" to lastAnalysis!!.trend, "Momentum" to lastAnalysis!!.momentum,
                                        "PriceAction" to lastAnalysis!!.priceAction, "SupportResistance" to lastAnalysis!!.supportResistance)
                                        .joinToString(";") { (n, v) -> "$n:${v?.strength?.let { kotlin.math.abs(it) < 0.05 } ?: true}" })
                                Log.i("BotStockityCandleValidation", detectionValidation)
                                if (detection.annotated != null) {
                                    val annotated = detection.annotated
                                    detectionBitmap?.takeUnless { it.isRecycled }?.recycle()
                                    detectionBitmap = annotated.copy(Bitmap.Config.ARGB_8888, false)
                                    if (captureSavingEnabled()) {
                                        val evidenceSaved = saveDetectionToGallery(annotated)
                                        detectionFile = if (evidenceSaved.first != null) {
                                            "Pictures/BotStockity/${evidenceSaved.first}"
                                        } else {
                                            "Gagal simpan bukti: ${evidenceSaved.second ?: "tidak diketahui"}"
                                        }
                                    } else {
                                        detectionFile = "Tidak disimpan (pengaturan OFF)"
                                    }
                                    resultBitmap = annotated
                                    original.recycle()
                                } else {
                                    detectionBitmap?.takeUnless { it.isRecycled }?.recycle()
                                    detectionBitmap = null
                                    detectionFile = "Bukti tidak dibuat: ${detection.error ?: "deteksi gagal"}"
                                }
                            }
                        }
                        val resultText = if (resultBitmap != null && reason == null) {
                            "OK • ${capturedWidth}x${capturedHeight} • ${captureMs} ms" +
                                if (candleLine.isNotBlank()) "\n$candleLine" else ""
                        } else {
                            resultBitmap?.takeUnless { it.isRecycled }?.recycle()
                            resultBitmap = null
                            "GAGAL: ${reason ?: "hasil tangkapan tidak tersedia"}"
                        }
                        captureBitmap?.takeUnless { it.isRecycled }?.recycle()
                        captureBitmap = resultBitmap?.let { source ->
                            Bitmap.createScaledBitmap(source, dp(62), (dp(62) * source.height / source.width).coerceAtLeast(1), true)
                                .also { if (it !== source) source.recycle() }
                        }
                        captureResultText = resultText
                        if (resultBitmap == null || reason != null) recordRejectedScan(reason ?: "hasil tangkapan tidak tersedia")
                        val displayStartedAt = SystemClock.elapsedRealtime()
                        progress.visibility = View.GONE; label.text = "SCAN SEKARANG"; isEnabled = true; scanInProgress = false
                        startScanButtonPulse(scanButtonContainer)
                        lastScanDebug = "Tahap: tangkap API=${captureMs} ms • deteksi=${detectionMs} ms • hitung faktor=${factorMs} ms • tampil UI=diukur saat render\n" +
                            "Total SCAN (tombol sampai semua faktor tampil): menghitung…\n" +
                            "File tangkapan: $lastCaptureFile\nFile bukti: $detectionFile\nFilter tertahan kumulatif: ${filterScanStats()}\nStrength tepat 0 kumulatif: ${factorNeutralStats()}\n$detectionValidation"
                        bindCaptureResult()
                        saveLastScanDisplay()
                        val displayMs = SystemClock.elapsedRealtime() - displayStartedAt
                        val totalMs = SystemClock.elapsedRealtime() - scanStartedAt
                        lastScanDebug = "Tahap: tangkap API=${captureMs} ms • deteksi=${detectionMs} ms • hitung faktor=${factorMs} ms • tampil UI=${displayMs} ms\n" +
                            "Total SCAN (tombol sampai semua faktor tampil): ${totalMs} ms\n" +
                            "File tangkapan: $lastCaptureFile\nFile bukti: $detectionFile\nFilter tertahan kumulatif: ${filterScanStats()}\nStrength tepat 0 kumulatif: ${factorNeutralStats()}\n$detectionValidation"
                        bindCaptureResult()
                        Log.i("BotStockityCapture", resultText)
                        Log.i("BotStockityScanTiming", lastScanDebug)
                    }
                    timeout = Runnable {
                        finishCapture(null, "PixelCopy tidak memberi hasil dalam 8 detik", SystemClock.elapsedRealtime() - scanStartedAt)
                    }
                    processingTimeout = Runnable {
                        finishCapture(null, "Pemrosesan bitmap internal melewati batas waktu", SystemClock.elapsedRealtime() - scanStartedAt)
                    }
                    handler.postDelayed(timeout, 8000L)
                    try {
                        InternalWebViewCapture.request { frame, failure ->
                            handler.post {
                                if (frame != null) {
                                    capturedWebViewHeight = frame.webViewHeight
                                    handler.removeCallbacks(timeout)
                                    handler.postDelayed(processingTimeout, 12000L)
                                    finishCapture(frame.bitmap, null, frame.elapsedMs)
                                } else {
                                    finishCapture(
                                        null,
                                        failure ?: "PixelCopy WebView gagal",
                                        SystemClock.elapsedRealtime() - scanStartedAt
                                    )
                                }
                            }
                        }
                    } catch (e: Exception) {
                        handler.post {
                            finishCapture(null, "pemanggilan PixelCopy gagal: ${e.message ?: e.javaClass.simpleName}", SystemClock.elapsedRealtime() - scanStartedAt)
                        }
                    }
                }
            }
            root.addView(body, LinearLayout.LayoutParams(-1, 0, 1f))
            root.post { runLayoutAudit(root) }
            scanButtonView = scanButton
            root.addView(scanButton, LinearLayout.LayoutParams(-1, dp(if (compact) 42 else 46)).apply { topMargin = dp(3) })
            startScanButtonPulse(scanButton)
        } else {
            // Fixed-height mini panel; keep existing data fields and update callbacks.
            root.background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(Color.rgb(23, 39, 59), Color.rgb(11, 20, 34))).apply {
                cornerRadius = dp(14).toFloat()
                setStroke(dp(1), Color.rgb(48, 91, 119))
            }
            root.setPadding(dp(11), dp(4), dp(11), dp(4))
            val infoRow = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            val compactMarketText = if (marketActive) {
                "$market  •  PAYOUT $payout  •  ${marketStatusLabel()}"
            } else {
                "Stockity tidak aktif  •  PAYOUT --  •  Menunggu pembacaan"
            }
            compactInfoTextView = text(compactMarketText, 10, Color.rgb(185, 202, 220)).apply {
                maxLines = 1
                ellipsize = null
                includeFontPadding = false
                gravity = Gravity.CENTER_VERTICAL
                letterSpacing = 0.005f
                typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
                setPadding(0, 0, dp(2), 0)
                if (Build.VERSION.SDK_INT >= 26) {
                    setAutoSizeTextTypeUniformWithConfiguration(7, 10, 1, android.util.TypedValue.COMPLEX_UNIT_SP)
                }
            }
            infoRow.addView(compactInfoTextView, LinearLayout.LayoutParams(0, dp(24), 1f))
            compactCountdownTextView = text(compactCountdownLabel(), 9, CYAN).apply {
                maxLines = 1
                includeFontPadding = false
                gravity = Gravity.END or Gravity.CENTER_VERTICAL
                textAlignment = View.TEXT_ALIGNMENT_VIEW_END
                minWidth = dp(38)
                typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.BOLD)
                setPadding(dp(3), 0, 0, 0)
                contentDescription = if (text == "OFF")
                    "AUTO SCAN OFF; tombol SCAN manual tetap dapat digunakan"
                else "Countdown AUTO SCAN"
            }
            infoRow.addView(compactCountdownTextView, LinearLayout.LayoutParams(-2, dp(24)))
            root.addView(infoRow, LinearLayout.LayoutParams(-1, dp(24)))
            compactSignalTextView = text("WAIT", 11, Color.rgb(242, 201, 76)).apply {
                gravity = Gravity.START or Gravity.CENTER_VERTICAL
                includeFontPadding = false
                typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.BOLD)
                maxLines = 1
                ellipsize = null
                setPadding(0, 0, 0, 0)
                if (Build.VERSION.SDK_INT >= 26) {
                    setAutoSizeTextTypeUniformWithConfiguration(8, 11, 1, android.util.TypedValue.COMPLEX_UNIT_SP)
                }
            }
            root.addView(compactSignalTextView, LinearLayout.LayoutParams(-1, dp(24)))
            root.isClickable = true
            var downX = 0f
            var downY = 0f
            var startX = 0
            var startY = 0
            var moved = false
            root.setOnTouchListener { view, event ->
                val lp = view.layoutParams as WindowManager.LayoutParams
                when (event.action) {
                    android.view.MotionEvent.ACTION_DOWN -> {
                        downX = event.rawX; downY = event.rawY
                        startX = lp.x; startY = lp.y; moved = false
                        true
                    }
                    android.view.MotionEvent.ACTION_MOVE -> {
                        val dx = (event.rawX - downX).toInt()
                        val dy = (event.rawY - downY).toInt()
                        if (kotlin.math.abs(dx) + kotlin.math.abs(dy) > dp(4)) moved = true
                        if (moved) {
                            lp.gravity = Gravity.TOP or Gravity.START
                            lp.x = (startX + dx).coerceIn(0, (resources.displayMetrics.widthPixels - view.width).coerceAtLeast(0))
                            lp.y = (startY + dy).coerceAtLeast(0)
                            wm.updateViewLayout(view, lp)
                        }
                        true
                    }
                    android.view.MotionEvent.ACTION_UP -> {
                        if (moved) getSharedPreferences("internal_panel_floating_bar", MODE_PRIVATE).edit().putInt("x", lp.x).putInt("y", lp.y).apply()
                        else expandPanel()
                        true
                    }
                    else -> true
                }
            }
        }

        // Keep the existing SCAN action attached to the mini-panel window while
        // collapsed. A detached View must not be used as an automatic click target:
        // attach it invisibly at 1x1 so its existing handler remains lifecycle-safe.
        if (!expanded) {
            scanButtonView?.let { action ->
                (action.parent as? android.view.ViewGroup)?.removeView(action)
                action.visibility = View.INVISIBLE
                action.isEnabled = true
                root.addView(action, LinearLayout.LayoutParams(1, 1))
            }
        }

        panel = root
        val prefs = getSharedPreferences("internal_panel_floating_bar", MODE_PRIVATE)
        // One-time migration: widen the mini panel to the left edge so it covers
        // the dollar/account shortcut area, while preserving future drag positions.
        if (!prefs.getBoolean("mini_panel_full_width_migrated_v287", false)) {
            prefs.edit()
                .putInt("x", 0)
                .putBoolean("mini_panel_full_width_migrated_v287", true)
                .apply()
        }
        // Match the requested default inset from the left edge (about 12 px on
        // the reference device). Only migrate the old edge-aligned default;
        // keep any position the user has manually dragged and saved.
        if (!prefs.getBoolean("mini_panel_default_inset_migrated_v292", false)) {
            prefs.edit()
                .putInt("x", if (prefs.getInt("x", 0) == 0) dp(7) else prefs.getInt("x", 0))
                .putBoolean("mini_panel_default_inset_migrated_v292", true)
                .apply()
        }
        // Reserve the Stockity wallet shortcut zone (~100dp) plus a 4dp safety margin.
        val compactWidth = (resources.displayMetrics.widthPixels - dp(104)).coerceAtLeast(dp(120))
        val compactX = prefs.getInt("x", dp(7)).coerceIn(0, (resources.displayMetrics.widthPixels - compactWidth).coerceAtLeast(0))
        val params = WindowManager.LayoutParams(
            if (expanded) WindowManager.LayoutParams.MATCH_PARENT else compactWidth,
            if (expanded) WindowManager.LayoutParams.MATCH_PARENT else dp(60),
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = if (expanded) 0 else compactX
            y = if (expanded) 0 else prefs.getInt("y", dp(36))
        }
        panelLayoutParams = params
        if (hostVisible) {
            wm.addView(root, params)
            panelAttached = true
        } else {
            panelAttached = false
        }
        if (!expanded) root.post { alignMiniPanelToChartLine() }
        restoreLastScanDisplay()
    }

    private fun alignMiniPanelToChartLine() {
        val root = panel ?: return
        val chartLineY = nodeChartTopScreen
        val screenHeight = resources.displayMetrics.heightPixels
        if (expanded || chartLineY <= 0 || chartLineY > screenHeight ||
            !root.isAttachedToWindow || root.height <= 0
        ) return

        val params = root.layoutParams as? WindowManager.LayoutParams ?: return
        // Align the panel's lower edge with the chart's upper horizontal boundary.
        params.gravity = Gravity.TOP or Gravity.START
        params.y = (chartLineY - root.height).coerceAtLeast(0)
        try {
            wm.updateViewLayout(root, params)
        } catch (e: Exception) {
            Log.w("InternalMiniPanel", "Gagal menyelaraskan panel ke garis chart Stockity", e)
        }
    }

    private fun installVersionDebugGesture(versionView: TextView, root: View) {
        val touchSlop = android.view.ViewConfiguration.get(this).scaledTouchSlop
        var downX = 0f
        var downY = 0f
        var longPressTriggered = false
        val longPressAction = Runnable {
            longPressTriggered = true
            versionView.isPressed = false
            versionView.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
            showDebugScanDialog(root)
        }

        versionView.setOnTouchListener { view, event ->
            when (event.actionMasked) {
                android.view.MotionEvent.ACTION_DOWN -> {
                    downX = event.x
                    downY = event.y
                    longPressTriggered = false
                    view.isPressed = true
                    view.removeCallbacks(longPressAction)
                    view.postDelayed(
                        longPressAction,
                        android.view.ViewConfiguration.getLongPressTimeout().toLong()
                    )
                    true
                }
                android.view.MotionEvent.ACTION_MOVE -> {
                    if (kotlin.math.abs(event.x - downX) > touchSlop ||
                        kotlin.math.abs(event.y - downY) > touchSlop
                    ) {
                        view.removeCallbacks(longPressAction)
                        view.isPressed = false
                    }
                    true
                }
                android.view.MotionEvent.ACTION_UP,
                android.view.MotionEvent.ACTION_CANCEL -> {
                    view.removeCallbacks(longPressAction)
                    view.isPressed = false
                    true
                }
                else -> true
            }
        }
    }

    private fun showDebugScanDialog(root: View) {
        val metrics = resources.displayMetrics
        val density = metrics.density
        val available = root.height
        val contentHeight = if (expanded && root is LinearLayout && root.childCount > 1) {
            (root.getChildAt(1) as? View)?.height ?: 0
        } else 0

        val panelColor = Color.rgb(22, 34, 52)
        val panelStroke = Color.rgb(48, 70, 94)
        val textPrimary = Color.rgb(235, 242, 250)
        val textMuted = Color.rgb(155, 172, 193)
        val cyan = Color.rgb(47, 205, 220)
        val green = Color.rgb(48, 211, 151)
        val red = Color.rgb(255, 101, 117)
        val amber = Color.rgb(255, 190, 92)

        fun label(value: String, size: Float, color: Int, bold: Boolean = false) =
            TextView(this).apply {
                text = value
                textSize = size
                setTextColor(color)
                if (bold) typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.BOLD)
                includeFontPadding = false
            }

        fun card(): LinearLayout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(13), dp(14), dp(13))
            background = GradientDrawable().apply {
                setColor(panelColor)
                cornerRadius = dp(14).toFloat()
                setStroke(dp(1), panelStroke)
            }
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10) }
        }

        fun addHeading(parent: LinearLayout, title: String, subtitle: String? = null) {
            parent.addView(label(title, 12f, cyan, true))
            if (subtitle != null) parent.addView(label(subtitle, 10f, textMuted).apply {
                setPadding(0, dp(4), 0, 0)
            })
        }

        fun addMetric(parent: LinearLayout, title: String, value: String, color: Int) {
            val tile = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(10), dp(9), dp(8), dp(9))
                background = GradientDrawable().apply {
                    setColor(Color.rgb(29, 46, 68))
                    cornerRadius = dp(10).toFloat()
                }
                addView(label(value, 19f, color, true))
                addView(label(title, 9f, textMuted, true).apply { setPadding(0, dp(4), 0, 0) })
            }
            parent.addView(tile, LinearLayout.LayoutParams(0, -2, 1f))
        }

        val scrollContent = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(8), dp(18), dp(8))
        }

        val statusCard = card()
        addHeading(statusCard, "STATUS SCAN", "Ringkasan aktivitas terakhir")

        fun addDebugMetricRow(parent: LinearLayout, metrics: List<Triple<String, String, Int>>) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                setPadding(0, dp(9), 0, 0)
            }
            metrics.forEachIndexed { index, metric ->
                val tile = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding(dp(9), dp(9), dp(7), dp(9))
                    background = GradientDrawable().apply {
                        setColor(Color.rgb(29, 46, 68))
                        cornerRadius = dp(9).toFloat()
                    }
                    addView(label(metric.second, 16f, metric.third, true))
                    addView(label(metric.first, 9f, textMuted, true).apply {
                        setPadding(0, dp(4), 0, 0)
                    })
                }
                row.addView(tile, LinearLayout.LayoutParams(0, -2, 1f).apply {
                    if (index < metrics.lastIndex) marginEnd = dp(6)
                })
            }
            parent.addView(row)
        }
        fun addDebugInfoCard(parent: LinearLayout, heading: String, value: String, valueColor: Int = textPrimary) {
            val tile = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(10), dp(9), dp(10), dp(9))
                background = GradientDrawable().apply {
                    setColor(Color.rgb(29, 46, 68))
                    cornerRadius = dp(9).toFloat()
                }
                addView(label(heading, 9f, cyan, true))
                addView(label(value.ifBlank { "Belum tersedia" }, 10f, valueColor).apply {
                    setPadding(0, dp(5), 0, 0)
                    setLineSpacing(dp(3).toFloat(), 1f)
                })
            }
            parent.addView(tile, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })
        }

        val debugLines = lastScanDebug.lineSequence().toList()
        val timingLine = debugLines.firstOrNull { it.startsWith("Tahap:") }.orEmpty()
        fun timingValue(key: String): String {
            val match = Regex("$key=([^•]+)").find(timingLine)
            return match?.groupValues?.getOrNull(1)?.trim()?.removeSuffix(" ms")?.plus(" ms") ?: "—"
        }
        val totalLine = debugLines.firstOrNull { it.startsWith("Total SCAN") }.orEmpty()
        val totalValue = totalLine.substringAfter(": ", "—").trim()
        addDebugMetricRow(statusCard, listOf(
            Triple("TANGKAP API", timingValue("tangkap API"), cyan),
            Triple("DETEKSI", timingValue("deteksi"), cyan)
        ))
        addDebugMetricRow(statusCard, listOf(
            Triple("HITUNG FAKTOR", timingValue("hitung faktor"), green),
            Triple("TAMPIL UI", timingValue("tampil UI"), green),
            Triple("TOTAL SCAN", totalValue, amber)
        ))
        val filterLine = debugLines.firstOrNull { it.startsWith("Filter tertahan kumulatif:") }.orEmpty()
        val factorLine = debugLines.firstOrNull { it.startsWith("Strength tepat 0 kumulatif:") }.orEmpty()
        val candleLine = debugLines.firstOrNull { it.startsWith("validasi candle:") }.orEmpty()
        fun addDebugGrid(title: String, values: List<String>, valueColor: Int = textPrimary) {
            val section = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(0, dp(10), 0, 0)
                addView(label(title, 10f, cyan, true))
            }
            values.filter { it.isNotBlank() }.chunked(2).forEach { pair ->
                val row = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    setPadding(0, dp(6), 0, 0)
                }
                pair.forEachIndexed { index, value ->
                    val tile = LinearLayout(this).apply {
                        orientation = LinearLayout.VERTICAL
                        setPadding(dp(9), dp(8), dp(7), dp(8))
                        background = GradientDrawable().apply {
                            setColor(Color.rgb(29, 46, 68))
                            cornerRadius = dp(8).toFloat()
                        }
                        addView(label(value.trim(), 10f, valueColor).apply {
                            setLineSpacing(dp(2).toFloat(), 1f)
                        })
                    }
                    row.addView(tile, LinearLayout.LayoutParams(0, -2, 1f).apply {
                        if (index < pair.lastIndex) marginEnd = dp(6)
                    })
                }
                if (pair.size == 1) row.addView(View(this).apply { visibility = View.INVISIBLE },
                    LinearLayout.LayoutParams(0, dp(1), 1f).apply { marginStart = dp(6) })
                section.addView(row)
            }
            statusCard.addView(section)
        }
        addDebugGrid("FILTER TERTAHAN • KUMULATIF",
            filterLine.substringAfter(": ", "").split(", "))
        addDebugGrid("STRENGTH FAKTOR • KUMULATIF",
            factorLine.substringAfter(": ", "").replace(" | ", ", ").split(", "))
        addDebugGrid("VALIDASI CANDLE",
            candleLine.substringAfter(": ", "").split(", "))
        val capturePath = debugLines.firstOrNull { it.startsWith("File tangkapan:") }
            ?.substringAfter(": ").orEmpty().ifBlank { lastCaptureFile }
        val evidencePath = debugLines.firstOrNull { it.startsWith("File bukti:") }
            ?.substringAfter(": ").orEmpty()
        addDebugInfoCard(statusCard, "FILE TANGKAPAN", capturePath, textMuted)
        addDebugInfoCard(statusCard, "FILE BUKTI DETEKSI", evidencePath, textMuted)
        scrollContent.addView(statusCard)

        val deviceCard = card()
        addHeading(deviceCard, "INFORMASI PERANGKAT", "Dimensi layar dan ruang panel")
        val deviceRows = listOf(
            "Resolusi layar" to "${metrics.widthPixels} × ${metrics.heightPixels} px",
            "Density" to "%.2f".format(Locale.US, density),
            "Tinggi tersedia" to "$available px  •  ${(available / density).toInt()} dp",
            "Tinggi konten" to "$contentHeight px  •  ${(contentHeight / density).toInt()} dp"
        )
        deviceRows.forEachIndexed { index, pair ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, dp(8), 0, dp(8))
                addView(label(pair.first, 11f, textMuted), LinearLayout.LayoutParams(0, -2, 1f))
                addView(label(pair.second, 11f, textPrimary, true))
            }
            deviceCard.addView(row)
            if (index < deviceRows.lastIndex) deviceCard.addView(View(this).apply {
                setBackgroundColor(Color.rgb(43, 59, 78))
            }, LinearLayout.LayoutParams(-1, dp(1)))
        }
        scrollContent.addView(deviceCard)

        val auditLines = layoutAuditSummary.lineSequence().toList()
        val auditSummary = auditLines.firstOrNull().orEmpty()
        val factorFindings = auditLines.filter { it.startsWith("factor_tile:") }
        val signalFindings = auditLines.filter { it.startsWith("signal_cell:") }
        val failures = (factorFindings + signalFindings).count { it.endsWith("GAGAL") }
        val auditCard = card()
        addHeading(auditCard, "HASIL AUDIT LAYOUT", "Pemeriksaan keterbacaan elemen tampilan")
        if (auditSummary.isNotBlank()) {
            auditCard.addView(label(auditSummary, 11f, textPrimary).apply {
                setPadding(0, dp(8), 0, dp(10))
            })
        }
        val metricRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
        }
        addMetric(metricRow, "FAKTOR", "${factorFindings.size}/6", if (factorFindings.size >= 6) green else amber)
        addMetric(metricRow, "SEL SINYAL", "${signalFindings.size}/6", if (signalFindings.size >= 6) green else amber)
        addMetric(metricRow, "GAGAL", failures.toString(), if (failures == 0) green else red)
        auditCard.addView(metricRow)

        fun addFindingGroup(title: String, findings: List<String>) {
            if (findings.isEmpty()) return
            val groupTitle = label(title, 10f, textMuted, true).apply {
                setPadding(0, dp(12), 0, dp(5))
            }
            auditCard.addView(groupTitle)
            findings.forEach { finding ->
                val passed = finding.endsWith("LULUS")
                val row = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(dp(9), dp(8), dp(9), dp(8))
                    background = GradientDrawable().apply {
                        setColor(Color.rgb(29, 46, 68))
                        cornerRadius = dp(8).toFloat()
                    }
                }
                val detail = label(finding.substringAfter(": "), 10f, textPrimary)
                detail.setLineSpacing(dp(2).toFloat(), 1f)
                row.addView(detail, LinearLayout.LayoutParams(0, -2, 1f))
                row.addView(label(if (passed) "LULUS" else "GAGAL", 9f, if (passed) green else red, true).apply {
                    setPadding(dp(7), 0, 0, 0)
                })
                auditCard.addView(row, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(5) })
            }
        }
        addFindingGroup("SIGNAL CELL", signalFindings)
        addFindingGroup("FACTOR TILE", factorFindings)
        scrollContent.addView(auditCard)

        val scroll = android.widget.ScrollView(this).apply {
            isFillViewport = false
            addView(scrollContent)
        }

        // Footer dibuat sebagai satu baris tetap di luar area scroll agar
        // ketiga tombol selalu sejajar pada semua ukuran layar.
        val footer = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), dp(10), dp(12), dp(12))
            background = GradientDrawable().apply {
                setColor(Color.rgb(17, 28, 44))
                cornerRadius = dp(12).toFloat()
            }
        }
        fun footerButton(title: String, fill: Int, foreground: Int): Button =
            Button(this).apply {
                text = title
                textSize = 11f
                isAllCaps = false
                setTextColor(foreground)
                minHeight = dp(44)
                minimumHeight = dp(44)
                setPadding(dp(4), 0, dp(4), 0)
                background = GradientDrawable().apply {
                    setColor(fill)
                    cornerRadius = dp(10).toFloat()
                    setStroke(dp(1), Color.argb(65, 170, 195, 220))
                }
                stateListAnimator = null
            }

        val saveButton = footerButton("Simpan Data", Color.rgb(35, 56, 78), textPrimary)
        val resetButton = footerButton("Reset Statistik", Color.rgb(74, 42, 52), red)
        val closeButton = footerButton("Tutup", Color.rgb(13, 126, 151), Color.WHITE)
        val buttonGap = dp(7)
        footer.addView(saveButton, LinearLayout.LayoutParams(0, dp(44), 1f).apply {
            marginEnd = buttonGap
        })
        footer.addView(resetButton, LinearLayout.LayoutParams(0, dp(44), 1f).apply {
            marginEnd = buttonGap
        })
        footer.addView(closeButton, LinearLayout.LayoutParams(0, dp(44), 1f))
        val dialogContent = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
            addView(View(this@InternalOverlayService).apply {
                setBackgroundColor(Color.rgb(43, 59, 78))
            }, LinearLayout.LayoutParams(-1, dp(1)))
            addView(footer, LinearLayout.LayoutParams(-1, -2))
        }

        val dialog = AlertDialog.Builder(this)
            .setTitle("DEBUG SCAN")
            .setView(dialogContent)
            .create()

        // Dialog memakai jendela overlay tersendiri karena panel induk tidak fokus.
        dialog.window?.setType(WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY)
        dialog.show()
        dialog.window?.setLayout(
            (metrics.widthPixels * 0.92f).toInt(),
            (metrics.heightPixels * 0.84f).toInt()
        )
        saveButton.setOnClickListener {
            val saved = saveLastScanCandlesJson()
            val resultDialog = AlertDialog.Builder(this)
                .setMessage(saved)
                .setPositiveButton("Tutup", null)
                .create()
            resultDialog.window?.setType(WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY)
            resultDialog.show()
        }
        resetButton.setOnClickListener {
            resetCumulativeStats()
            dialog.dismiss()
            showDebugScanDialog(root)
        }
        closeButton.setOnClickListener {
            dialog.dismiss()
        }
    }

    private fun parseTimerSeconds(value: String): Int? {
        val parts = value.split(":")
        if (parts.size != 2) return null
        val minutes = parts[0].toIntOrNull() ?: return null
        val seconds = parts[1].toIntOrNull() ?: return null
        if (minutes !in 0..99 || seconds !in 0..59) return null
        return minutes * 60 + seconds
    }

    private fun refreshExpandedPanel() {
        marketTextView?.apply { text = market; setTextColor(if (marketActive) Color.WHITE else MUTED) }
        marketRegimeTextView?.apply { text = marketRegimeLabel(); setTextColor(marketRegimeColor()) }
        payoutTextView?.apply { text = payout; setTextColor(if (marketActive) GREEN else MUTED) }
        statusTextView?.apply {
            text = marketStatusLabel()
            setTextColor(if (marketActive) GREEN else MUTED)
            background = GradientDrawable().apply {
                setColor(if (marketActive) Color.argb(30, 72, 205, 135) else Color.argb(24, 145, 160, 180))
                cornerRadius = dp(20).toFloat()
            }
        }
        if (!isLastScanDisplayExpired()) {
            marketFilterViews["status"]?.text = compactFilterStatus(lastAnalysis, marketStatusLabel())
        } else {
            showExpiredMarketFilterState()
        }
        timingTextView?.text = if (marketActive) "${formatTimer(phoneCycleRemainingSeconds(activeCandlePeriodSeconds()))} / ${if (pendingExpiryAt > SystemClock.elapsedRealtime()) formatTimer(((pendingExpiryAt - SystemClock.elapsedRealtime() + 999L) / 1000L).toInt().coerceIn(0, 60)) else "--:--"}" else "-- / --"
        refreshMarketFilterTimers()
    }

    private fun refreshMarketFilterTimers() {
        val scanExpired = isLastScanDisplayExpired()
        if (scanExpired) {
            showExpiredMarketFilterState()
        } else {
            marketFilterViews["status"]?.text = compactFilterStatus(lastAnalysis, marketStatusLabel())
        }
        if (!marketActive) {
            if (!scanExpired) {
                marketFilterViews["status"]?.text = compactFilterStatus(lastAnalysis, marketStatusLabel())
                marketFilterViews["candle"]?.text = candleStatusText(lastAnalysis, null, false)
            }
            return
        }
        // Market Filter menggunakan jam HP sebagai satu-satunya sumber timer live.
        // Tidak membaca atau fallback ke timer teks Stockity.
        val period = activeCandlePeriodSeconds()
        val buy = phoneCycleRemainingSeconds(period)
        val age = CandleAgeClock.ageSeconds(System.currentTimeMillis(), period)
        if (!scanExpired) {
            marketFilterViews["candle"]?.text = candleStatusText(lastAnalysis, age, true)
        }
        val nowElapsed = SystemClock.elapsedRealtime()
        val expRemaining = if (pendingSignal == "BUY" || pendingSignal == "SELL") {
            ((pendingExpiryAt - nowElapsed + 999L) / 1000L).toInt().coerceIn(0, 60)
        } else null
        timingTextView?.text = "${formatTimer(buy)} / ${expRemaining?.let { formatTimer(it) } ?: "--:--"}"
    }

    // Klasifikasi tampilan memakai hasil analisis terakhir; tidak masuk ke Stage 6 atau keputusan sinyal.
    private fun marketRegimeLabel(): String {
        val analysis = lastAnalysis ?: return "KONDISI: MENUNGGU SCAN"
        if (analysis.candleCount < 25 || analysis.trend == null) return "KONDISI: DATA BELUM CUKUP"
        val atrRatio = if (analysis.medianAtr > 0.0) analysis.atr / analysis.medianAtr else 1.0
        val flatSlope = kotlin.math.abs(analysis.emaSlopeAtr) <= analysis.emaFlatSlopeAtrThreshold
        val weakTrend = kotlin.math.abs(analysis.trend.strength) < 0.15
        val directionConflict = (analysis.trend.strength > 0.0 && analysis.emaSlopeAtr < -analysis.emaFlatSlopeAtrThreshold) ||
            (analysis.trend.strength < 0.0 && analysis.emaSlopeAtr > analysis.emaFlatSlopeAtrThreshold)
        return when {
            atrRatio >= 2.5 -> "KONDISI: VOLATILE"
            analysis.adx != null && analysis.adx < analysis.adxSidewaysThreshold && flatSlope -> "KONDISI: SIDEWAYS"
            directionConflict || weakTrend -> "KONDISI: TRANSISI"
            analysis.trend.strength > 0.0 -> "KONDISI: UPTREND"
            analysis.trend.strength < 0.0 -> "KONDISI: DOWNTREND"
            else -> "KONDISI: TRANSISI"
        }
    }

    private fun marketRegimeColor(): Int = when {
        marketRegimeLabel().endsWith("UPTREND") -> GREEN
        marketRegimeLabel().endsWith("DOWNTREND") -> RED
        marketRegimeLabel().endsWith("SIDEWAYS") -> Color.rgb(242, 201, 76)
        marketRegimeLabel().endsWith("VOLATILE") -> Color.rgb(255, 170, 70)
        marketRegimeLabel().endsWith("TRANSISI") -> Color.rgb(150, 170, 210)
        else -> MUTED
    }

    private fun hasFreshMarketRead(): Boolean = lastMarketReadAt > 0L && SystemClock.elapsedRealtime() - lastMarketReadAt <= 8000L && readerConsecutiveFailures < 3

    private fun marketStatusLabel(): String = when {
        hasFreshMarketRead() -> "Market terbaca"
        !readerPageAlive && status == "Stockity tidak aktif" -> "Stockity tidak aktif"
        status == "Market tidak terbaca" -> "Market tidak terbaca"
        else -> "Menunggu pembacaan"
    }

    private fun csvMarketName(): String =
        if (!marketActive || market == "Market tidak terbaca" || market == "Belum terbaca") "UNKNOWN" else market

    private fun updateMarketFreshness() {
        val fresh = hasFreshMarketRead()
        if (marketActive != fresh) {
            marketActive = fresh
            if (expanded) refreshExpandedPanel() else refreshCompactBar()
        }
        // Badge panel dan Market Filter selalu membaca label dari satu state freshness.
        val label = marketStatusLabel()
        statusTextView?.text = label
        statusTextView?.setTextColor(if (fresh) GREEN else MUTED)
        statusTextView?.background = GradientDrawable().apply {
            setColor(if (fresh) Color.argb(30, 72, 205, 135) else Color.argb(24, 145, 160, 180))
            cornerRadius = dp(20).toFloat()
        }
        marketFilterViews["status"]?.text = compactFilterStatus(lastAnalysis, label)
    }

    private fun validateCaptureBitmap(bitmap: Bitmap): String? {
        if (bitmap.width <= 0 || bitmap.height <= 0) return "gambar kosong (ukuran 0)"
        val metrics = resources.displayMetrics
        if (bitmap.width < 100 || bitmap.height < 100 ||
            bitmap.width > metrics.widthPixels * 2 || bitmap.height > metrics.heightPixels * 2) {
            return "ukuran gambar tidak wajar: ${bitmap.width}x${bitmap.height}"
        }
        var sum = 0.0; var sumSq = 0.0; var count = 0
        val sx = (bitmap.width / 80).coerceAtLeast(1); val sy = (bitmap.height / 80).coerceAtLeast(1)
        for (y in 0 until bitmap.height step sy) for (x in 0 until bitmap.width step sx) {
            val c = bitmap.getPixel(x, y)
            val lum = (Color.red(c) * 299 + Color.green(c) * 587 + Color.blue(c) * 114) / 1000.0
            sum += lum; sumSq += lum * lum; count++
        }
        if (count == 0) return "gambar kosong (tidak ada piksel)"
        val avg = sum / count; val variance = sumSq / count - avg * avg
        if (avg < 4.0 && variance < 3.0) return "gambar hitam/kosong (kecerahan ${"%.1f".format(avg)}, variasi ${"%.1f".format(variance)})"
        if (variance < 2.0) return "gambar hampir seragam/kosong (variasi ${"%.1f".format(variance)})"
        return null
    }

    private fun captureSavingEnabled(): Boolean =
        getSharedPreferences("internal_panel_capture_settings", MODE_PRIVATE).getBoolean("save_capture_images", false)

    private fun saveCaptureToGallery(bitmap: Bitmap): Pair<String?, String?> {
        if (Build.VERSION.SDK_INT < 29) return null to "penyimpanan Galeri tanpa izin tambahan memerlukan Android 10+"
        val filename = "tangkapan_" + SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date()) + ".jpg"
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, filename)
            put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
            put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/BotStockity")
            put(MediaStore.Images.Media.IS_PENDING, 1)
        }
        val uri = contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
            ?: return null to "MediaStore gagal membuat file Galeri"
        try {
            val stream = contentResolver.openOutputStream(uri) ?: throw IllegalStateException("stream Galeri tidak tersedia")
            stream.use { if (!bitmap.compress(Bitmap.CompressFormat.JPEG, 92, it)) throw IllegalStateException("kompresi JPEG gagal") }
            contentResolver.update(uri, ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }, null, null)
            pruneCaptureGallery()
            return filename to null
        } catch (e: Exception) {
            contentResolver.delete(uri, null, null)
            return null to "gagal menyimpan ke Galeri: ${e.message ?: e.javaClass.simpleName}"
        }
    }

    private fun pruneCaptureGallery() {
        val collection = MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        val projection = arrayOf(MediaStore.Images.Media._ID)
        val selection = MediaStore.Images.Media.RELATIVE_PATH + "=? AND " + MediaStore.Images.Media.DISPLAY_NAME + " LIKE ?"
        val args = arrayOf(Environment.DIRECTORY_PICTURES + "/BotStockity/", "tangkapan_%")
        val found = mutableListOf<Uri>()
        contentResolver.query(collection, projection, selection, args, MediaStore.Images.Media.DATE_ADDED + " DESC")?.use { cursor ->
            val id = cursor.getColumnIndexOrThrow(MediaStore.Images.Media._ID)
            while (cursor.moveToNext()) found.add(Uri.withAppendedPath(collection, cursor.getLong(id).toString()))
        }
        found.drop(10).forEach { contentResolver.delete(it, null, null) }
    }

    private fun saveDetectionToGallery(bitmap: Bitmap): Pair<String?, String?> {
        if (Build.VERSION.SDK_INT < 29) return null to "penyimpanan bukti memerlukan Android 10+"
        val filename = "deteksi_" + SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date()) + ".jpg"
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, filename)
            put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
            put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/BotStockity")
            put(MediaStore.Images.Media.IS_PENDING, 1)
        }
        val uri = contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
            ?: return null to "MediaStore gagal membuat bukti"
        try {
            val stream = contentResolver.openOutputStream(uri) ?: throw IllegalStateException("stream bukti tidak tersedia")
            stream.use { if (!bitmap.compress(Bitmap.CompressFormat.JPEG, 94, it)) throw IllegalStateException("kompresi bukti gagal") }
            contentResolver.update(uri, ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }, null, null)
            pruneDetectionGallery()
            return filename to null
        } catch (e: Exception) {
            contentResolver.delete(uri, null, null)
            return null to (e.message ?: e.javaClass.simpleName)
        }
    }

    private fun pruneDetectionGallery() {
        val collection = MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        val projection = arrayOf(MediaStore.Images.Media._ID)
        val selection = MediaStore.Images.Media.RELATIVE_PATH + "=? AND " + MediaStore.Images.Media.DISPLAY_NAME + " LIKE ?"
        val args = arrayOf(Environment.DIRECTORY_PICTURES + "/BotStockity/", "deteksi_%")
        val found = mutableListOf<Uri>()
        contentResolver.query(collection, projection, selection, args, MediaStore.Images.Media.DATE_ADDED + " DESC")?.use { cursor ->
            val id = cursor.getColumnIndexOrThrow(MediaStore.Images.Media._ID)
            while (cursor.moveToNext()) found.add(Uri.withAppendedPath(collection, cursor.getLong(id).toString()))
        }
        found.drop(10).forEach { contentResolver.delete(it, null, null) }
    }

    private fun showDetectionDialog() {
        val bitmap = detectionBitmap?.takeUnless { it.isRecycled } ?: return
        val prefs = getSharedPreferences("internal_panel_capture_settings", MODE_PRIVATE)
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(4), dp(12), dp(8))
        }
        val image = ImageView(this).apply {
            setImageBitmap(bitmap)
            scaleType = ImageView.ScaleType.FIT_CENTER
            adjustViewBounds = true
            setPadding(dp(8), dp(8), dp(8), dp(8))
        }
        content.addView(image, LinearLayout.LayoutParams(-1, 0, 1f))
        val saveRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(14), dp(11), dp(12), dp(11))
            background = GradientDrawable().apply {
                setColor(Color.rgb(22, 36, 54))
                cornerRadius = dp(12).toFloat()
                setStroke(dp(1), Color.rgb(47, 70, 94))
            }
        }
        val saveLabel = TextView(this).apply {
            text = "SIMPAN"
            textSize = 13f
            letterSpacing = 0.06f
            typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.BOLD)
            setTextColor(CYAN)
            contentDescription = "Pengaturan simpan tangkapan asli dan hasil deteksi"
        }
        val saveToggle = android.widget.Switch(this).apply {
            isChecked = prefs.getBoolean("save_capture_images", false)
            contentDescription = "Simpan tangkapan asli dan hasil deteksi ke galeri"
            if (Build.VERSION.SDK_INT >= 21) {
                thumbTintList = android.content.res.ColorStateList.valueOf(Color.WHITE)
                trackTintList = android.content.res.ColorStateList.valueOf(CYAN)
            }
            setOnCheckedChangeListener { _, checked ->
                prefs.edit().putBoolean("save_capture_images", checked).apply()
                android.widget.Toast.makeText(
                    this@InternalOverlayService,
                    if (checked) "Simpan aktif untuk SCAN berikutnya" else "Simpan nonaktif",
                    android.widget.Toast.LENGTH_SHORT
                ).show()
            }
        }
        saveRow.addView(saveLabel, LinearLayout.LayoutParams(0, -2, 1f))
        saveRow.addView(saveToggle, LinearLayout.LayoutParams(-2, -2))
        content.addView(saveRow, LinearLayout.LayoutParams(-1, -2).apply {
            topMargin = dp(10)
        })
        val dialog = AlertDialog.Builder(this)
            .setTitle("Bukti deteksi candle")
            .setView(content)
            .setPositiveButton("Tutup", null)
            .create()
        dialog.window?.setType(WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY)
        dialog.show()
        dialog.window?.setLayout(
            (resources.displayMetrics.widthPixels * 0.94f).toInt(),
            (resources.displayMetrics.heightPixels * 0.82f).toInt()
        )
    }

    private fun readerDiagnosticLabel(): String {
        val source = readerSource.uppercase(Locale.US)
        val age = if (lastMarketReadAt > 0L) ((SystemClock.elapsedRealtime() - lastMarketReadAt).coerceAtLeast(0L) / 1000L).toString() + " dtk" else "—"
        val raw = readerRawText.replace(Regex("\\s+"), " ").take(100)
        val clean = readerCleanText.replace(Regex("\\s+"), " ").take(100)
        val preview = readerPreview.replace(Regex("\\s+"), " ").take(100)
        return "Sumber sukses: $source • Umur: $age • Gagal: $readerConsecutiveFailures\nMentah: ${raw.ifBlank { preview }}\nBersih: ${clean.ifBlank { "—" }}\nDOM: $readerDomDiagnosis"
    }

    private fun refreshReaderDiagnostic() {
        readerDiagnosticTextView?.text = readerDiagnosticLabel()
        readerDiagnosticTextView?.setTextColor(
            if (readerSource.equals("DOM", true) || readerSource.equals("OCR", true)) GREEN else MUTED
        )
    }

    private fun cropInternalChart(source: Bitmap, fullWebViewHeight: Int): Bitmap? {
        if (fullWebViewHeight <= 0 ||
            chartLeftRatio !in 0f..1f || chartTopRatio !in 0f..1f ||
            chartRightRatio !in 0f..1f || chartBottomRatio !in 0f..1f ||
            chartRightRatio <= chartLeftRatio || chartBottomRatio <= chartTopRatio) return null

        val left = (chartLeftRatio * source.width).toInt().coerceIn(0, source.width - 1)
        val right = (chartRightRatio * source.width).toInt().coerceIn(left + 1, source.width)
        val top = (chartTopRatio * fullWebViewHeight).toInt().coerceIn(0, source.height - 1)
        val bottom = (chartBottomRatio * fullWebViewHeight).toInt().coerceIn(top + 1, source.height)
        if (right - left < 200 || bottom - top < 300) return null

        return try {
            Bitmap.createBitmap(source, left, top, right - left, bottom - top)
        } catch (_: Exception) {
            null
        }
    }

    private fun bindCaptureResult() {
        captureStatusView?.text = captureResultText
        captureStatusView?.setTextColor(if (captureResultText.startsWith("OK")) GREEN else MUTED)
        val bitmap = captureBitmap?.takeUnless { it.isRecycled }
        captureThumbnail?.setImageBitmap(bitmap)
        captureThumbnail?.visibility = if (bitmap != null) View.VISIBLE else View.GONE
    }

    private fun finishScanUi(button: View, label: TextView, progress: ProgressBar, message: String) {
        captureStatusView?.text = message
        status = message
        statusTextView?.text = message
        progress.visibility = View.GONE
        label.text = "SCAN SEKARANG"
        button.isEnabled = true
        scanInProgress = false
        startScanButtonPulse(button)
    }

    private fun startScanButtonPulse(button: View) {
        scanButtonPulseAnimator?.cancel()
        button.alpha = 1f
        scanButtonPulseAnimator = android.animation.ObjectAnimator.ofFloat(button, View.ALPHA, 1f, 0.94f, 1f).apply {
            duration = 1800L
            repeatCount = android.animation.ValueAnimator.INFINITE
            repeatMode = android.animation.ValueAnimator.RESTART
            start()
        }
    }

    private fun stopScanButtonPulse() {
        scanButtonPulseAnimator?.cancel()
        scanButtonPulseAnimator = null
        scanButtonView?.alpha = 1f
    }

    // Countdown siklus dihitung dari jam perangkat (epoch), bukan timer teks Stockity.
    // Nilai dihitung ulang setiap tick sehingga perubahan jam perangkat langsung dikoreksi.
    private fun phoneCycleRemainingSeconds(periodSeconds: Int): Int {
        val nowSeconds = System.currentTimeMillis() / 1000L
        val remainder = Math.floorMod(nowSeconds, periodSeconds.toLong()).toInt()
        return if (remainder == 0) periodSeconds else periodSeconds - remainder
    }

    private fun checkAutoScanSchedule() {
        val prefs = getSharedPreferences("internal_panel_auto_scan_settings", MODE_PRIVATE)
        val m5 = prefs.getBoolean("enabled_m5", false)
        val m1 = prefs.getBoolean("enabled", false)
        if (!m1 && !m5) return
        if (!marketActive || !hasFreshMarketRead() || scanInProgress) return
        if (isAnalysisLocked()) return
        val targetSecond = prefs.getInt(if (m5) "scan_second_m5" else "scan_second", 40).coerceIn(1, 59)
        val remaining = phoneCycleRemainingSeconds(if (m5) 300 else 60)
        // Pemicu berada pada detik target di bagian akhir siklus M1/M5.
        // Nilai detik Dashboard adalah sisa waktu menuju batas candle mode terpilih.
        // M1: 00:40 berarti 40 detik menuju candle M1 baru.
        // M5: 00:40 berarti 40 detik menuju candle M5 baru (bukan setiap menit di dalam M5).
        if (remaining !in (targetSecond - 2).coerceAtLeast(0)..targetSecond) return
        val now = SystemClock.elapsedRealtime()
        val minimumGap = if (m5) 290000L else 55000L
        if (now - lastAutoScanAttemptAt < minimumGap) return
        val button = scanButtonView
        if (button == null || !button.isEnabled) {
            Log.w("BotStockityAutoScan", "Auto Scan belum siap: aksi SCAN belum tersedia")
            return
        }
        lastAutoScanAttemptAt = now
        Log.i("BotStockityAutoScan", "Pemicu Auto Scan ${if (m5) "M5" else "M1"} dari jam HP; countdown siklus ${formatTimer(remaining)}")
        button.performClick()
    }

    private fun compactCountdownLabel(): String {
        val prefs = getSharedPreferences("internal_panel_auto_scan_settings", MODE_PRIVATE)
        // Countdown adalah jam candle internal, bukan status Auto Scan.
        // Saat Auto Scan M5 aktif gunakan siklus M5; selain itu default M1,
        // termasuk ketika Auto Scan OFF.
        val timeframe = if (prefs.getBoolean("enabled_m5", false)) "M5" else "M1"
        val periodSeconds = if (timeframe == "M5") 300 else 60
        val remaining = phoneCycleRemainingSeconds(periodSeconds)
        return formatTimer(remaining)
    }
    private fun refreshCompactBar() {
        val countdown = compactCountdownLabel()
        compactCountdownTextView?.text = countdown
        lastRenderedCountdown = countdown
        compactInfoTextView?.apply {
            val marketLine = if (marketActive) "$market  •  PAYOUT $payout  •  ${marketStatusLabel()}"
                else "Stockity tidak aktif  •  PAYOUT --  •  Menunggu pembacaan"
            val statusStart = marketLine.lastIndexOf(marketStatusLabel()).takeIf { it >= 0 } ?: -1
            val styled = android.text.SpannableString(marketLine)
            if (statusStart >= 0) styled.setSpan(
                android.text.style.ForegroundColorSpan(if (marketActive) GREEN else MUTED),
                statusStart, marketLine.length, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
            )
            text = styled
            setTextColor(MUTED)
        }
        compactSignalTextView?.apply {
            val result = lastStage6Result
            when {
                lastScanDisplayState.expired || result == null || result.signal == "WAIT" -> {
                    val waitReason = result?.waitReason?.trim()?.takeIf { it.isNotBlank() }
                        ?: lastAnalysis?.takeIf { !it.filterPassed }?.filterReason
                    text = if (result != null && !lastScanDisplayState.expired && !waitReason.isNullOrBlank()) {
                        "WAIT • ${compactWaitReason(waitReason)}"
                    } else {
                        "WAIT"
                    }
                    setTextColor(Color.rgb(242, 201, 76))
                }
                result.signal == "BUY" -> {
                    text = "BUY • Faktor searah BUY: ${result.buyAlignedFactors}/${selectedFactorNames().size}"
                    setTextColor(GREEN)
                }
                result.signal == "SELL" -> {
                    text = "SELL • Faktor searah SELL: ${result.sellAlignedFactors}/${selectedFactorNames().size}"
                    setTextColor(RED)
                }
                else -> {
                    text = "WAIT"
                    setTextColor(Color.rgb(242, 201, 76))
                }
            }
        }
    }

    private fun compactWaitReason(reason: String): String {
        val value = reason.trim()
        return when {
            value.contains("Score belum mencapai ambang", ignoreCase = true) -> "Skor belum cukup"
            value.contains("market/payout", ignoreCase = true) -> "Market/payout tidak valid"
            value.contains("sideways", ignoreCase = true) -> "Market sideways"
            value.contains("volatilitas terlalu rendah", ignoreCase = true) -> "Volatilitas rendah"
            value.contains("volatilitas terlalu tinggi", ignoreCase = true) -> "Volatilitas tinggi"
            value.contains("data candle kurang", ignoreCase = true) -> "Data candle kurang"
            value.contains("terlambat", ignoreCase = true) -> "Timer terlambat"
            else -> value.take(24).trimEnd()
        }
    }

    private fun minimizePanel() {
        expanded = false
        render()
    }

    private fun expandPanel() {
        if (expanded) return
        expanded = true
        render()
    }

    private fun runLayoutAudit(root: View) {
        val findings = mutableListOf<String>()
        fun inspect(view: View) {
            val kind = view.tag as? String
            if (kind == "factor_tile" || kind == "signal_cell") {
                val boxHeight = view.height
                var textFits = true
                fun inspectText(child: View) {
                    if (child is TextView) {
                        val layout = child.layout
                        if (layout != null) {
                            val h = (child.height - child.paddingTop - child.paddingBottom).coerceAtLeast(0)
                            val w = (child.width - child.paddingLeft - child.paddingRight).coerceAtLeast(0)
                            for (line in 0 until layout.lineCount) if (layout.getLineBottom(line) > h || layout.getLineWidth(line) > w + 1f) textFits = false
                        } else if (child.text.isNotEmpty() && child.height <= 0) textFits = false
                    } else if (child is android.view.ViewGroup) for (i in 0 until child.childCount) inspectText(child.getChildAt(i))
                }
                inspectText(view)
                val passed = boxHeight > 0 && textFits
                findings.add("$kind: tinggi=$boxHeight px, teks=${if (textFits) "UTUH" else "TERPOTONG"}, ${if (passed) "LULUS" else "GAGAL"}")
            }
            if (view is android.view.ViewGroup) for (i in 0 until view.childCount) inspect(view.getChildAt(i))
        }
        inspect(root)
        val factorCount = findings.count { it.startsWith("factor_tile:") }
        val signalCount = findings.count { it.startsWith("signal_cell:") }
        val failures = findings.count { it.endsWith("GAGAL") }
        layoutAuditSummary = "Audit layout: faktor $factorCount/6, sel sinyal $signalCount/6, gagal $failures\n" + findings.joinToString("\n")
        Log.i("BotStockityLayoutAudit", layoutAuditSummary)
    }
    private fun addWeightedCard(parent: LinearLayout, view: View, weight: Float, gap: Int) { parent.addView(view, LinearLayout.LayoutParams(-1, 0, weight).apply { bottomMargin = gap }) }
    // Pure presentation layer: tidak menyentuh perhitungan, bobot, atau keputusan sinyal.
    private fun card(title: String) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(8), dp(4), dp(8), dp(5))
        background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(Color.rgb(24, 42, 63), Color.rgb(14, 25, 41))).apply {
            cornerRadius = dp(12).toFloat()
            setStroke(dp(1), Color.argb(90, 35, 205, 220))
        }
        addView(text(title, 10, CYAN).apply {
            letterSpacing = 0.12f
            typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.BOLD)
            includeFontPadding = false
            maxLines = 1
            setPadding(dp(2), dp(1), dp(2), dp(3))
        })
        addView(View(this@InternalOverlayService).apply {
            setBackgroundColor(Color.argb(90, 35, 205, 220))
        }, LinearLayout.LayoutParams(-1, dp(1)).apply { bottomMargin = dp(3) })
    }
    private fun horizontalRow() = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
    private fun weightedCell() = LinearLayout.LayoutParams(0, -1, 1f).apply { marginStart = dp(2); marginEnd = dp(2) }
    private fun miniValueCard(label: String, value: String, color: Int, compact: Boolean) = LinearLayout(this).apply {
        tag = "signal_cell"
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER
        minimumHeight = dp(42)
        setPadding(dp(3), dp(3), dp(3), dp(3))
        background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(Color.rgb(39, 62, 88), Color.rgb(24, 40, 61))).apply {
            cornerRadius = dp(9).toFloat()
            setStroke(dp(1), Color.argb(65, 130, 165, 195))
        }
        addView(text(label, 9, CYAN).apply {
            gravity = Gravity.CENTER
            letterSpacing = 0.08f
            typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.BOLD)
            includeFontPadding = false
            maxLines = 1
            if (Build.VERSION.SDK_INT >= 26) setAutoSizeTextTypeUniformWithConfiguration(8, 10, 1, android.util.TypedValue.COMPLEX_UNIT_SP)
        })
        addView(text(value, if (compact) 11 else 12, color).apply {
            gravity = Gravity.CENTER
            typeface = android.graphics.Typeface.create("sans-serif", android.graphics.Typeface.BOLD)
            includeFontPadding = false
            maxLines = 1
            if (Build.VERSION.SDK_INT >= 26) setAutoSizeTextTypeUniformWithConfiguration(10, 12, 1, android.util.TypedValue.COMPLEX_UNIT_SP)
        })
        val valueView = getChildAt(1) as TextView
        signalValueViews[label] = valueView
        val hintView = text(if (label == "SIGNAL") "Menunggu SCAN" else "", 8, MUTED).apply {
            gravity = Gravity.CENTER
            maxLines = 1
            includeFontPadding = false
            visibility = if (label == "SIGNAL") View.VISIBLE else View.INVISIBLE
        }
        if (label == "SIGNAL") signalReasonView = hintView
        addView(hintView)
        if (label == "BUY" || label == "SELISIH" || label == "SELL") {
            val bar = SplitProgressView(this@InternalOverlayService)
            signalProgressViews[label] = bar
            addView(bar, LinearLayout.LayoutParams(-1, dp(5)).apply { topMargin = dp(2) })
        }
    }
    private fun showMarketCardMenuDialog() {
        val options = arrayOf("Diagnostik Market", "Tutup")
        val dialog = AlertDialog.Builder(this)
            .setTitle("MARKET")
            .setMessage("$market • PAYOUT $payout • ${marketStatusLabel()}")
            .setItems(options) { opened, which ->
                if (which == 0) showMarketDiagnosticsDialog()
                opened.dismiss()
            }
            .create()
        dialog.setOnShowListener {
            dialog.window?.setType(WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY)
        }
        dialog.show()
        dialog.window?.setType(WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY)
    }

    private fun showMarketDiagnosticsDialog() {
        val readTime = if (readerReadAtWall > 0L) {
            SimpleDateFormat("dd/MM/yyyy HH:mm:ss", Locale.getDefault()).format(Date(readerReadAtWall))
        } else "Belum ada pembacaan"
        val lines = listOf(
            "WAKTU PEMBACAAN: $readTime",
            "SUMBER: $readerSource",
            "HALAMAN STOCKITY HIDUP: ${if (readerPageAlive) "YA" else "TIDAK"}",
            "STATUS: ${marketStatusLabel()}",
            "ALASAN STATUS: ${readerStatusReason.take(180)}",
            "TEKS CHIP DOM: ${readerDomRaw.take(120)}",
            "TEKS OCR: ${readerOcrRaw.take(120)}",
            "KANDIDAT DOM: ${readerCandidates.take(420)}",
            "SEBELUM NORMALISASI: ${readerParserBefore.take(120)}",
            "SESUDAH NORMALISASI: ${readerParserAfter.take(120)}",
            "HASIL PARSER: ${readerParserReason.take(180)}",
            "DIAGNOSTIK DOM: ${readerDomDiagnosis.take(120)}"
        )
        val body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(10), dp(16), dp(10))
            lines.forEach { line ->
                addView(TextView(this@InternalOverlayService).apply {
                    text = line
                    textSize = 11f
                    setTextColor(Color.rgb(205, 218, 232))
                    includeFontPadding = false
                    maxLines = 5
                    ellipsize = android.text.TextUtils.TruncateAt.END
                    setPadding(0, dp(6), 0, dp(6))
                })
            }
        }
        val scroll = ScrollView(this).apply {
            isFillViewport = true
            addView(body)
        }
        val dialog = AlertDialog.Builder(this)
            .setTitle("DIAGNOSTIK MARKET")
            .setView(scroll)
            .setPositiveButton("TUTUP", null)
            .create()
        dialog.setOnShowListener {
            dialog.window?.setType(WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY)
            dialog.window?.setLayout((resources.displayMetrics.widthPixels * 0.90f).toInt(),
                (resources.displayMetrics.heightPixels * 0.72f).toInt())
        }
        dialog.show()
        dialog.window?.setType(WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY)
        dialog.window?.setLayout((resources.displayMetrics.widthPixels * 0.90f).toInt(),
            (resources.displayMetrics.heightPixels * 0.72f).toInt())
    }

    private fun showMarketFilterDetailDialog(rawMessage: String) {
        val primary = Color.rgb(238, 244, 250)
        val muted = Color.rgb(155, 174, 195)
        val cyan = Color.rgb(54, 205, 220)
        val cardFill = Color.rgb(25, 42, 62)
        val cardStroke = Color.rgb(49, 72, 96)
        fun label(value: String, size: Float, color: Int, bold: Boolean = false) = TextView(this).apply {
            text = value
            textSize = size
            setTextColor(color)
            includeFontPadding = false
            if (bold) typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.BOLD)
        }
        fun card(title: String, rows: List<Pair<String, String>>): LinearLayout {
            val result = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(12), dp(11), dp(12), dp(11))
                background = GradientDrawable().apply {
                    setColor(cardFill)
                    cornerRadius = dp(12).toFloat()
                    setStroke(dp(1), cardStroke)
                }
                layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(9) }
                addView(label(title, 10f, cyan, true))
            }
            rows.forEachIndexed { index, pair ->
                val row = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(0, dp(8), 0, dp(8))
                    addView(label(pair.first, 11f, muted), LinearLayout.LayoutParams(0, -2, 1f))
                    if (pair.first == "Filter Sideways") {
                        val toggle = Switch(this@InternalOverlayService).apply {
                            isChecked = isSidewaysFilterEnabled()
                            text = if (isChecked) "ON" else "OFF"
                            textSize = 11f
                            setTextColor(if (isChecked) Color.rgb(53, 211, 154) else muted)
                            showText = true
                            contentDescription = "Filter Sideways " + if (isChecked) "ON" else "OFF"
                            setOnCheckedChangeListener { _, checked ->
                                marketFilterPrefs.edit().putBoolean("sideways_filter_enabled", checked).apply()
                                text = if (checked) "ON" else "OFF"
                                setTextColor(if (checked) Color.rgb(53, 211, 154) else muted)
                                contentDescription = "Filter Sideways " + if (checked) "ON" else "OFF"
                                Log.i("BotStockityFilter", "Filter sideways " + (if (checked) "ON" else "OFF") + "; berlaku pada SCAN berikutnya")
                            }
                        }
                        addView(toggle)
                    } else {
                        addView(label(pair.second, 11f, primary, true).apply {
                            gravity = Gravity.END or Gravity.CENTER_VERTICAL
                            maxWidth = dp(180)
                        })
                    }
                }
                result.addView(row)
                if (index < rows.lastIndex) result.addView(View(this).apply {
                    setBackgroundColor(Color.rgb(43, 60, 79))
                }, LinearLayout.LayoutParams(-1, dp(1)))
            }
            return result
        }
        val rows = rawMessage.lineSequence().mapNotNull { line ->
            val index = line.indexOf(':')
            if (index <= 0) null else line.substring(0, index).trim() to line.substring(index + 1).trim()
        }.toList()
        val groups = listOf(
            "STATUS FILTER" to listOf("Filter Sideways", "Status", "Sisa candle (jam HP)", "Umur candle (jam HP)"),
            "SINKRONISASI CANDLE" to listOf("Umur candle saat SCAN", "Keputusan candle"),
            "INDIKATOR SIDEWAYS & VOLATILITAS" to listOf("ATR", "Median ATR", "Kemiringan EMA/ATR", "Ambang sideways EMA/ATR", "ADX", "Ambang ADX sideways")
        )
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(15), dp(8), dp(15), dp(8))
        }
        groups.forEach { (title, keys) ->
            val values = rows.filter { it.first in keys }
            if (values.isNotEmpty()) content.addView(card(title, values))
        }
        if (rows.isEmpty()) content.addView(card("DETAIL", listOf("Informasi" to rawMessage)))
        val scroll = android.widget.ScrollView(this).apply { addView(content) }
        val close = Button(this).apply {
            text = "TUTUP"
            textSize = 11f
            isAllCaps = false
            setTextColor(Color.WHITE)
            minHeight = dp(44)
            minimumHeight = dp(44)
            background = GradientDrawable().apply {
                setColor(Color.rgb(8, 126, 151))
                cornerRadius = dp(10).toFloat()
            }
            stateListAnimator = null
        }
        val footer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(15), dp(8), dp(15), dp(12))
            addView(View(this@InternalOverlayService).apply {
                setBackgroundColor(Color.rgb(43, 60, 79))
            }, LinearLayout.LayoutParams(-1, dp(1)))
            addView(close, LinearLayout.LayoutParams(-1, dp(44)).apply { topMargin = dp(8) })
        }
        val wrapper = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
            addView(footer, LinearLayout.LayoutParams(-1, -2))
        }
        val dialog = AlertDialog.Builder(this).setTitle("DETAIL MARKET FILTER").setView(wrapper).create()
        dialog.window?.setType(WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY)
        dialog.show()
        dialog.window?.setLayout((resources.displayMetrics.widthPixels * 0.92f).toInt(),
            (resources.displayMetrics.heightPixels * 0.78f).toInt())
        close.setOnClickListener { dialog.dismiss() }
    }


    private fun showFactorSelectionDialog() {
        val names = Stage6Engine.ALL_FACTOR_NAMES
        val selected = selectedFactorNames().toMutableSet()
        val favorites = favoriteFactorStrategies()
        lateinit var updateFactorSummary: () -> Unit
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(8), dp(18), dp(8))
        }
        root.addView(text("Pilih 4–6 faktor dari 10 faktor untuk analisis sinyal.", 12, MUTED)
            .apply { setPadding(0, 0, 0, dp(12)) })

        root.addView(text("STRATEGI FAVORIT", 12, CYAN).apply {
            typeface = android.graphics.Typeface.DEFAULT_BOLD
        })
        val favoriteNames = (listOf("Pilih strategi tersimpan") + favorites.map { "${it.name} (${it.factors.size} faktor)" }).toTypedArray()
        val favoriteSpinner = android.widget.Spinner(this).apply {
            adapter = android.widget.ArrayAdapter(this@InternalOverlayService,
                android.R.layout.simple_spinner_dropdown_item, favoriteNames)
        }
        root.addView(favoriteSpinner, LinearLayout.LayoutParams(-1, dp(46)))
        favoriteSpinner.onItemSelectedListener = object : android.widget.AdapterView.OnItemSelectedListener {
            override fun onNothingSelected(parent: android.widget.AdapterView<*>?) = Unit
            override fun onItemSelected(parent: android.widget.AdapterView<*>?, view: View?, position: Int, id: Long) {
                if (position > 0) {
                    val chosen = favorites.getOrNull(position - 1) ?: return
                    selected.clear()
                    selected.addAll(chosen.factors)
                    updateFactorSummary()
                    android.widget.Toast.makeText(this@InternalOverlayService,
                        "Strategi ${chosen.name} dipilih.", android.widget.Toast.LENGTH_SHORT).show()
                }
            }
        }
        val favoriteActions = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        fun favoriteAction(label: String, action: () -> Unit) {
            favoriteActions.addView(Button(this).apply {
                text = label
                isAllCaps = false
                setOnClickListener { action() }
            }, LinearLayout.LayoutParams(0, dp(42), 1f).apply { marginEnd = dp(4) })
        }
        favoriteAction("BARU") { showManageFavoriteStrategiesDialog() }
        favoriteAction("UBAH") { showManageFavoriteStrategiesDialog() }
        favoriteAction("HAPUS") { showManageFavoriteStrategiesDialog() }
        root.addView(favoriteActions)

        val factorTitle = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(14), 0, dp(5))
            addView(text("PILIH FAKTOR (10)", 12, CYAN), LinearLayout.LayoutParams(0, -2, 1f))
            addView(text("Terpilih: ${selected.size}/6", 11, GREEN).apply { tag = "factor_count" })
        }
        root.addView(factorTitle)
        val factorDropdown = Button(this).apply {
            text = "Pilih faktor strategi  ▼"
            isAllCaps = false
            setOnClickListener { showFactorChecklistDialog(names, selected) { updateFactorSummary() } }
        }
        root.addView(factorDropdown, LinearLayout.LayoutParams(-1, dp(48)))
        val summary = text("", 11, Color.WHITE).apply {
            tag = "factor_summary"
            setPadding(dp(10), dp(10), dp(10), dp(10))
            background = GradientDrawable().apply {
                setColor(Color.rgb(25, 43, 62))
                cornerRadius = dp(9).toFloat()
            }
        }
        root.addView(summary, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })
        updateFactorSummary = {
            (factorTitle.findViewWithTag<View>("factor_count") as? android.widget.TextView)
                ?.text = "Terpilih: ${selected.size}/6"
            summary.text = if (selected.isEmpty()) "Belum ada faktor dipilih" else
                "Faktor terpilih:\n" + names.filter { it in selected }.joinToString("\n") { "✓ $it" }
        }
        updateFactorSummary()

        val dialog = AlertDialog.Builder(this)
            .setTitle("PILIH FAKTOR STRATEGI")
            .setView(root)
            .setNegativeButton("BATAL", null)
            .setNeutralButton("STRATEGI FAVORIT", null)
            .setPositiveButton("SIMPAN", null)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener {
                dialog.dismiss()
                showFavoriteStrategiesDialog()
            }
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                if (selected.size !in 4..6) {
                    android.widget.Toast.makeText(this, "Pilih 4 sampai 6 faktor.", android.widget.Toast.LENGTH_SHORT).show()
                    return@setOnClickListener
                }
                saveSelectedFactorNames(names.filter { it in selected })
                dialog.dismiss()
                render()
            }
        }
        showInternalOverlayDialog(dialog, (resources.displayMetrics.widthPixels * 0.92f).toInt(), -2)
    }

    private fun showFactorChecklistDialog(
        names: List<String>,
        selected: MutableSet<String>,
        onChanged: () -> Unit
    ) {
        val checked = BooleanArray(names.size) { names[it] in selected }
        lateinit var picker: AlertDialog
        picker = AlertDialog.Builder(this)
            .setTitle("PILIH 4–6 FAKTOR")
            .setMultiChoiceItems(names.toTypedArray(), checked) { _, which, isChecked ->
                if (isChecked) {
                    if (selected.size >= 6) {
                        picker.listView.setItemChecked(which, false)
                        android.widget.Toast.makeText(this, "Maksimal 6 faktor.", android.widget.Toast.LENGTH_SHORT).show()
                    } else selected.add(names[which])
                } else {
                    if (selected.size <= 4) {
                        picker.listView.setItemChecked(which, true)
                        android.widget.Toast.makeText(this, "Minimal 4 faktor.", android.widget.Toast.LENGTH_SHORT).show()
                    } else selected.remove(names[which])
                }
            }
            .setPositiveButton("SELESAI") { _, _ -> onChanged() }
            .setNegativeButton("BATAL", null)
            .create()
        showInternalOverlayDialog(picker)
    }

    private fun factorTile(name: String, compact: Boolean, active: Boolean) = LinearLayout(this).apply {
        tag = "factor_tile"
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER
        isClickable = true
        isFocusable = true
        setPadding(dp(4), dp(3), dp(4), dp(3))
        val tileFill = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(Color.rgb(39, 61, 86), Color.rgb(23, 39, 60))).apply {
            cornerRadius = dp(9).toFloat()
            setStroke(dp(1), Color.argb(75, 105, 153, 190))
        }
        background = RippleDrawable(ColorStateList.valueOf(Color.argb(55, 255, 255, 255)), tileFill, null)
        addView(text(name, 10, CYAN).apply {
            gravity = Gravity.CENTER
            letterSpacing = 0.02f
            typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.BOLD)
            maxLines = 1
            includeFontPadding = false
            if (Build.VERSION.SDK_INT >= 26) setAutoSizeTextTypeUniformWithConfiguration(8, 11, 1, android.util.TypedValue.COMPLEX_UNIT_SP)
        })
        val value = text(if (active) "BUY -- | SELL --" else "Belum aktif", 10, Color.WHITE).apply {
            gravity = Gravity.CENTER
            typeface = android.graphics.Typeface.create("sans-serif", android.graphics.Typeface.BOLD)
            maxLines = 1
            includeFontPadding = false
            if (Build.VERSION.SDK_INT >= 26) setAutoSizeTextTypeUniformWithConfiguration(8, 11, 1, android.util.TypedValue.COMPLEX_UNIT_SP)
        }
        val label = text("Belum dipindai", 9, MUTED).apply {
            gravity = Gravity.CENTER
            // Keterangan faktor harus membungkus ke beberapa baris agar tidak terpotong
            // pada kartu dengan lebar terbatas. Ini hanya mengubah presentasi.
            maxLines = 3
            ellipsize = android.text.TextUtils.TruncateAt.END
            includeFontPadding = false
            if (Build.VERSION.SDK_INT >= 23) {
                breakStrategy = android.text.Layout.BREAK_STRATEGY_SIMPLE
                hyphenationFrequency = android.text.Layout.HYPHENATION_FREQUENCY_NONE
            }
            setPadding(0, dp(1), 0, 0)
            if (Build.VERSION.SDK_INT >= 26) setAutoSizeTextTypeUniformWithConfiguration(8, 10, 1, android.util.TypedValue.COMPLEX_UNIT_SP)
            visibility = if ((compact && name != "Candlestick" && name != "Bollinger + EMA") || !active) View.GONE else View.VISIBLE
        }
        factorValueViews[name] = value
        factorLabelViews[name] = label
        addView(value)
        if (active) {
            val bar = SplitProgressView(this@InternalOverlayService)
            factorProgressViews[name] = bar
            addView(bar, LinearLayout.LayoutParams(-1, dp(5)).apply { topMargin = dp(2) })
        }
        addView(label)
        if (active) {
            updateFactorTile(name, lastAnalysis)
            lastStage5CReadings[name]?.let { updateStage5CTile(name, it) }
        }
        // Entrance animation only; factor values and evaluation are untouched.
        alpha = 0f
        translationY = dp(4).toFloat()
        post { animate().alpha(1f).translationY(0f).setDuration(220L).start() }
        setOnClickListener {
            if (active) showFactorDetailDialog(name, factorDetails[name] ?: "Belum ada hasil. Tekan SCAN.")
        }
    }

    private fun showFactorDetailDialog(name: String, rawDetail: String) {
        val primary = Color.rgb(238, 244, 250)
        val muted = Color.rgb(155, 174, 195)
        val cyan = Color.rgb(54, 205, 220)
        val cardFill = Color.rgb(25, 42, 62)
        val cardStroke = Color.rgb(49, 72, 96)

        fun makeText(value: String, size: Float, color: Int, bold: Boolean = false) =
            TextView(this).apply {
                text = value
                textSize = size
                setTextColor(color)
                includeFontPadding = false
                if (bold) typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.BOLD)
            }

        fun detailCard(): LinearLayout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(11), dp(12), dp(11))
            background = GradientDrawable().apply {
                setColor(cardFill)
                cornerRadius = dp(12).toFloat()
                setStroke(dp(1), cardStroke)
            }
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) }
        }

        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(8), dp(16), dp(8))
        }
        val intro = detailCard()
        intro.addView(makeText("DETAIL FAKTOR", 10f, cyan, true))
        intro.addView(makeText(name, 19f, primary, true).apply { setPadding(0, dp(5), 0, 0) })
        intro.addView(makeText("Rincian indikator dan hasil pembacaan", 10f, muted).apply {
            setPadding(0, dp(4), 0, 0)
        })
        content.addView(intro)

        val lines = rawDetail.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toList()
        val entries = lines.mapNotNull { line ->
            val separator = line.indexOf(':')
            if (separator > 0 && separator < line.lastIndex) {
                line.substring(0, separator).trim() to line.substring(separator + 1).trim()
            } else null
        }
        val freeLines = lines.filter { line ->
            val separator = line.indexOf(':')
            separator <= 0 || separator >= line.lastIndex
        }

        // Satukan baris indikator yang berulang dan selalu tampilkan bobot
        // hasil normalisasi Stage 6 untuk faktor yang sedang aktif.
        val activeWeight = lastStage6Result?.factorWeights?.get(name)
        val displayedEntries = mutableListOf<Pair<String, String>>()
        val seenKeys = mutableSetOf<String>()
        entries.forEach { entry ->
            val key = entry.first.trim().lowercase(Locale.US)
            if (key == "bobot" || key == "bobot aktif") {
                if (activeWeight != null && "bobot" !in seenKeys) {
                    displayedEntries.add("Bobot aktif" to (String.format(Locale.US, "%.2f", activeWeight) + "%"))
                    seenKeys.add("bobot")
                }
            } else if (seenKeys.add(key)) {
                displayedEntries.add(entry)
            }
        }
        if (activeWeight != null && "bobot" !in seenKeys) {
            displayedEntries.add("Bobot aktif" to (String.format(Locale.US, "%.2f", activeWeight) + "%"))
        }

        if (displayedEntries.isNotEmpty()) {
            val indicatorCard = detailCard()
            indicatorCard.addView(makeText("INDIKATOR", 10f, cyan, true))
            displayedEntries.forEachIndexed { index, entry ->
                val row = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(0, dp(9), 0, dp(9))
                }
                row.addView(makeText(entry.first, 11f, muted), LinearLayout.LayoutParams(0, -2, 1f))
                row.addView(makeText(entry.second, 12f, primary, true).apply {
                    gravity = Gravity.END or Gravity.CENTER_VERTICAL
                    maxWidth = dp(190)
                })
                indicatorCard.addView(row)
                if (index < displayedEntries.lastIndex) indicatorCard.addView(View(this).apply {
                    setBackgroundColor(Color.rgb(43, 60, 79))
                }, LinearLayout.LayoutParams(-1, dp(1)))
            }
            content.addView(indicatorCard)
        }

        freeLines.forEach { line ->
            val note = detailCard()
            note.addView(makeText(line, 11f, primary))
            content.addView(note)
        }
        if (lines.isEmpty()) {
            val empty = detailCard()
            empty.addView(makeText("Belum ada hasil. Tekan SCAN.", 12f, muted))
            content.addView(empty)
        }

        val scroll = android.widget.ScrollView(this).apply {
            isFillViewport = false
            addView(content)
        }
        fun scrollContentHeight(view: View): Int {
            val widthSpec = View.MeasureSpec.makeMeasureSpec(
                (resources.displayMetrics.widthPixels * 0.84f).toInt(), View.MeasureSpec.AT_MOST)
            view.measure(widthSpec, View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
            return view.measuredHeight
        }
        val closeButton = Button(this).apply {
            text = "TUTUP"
            textSize = 11f
            isAllCaps = false
            setTextColor(Color.WHITE)
            minHeight = dp(44)
            minimumHeight = dp(44)
            background = GradientDrawable().apply {
                setColor(Color.rgb(8, 126, 151))
                cornerRadius = dp(10).toFloat()
            }
            stateListAnimator = null
        }
        val footer = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(dp(16), dp(8), dp(16), dp(12))
            addView(closeButton, LinearLayout.LayoutParams(-1, dp(44)))
        }
        val dialogContent = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
            addView(View(this@InternalOverlayService).apply {
                setBackgroundColor(Color.rgb(43, 60, 79))
            }, LinearLayout.LayoutParams(-1, dp(1)))
            addView(footer, LinearLayout.LayoutParams(-1, -2))
        }
        val dialog = AlertDialog.Builder(this).setTitle(name).setView(dialogContent).create()
        dialog.window?.setType(WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY)
        dialog.show()
        val dialogWidth = (resources.displayMetrics.widthPixels * 0.92f).toInt()
        val maxDialogHeight = (resources.displayMetrics.heightPixels * 0.78f).toInt()
        // Tinggi dialog mengikuti isi faktor agar tidak menyisakan ruang kosong berlebihan.
        scroll.post {
            val desiredHeight = (scrollContentHeight(content) + footer.height + dp(2))
                .coerceAtLeast(dp(220)).coerceAtMost(maxDialogHeight)
            dialog.window?.setLayout(dialogWidth, desiredHeight)
        }
        dialog.window?.setLayout(dialogWidth, -2)
        closeButton.setOnClickListener { dialog.dismiss() }
    }

    private fun updateFactorTile(name: String, result: MarketAnalysisResult?) {
        val reading = when (name) { "Trend" -> result?.trend; "Momentum" -> result?.momentum; "Price Action" -> result?.priceAction; "Support / Resistance" -> result?.supportResistance; else -> null }
        val optionalReading = lastOptionalFactorReadings[name]
        if (reading == null && optionalReading != null) {
            valueViewsUpdateOptional(name, optionalReading)
            return
        }
        val value = factorValueViews[name] ?: return
        val label = factorLabelViews[name]
        if (reading == null) {
            val count = result?.candleCount ?: 0
            val reason = when {
                result == null -> "Tidak ada hasil SCAN"
                count < 25 -> "Candle $count/25 (butuh 25)"
                result.temporaryDecision == "tidak ada candle sementara" -> "Tidak ada candle live"
                else -> "Tidak dihitung: ${result.filterReason}"
            }
            value.text = reason
            label?.text = reason
            label?.setTextColor(MUTED)
            factorProgressViews[name]?.setSplit(0f, 0f)
            factorDetails[name] = reason
            return
        }
        value.text = "BUY ${reading.buy} | SELL ${reading.sell}"
        label?.text = reading.label
        label?.setTextColor(directionColor(reading.label, reading.strength))
        factorProgressViews[name]?.setSplit(reading.buy.toFloat(), reading.sell.toFloat())
        factorDetails[name] = reading.detail + "\\nStrength: ${"%.3f".format(Locale.US, reading.strength)}" +
            "\nDampak: ${"%.4f".format(Locale.US, reading.impact)}" +
            "\nBobot: ${(reading.weight * 100).toInt()}%"
    }

    private fun valueViewsUpdateOptional(name: String, reading: FactorReading) {
        factorValueViews[name]?.text = "BUY ${reading.buy} | SELL ${reading.sell}"
        factorLabelViews[name]?.text = reading.label
        factorLabelViews[name]?.setTextColor(directionColor(reading.label, reading.strength))
        factorProgressViews[name]?.setSplit(reading.buy.toFloat(), reading.sell.toFloat())
        val weight = lastStage6Result?.factorWeights?.get(name)
        factorDetails[name] = reading.detail + "\nStrength: ${"%.3f".format(Locale.US, reading.strength)}" +
            (weight?.let { "\\nBobot aktif: ${"%.2f".format(Locale.US, it)}%" } ?: "")
    }

    private fun updateStage5CTile(name: String, reading: Stage5CReading) {
        // Hasil tetap disimpan meskipun kartu faktor sedang tidak terpasang di panel mini.
        lastStage5CReadings[name] = reading
        val shortage = reading.label == "Belum cukup candle" || reading.label == "Belum cukup data"
        factorValueViews[name]?.text = if (shortage) reading.detail else "BUY ${reading.buy} | SELL ${reading.sell}"
        factorLabelViews[name]?.text = reading.label
        factorLabelViews[name]?.setTextColor(if (shortage) MUTED else directionColor(reading.label, reading.strength))
        factorProgressViews[name]?.setSplit(reading.buy.toFloat(), reading.sell.toFloat())
        factorDetails[name] = reading.detail
    }

    private fun applyStage5A(result: MarketAnalysisResult) {
        updateFactorTile("Trend", result); updateFactorTile("Momentum", result)
        updateFactorTile("Price Action", result); updateFactorTile("Support / Resistance", result)
        marketFilterViews["status"]?.text = compactFilterStatus(result, marketStatusLabel())
        val liveAge = if (marketActive) CandleAgeClock.ageSeconds(System.currentTimeMillis(), activeCandlePeriodSeconds()) else null
        marketFilterViews["candle"]?.text = candleStatusText(result, liveAge, marketActive)
    }

    private fun candleStatusText(result: MarketAnalysisResult?, liveAge: Int?, active: Boolean): String {
        val live = if (!active) "live —" else liveAge?.let { "live ${it} dtk (jam HP)" } ?: "live —"
        val scanDecision = result?.temporaryDecision ?: "menunggu SCAN"
        return "$live • SCAN: $scanDecision"
    }

    private fun activeCandlePeriodSeconds(): Int =
        if (getSharedPreferences("internal_panel_auto_scan_settings", MODE_PRIVATE).getBoolean("enabled_m5", false)) 300 else 60

    private fun formatTimer(seconds: Int): String = "%02d:%02d".format(seconds / 60, seconds % 60)

    private fun compactFilterStatus(result: MarketAnalysisResult?, fallback: String): String {
        if (result == null) return fallback
        if (result.filterPassed) return "Lolos"
        val shortReason = when (result.filterReason) {
            "Pasar sideways" -> "sideways"
            "Volatilitas terlalu rendah" -> "vol rendah"
            "Volatilitas terlalu tinggi" -> "vol tinggi"
            "Data candle kurang" -> "data kurang"
            "timer tidak terbaca" -> "timer tidak terbaca"
            else -> result.filterReason
        }
        return "WAIT: $shortReason"
    }

    private fun saveLastScanCandlesJson(): String {
        if (lastDetectedCandles.isEmpty()) return "Gagal: belum ada data candle dari SCAN terakhir."
        if (Build.VERSION.SDK_INT < 29) return "Gagal: penyimpanan Download/BotStockity memerlukan Android 10+."
        val root = JSONObject()
        root.put("schema", "BotStockity.ScanCandles.v3")
        val packageInfo = packageManager.getPackageInfo(packageName, 0)
        root.put("apkVersionName", packageInfo.versionName ?: "tidak diketahui")
        root.put("apkVersionCode", packageInfo.versionCode.toLong())
        root.put("bitmap", JSONObject().apply { put("width", lastBitmapWidth); put("height", lastBitmapHeight) })
        root.put("chartBounds", JSONObject().apply {
            put("source", lastChartBoundsSource)
            put("top", lastChartTop)
            put("bottom", lastChartBottom)
            put("originalTop", lastBoundaryOriginalTop)
            put("originalBottom", lastBoundaryOriginalBottom)
            put("batasDiperluas", lastBoundsExpanded)
            put("nilaiBatasDiperluas", JSONObject().apply { put("top", lastChartTop); put("bottom", lastChartBottom) })
            put("left", 0)
            put("right", (lastBitmapWidth * 0.77f).toInt())
            put("coordinateSpace", "bitmap_px")
            put("fallbackReason", if (lastChartBoundsSource == "node") JSONObject.NULL else "Node timer/sumbu X tidak ditemukan lengkap; gunakan proporsi layar 21.5%-71.5%")
            put("nodeAccessMissing", JSONArray().apply { if (nodeChartTopScreen < 0) put("landmark batas atas chart"); if (nodeChartBottomScreen < 0) put("label waktu sumbu X (format mm:ss) atau landmark bawah"); if (nodeScreenWidth <= 0) put("screen_width"); if (nodeScreenHeight <= 0) put("screen_height") })
            put("screenWidth", nodeScreenWidth)
            put("screenHeight", nodeScreenHeight)
        })
        root.put("savedAt", SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ssXXX", Locale.US).format(Date()))
        root.put("scanAt", scanStartedAtIso)
        root.put("scanBuyTime", scanBuyTime)
        root.put("scanExpiryTime", scanExpiryTime)
        root.put("saveBuyTime", formatTimer(phoneCycleRemainingSeconds(activeCandlePeriodSeconds())))
        root.put("saveExpiryTime", if (pendingExpiryAt > SystemClock.elapsedRealtime()) formatTimer(((pendingExpiryAt - SystemClock.elapsedRealtime() + 999L) / 1000L).toInt().coerceIn(0, 60)) else "--:--")
        root.put("umurCandleSementaraSaatScan", lastTemporaryAgeAtScan ?: JSONObject.NULL)
        root.put("keputusanCandleSementara", lastAnalysis?.temporaryDecision ?: "tidak diketahui")
        val temporaryIncluded = lastAnalysis?.temporaryDecision?.contains("ikut") == true
        val lastFactorIndex = lastFactorCandleIndices.lastOrNull()
        val lastIsTemporary = lastFactorIndex?.let { lastDetectedCandles[it].temporary } == true
        val usableFactorIndices = lastFactorCandleIndices.filter { index -> !(lastIsTemporary && index == lastFactorIndex && !temporaryIncluded) }
        val closedPriceActionIndices = if (lastIsTemporary) usableFactorIndices.filterNot { it == lastFactorIndex } else usableFactorIndices
        val srIndices = usableFactorIndices
        root.put("timerInput", JSONObject().apply {
            put("buyTimeAtScan", scanBuyTime)
            put("expiryTimeAtScan", scanExpiryTime)
            put("buyTimerArgumentPassedToMarketAnalysis", lastBuyTimerArgument)
            put("expiryTimerArgumentAtScan", lastExpiryTimerArgument)
            put("timerArgumentAdjustmentReason", "Tidak ada penyesuaian: argumen analisis disamakan dengan snapshot timer pada detik SCAN. Properti timer terbaru sebelumnya dapat maju satu detik dari snapshot.")
            put("timerReadablePassedToMarketAnalysis", lastTimerReadableAtScan)
            put("buySecondsAtScan", parseTimerSeconds(scanBuyTime) ?: JSONObject.NULL)
            put("expirySecondsAtScan", parseTimerSeconds(scanExpiryTime) ?: JSONObject.NULL)
            put("temporaryAgeSeconds", lastAnalysis?.candleAgeSeconds ?: JSONObject.NULL)
            put("phoneClockAgeSeconds", lastTemporaryAgeAtScan ?: JSONObject.NULL)
            put("phoneClockAtScanEpochMillis", lastPhoneClockAtScanMillis ?: JSONObject.NULL)
            put("phoneClockSource", "System.currentTimeMillis; Android device clock; network time synchronization expected")
            val validityPrefs = getSharedPreferences("internal_panel_signal_validity_settings", MODE_PRIVATE)
            val timeframeKey = if (lastScanCandlePeriodSeconds == 300) "m5" else "m1"
            put("temporaryAgeLimitSeconds", validityPrefs.getInt("candle_age_seconds_$timeframeKey", 45).coerceIn(1, if (lastScanCandlePeriodSeconds == 300) 299 else 59))
            put("temporaryAgeLimitEnabled", validityPrefs.getBoolean("candle_age_enabled_$timeframeKey", true))
            put("signalExpiryCutoffEnabled", validityPrefs.getBoolean("expiry_enabled_$timeframeKey", true))
            put("signalExpiryCutoffSeconds", validityPrefs.getInt("expiry_seconds_$timeframeKey", 10).coerceIn(1, 59))
            put("validitySettingsTimeframe", timeframeKey.uppercase(Locale.US))
            put("candlePeriodSeconds", lastScanCandlePeriodSeconds)
            put("timeframeAtScan", if (lastScanCandlePeriodSeconds == 300) "M5" else "M1")
            put("temporaryAgeFormula", "M1: second_HP; M5: (minute_HP mod 5) * 60 + second_HP")
            put("temporaryAgeComparisonFormula", "phone clock: M1 second; M5 (minute mod 5) * 60 + second")
            put("temporaryThresholdSeconds", if (validityPrefs.getBoolean("candle_age_enabled_$timeframeKey", true)) validityPrefs.getInt("candle_age_seconds_$timeframeKey", 45).coerceIn(1, if (lastScanCandlePeriodSeconds == 300) 299 else 59) else 0)
            put("temporaryAgeClockBasis", "phone_local_clock")
        })
        root.put("temporaryCandleDecision", JSONObject().apply {
            val temporaryIndex = lastFactorIndex?.takeIf { lastDetectedCandles[it].temporary }
            put("detectedIndex", temporaryIndex ?: JSONObject.NULL)
            put("ageSeconds", lastAnalysis?.candleAgeSeconds ?: JSONObject.NULL)
            put("included", temporaryIncluded)
            put("decision", lastAnalysis?.temporaryDecision ?: "tidak diketahui")
            put("reason", when {
                temporaryIndex == null -> "tidak ada candle sementara"
                lastAnalysis?.candleAgeSeconds == null -> "timer tidak terbaca"
                !getSharedPreferences("internal_panel_signal_validity_settings", MODE_PRIVATE).getBoolean("candle_age_enabled_${if (lastScanCandlePeriodSeconds == 300) "m5" else "m1"}", true) -> "batas umur OFF: candle sementara diikutkan"
                temporaryIncluded -> "umur jam HP >= ${getSharedPreferences("internal_panel_signal_validity_settings", MODE_PRIVATE).getInt("candle_age_seconds_${if (lastScanCandlePeriodSeconds == 300) "m5" else "m1"}", 45).coerceIn(1, if (lastScanCandlePeriodSeconds == 300) 299 else 59)} detik"
                else -> "umur jam HP < ${getSharedPreferences("internal_panel_signal_validity_settings", MODE_PRIVATE).getInt("candle_age_seconds_${if (lastScanCandlePeriodSeconds == 300) "m5" else "m1"}", 45).coerceIn(1, if (lastScanCandlePeriodSeconds == 300) 299 else 59)} detik"
            })
        })
        root.put("jumlahCandleDipakai", JSONObject().apply { put("detected", lastDetectedCandles.size); put("filterClipped", lastFactorCandleIndices.size); put("trend", lastAnalysis?.candleCount ?: 0); put("momentum", lastAnalysis?.candleCount ?: 0); put("priceAction", lastStage5BDiagnostics["priceActionCandleCount"] ?: 0); put("supportResistance", lastStage5BDiagnostics["supportResistanceCandleCount"] ?: 0); put("candlestick", (lastStage5CDiagnostics["candlestick"] as? Map<*, *>)?.get("candleCount") ?: 0); put("bollingerEma", usableFactorIndices.size) })
        root.put("factorInputIndices", JSONObject().apply {
            put("afterClippedFilter", JSONArray(lastFactorCandleIndices))
            put("Trend", JSONArray(usableFactorIndices))
            put("Momentum", JSONArray(usableFactorIndices))
            put("PriceAction", JSONArray(closedPriceActionIndices))
            put("SupportResistance", JSONArray(srIndices))
            put("Candlestick", JSONArray(usableFactorIndices))
            put("BollingerEMA", JSONArray(usableFactorIndices))
        })
        root.put("factorAtrInputs", JSONObject().apply {
            val atrUsed: Any = lastAnalysis?.atr ?: JSONObject.NULL
            put("Trend", JSONObject().apply { put("value", atrUsed); put("source", "MarketAnalysis.evaluate ATR") })
            put("Momentum", JSONObject().apply { put("value", atrUsed); put("source", "MarketAnalysis.evaluate ATR") })
            put("PriceAction", JSONObject().apply { put("value", atrUsed); put("source", "Stage5BAnalysis.evaluate atrInput") })
            put("SupportResistance", JSONObject().apply { put("value", atrUsed); put("source", "Stage5BAnalysis.evaluate atrInput") })
            put("Candlestick", JSONObject().apply { put("value", JSONObject.NULL); put("source", "tidak menerima ATR eksternal") })
            put("BollingerEMA", JSONObject().apply { put("value", JSONObject.NULL); put("source", "ATR dihitung internal dari 14 true-range terakhir") })
        })
        root.put("market", market)
        root.put("payout", payout)
        root.put("buyTimeAtScan", scanBuyTime)
        root.put("expiryTimeAtScan", scanExpiryTime)
        root.put("atr", lastAnalysis?.atr ?: JSONObject.NULL)
        val candles = JSONArray()
        lastDetectedCandles.forEachIndexed { detectedIndex, candle ->
            candles.put(JSONObject().apply {
                put("detectedIndex", detectedIndex)
                put("usedAfterClippedFilter", detectedIndex in lastFactorCandleIndices)
                put("usedBy", JSONArray().apply {
                    if (detectedIndex in usableFactorIndices) { put("Trend"); put("Momentum"); put("Candlestick"); put("BollingerEMA") }
                    if (detectedIndex in closedPriceActionIndices) put("PriceAction")
                    if (detectedIndex in srIndices) put("SupportResistance")
                })
                put("x", candle.centerX.toDouble())
                put("direction", candle.direction)
                put("topY", candle.topY)
                put("bottomY", candle.bottomY)
                put("bodyTopY", candle.bodyTopY)
                put("bodyBottomY", candle.bodyBottomY)
                put("openY", candle.openY)
                put("closeY", candle.closeY)
                put("topYPrecise", candle.topYPrecise.takeIf { it.isFinite() } ?: candle.topY.toDouble())
                put("bottomYPrecise", candle.bottomYPrecise.takeIf { it.isFinite() } ?: candle.bottomY.toDouble())
                put("bodyTopYPrecise", candle.bodyTopYPrecise.takeIf { it.isFinite() } ?: candle.bodyTopY.toDouble())
                put("bodyBottomYPrecise", candle.bodyBottomYPrecise.takeIf { it.isFinite() } ?: candle.bodyBottomY.toDouble())
                put("openYPrecise", candle.openYPrecise.takeIf { it.isFinite() } ?: candle.openY.toDouble())
                put("closeYPrecise", candle.closeYPrecise.takeIf { it.isFinite() } ?: candle.closeY.toDouble())
                put("temporary", candle.temporary)
                put("terpotongAtas", candle.clippedTop)
                put("terpotongBawah", candle.clippedBottom)
            })
        }
        root.put("candles", candles)
        val factors = JSONObject()
        val result = lastAnalysis
        factors.put("Trend", result?.trend?.strength ?: JSONObject.NULL)
        factors.put("Momentum", result?.momentum?.strength ?: JSONObject.NULL)
        factors.put("PriceAction", result?.priceAction?.strength ?: JSONObject.NULL)
        factors.put("SupportResistance", result?.supportResistance?.strength ?: JSONObject.NULL)
        factors.put("Candlestick", (lastStage5CDiagnostics["candlestick"] as? Map<*, *>)?.get("strength") ?: JSONObject.NULL)
        factors.put("BollingerEMA", (lastStage5CDiagnostics["bollingerEma"] as? Map<*, *>)?.get("strength") ?: JSONObject.NULL)
        lastOptionalFactorReadings.forEach { (name, reading) -> factors.put(name, reading.strength) }
        root.put("factorStrengths", factors)
        root.put("selectedFactors", JSONArray(selectedFactorNames()))
        val diagnostics = JSONObject()
        result?.trendDiagnostics?.let { d -> diagnostics.put("trend", JSONObject().apply { d.forEach { (k,v) -> put(k,v) } }) }
        result?.momentumDiagnostics?.let { d -> diagnostics.put("momentum", JSONObject().apply { d.forEach { (k,v) -> put(k,v) } }) }
        diagnostics.put("stage5B", JSONObject().apply { lastStage5BDiagnostics.forEach { (k,v) -> put(k,v) } })
        diagnostics.put("stage5C", JSONObject().apply { lastStage5CDiagnostics.forEach { (k,v) -> put(k,v) } })
        diagnostics.put("optionalFactors", JSONObject().apply {
            lastOptionalFactorReadings.forEach { (name, reading) ->
                put(name, JSONObject().apply {
                    put("strength", reading.strength); put("buy", reading.buy); put("sell", reading.sell)
                    put("label", reading.label); put("detail", reading.detail)
                })
            }
        })
        root.put("diagnostics", diagnostics)
        val filename = "scan_candles_" + SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date()) + ".json"
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, filename)
            put(MediaStore.MediaColumns.MIME_TYPE, "application/json")
            put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/BotStockity")
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val uri = contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
            ?: return "Gagal membuat berkas JSON di Download/BotStockity."
        return try {
            contentResolver.openOutputStream(uri)?.bufferedWriter(Charsets.UTF_8)?.use { it.write(root.toString(2)) }
                ?: throw IllegalStateException("stream berkas tidak tersedia")
            contentResolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
            "JSON tersimpan: Download/BotStockity/$filename\nCandle: ${lastDetectedCandles.size}\nKekuatan faktor: Trend, Momentum, Price Action, Support/Resistance."
        } catch (e: Exception) {
            contentResolver.delete(uri, null, null)
            "Gagal menyimpan JSON: ${e.message ?: e.javaClass.simpleName}"
        }
    }


    private fun saveLastScanDisplay() {
        val result = lastStage6Result ?: return
        val factors = factorValueViews.keys.associateWith { name ->
            FactorDisplaySnapshot(factorValueViews[name]?.text?.toString().orEmpty(), factorLabelViews[name]?.text?.toString().orEmpty(), factorDetails[name].orEmpty())
        }
        // Bekukan sinyal dan seluruh faktor sampai batas EXP yang sebenarnya.
        // Jangan gunakan cutoff tampilan lebih awal; siklus Auto Scan menunggu EXP selesai.
        val expiryAt = if ((result.signal == "BUY" || result.signal == "SELL") && pendingExpiryAt > 0L) {
            pendingExpiryAt
        } else {
            lastScanStartedElapsed + 60_000L
        }
        lastScanDisplayState.save(LastScanDisplaySnapshot(result.signal, "%.3f".format(Locale.US, result.score), "%.1f%%".format(Locale.US, result.buy), "%.1f%%".format(Locale.US, result.difference), "%.1f%%".format(Locale.US, result.sell), result.waitReason, factors, marketFilterViews["status"]?.text?.toString() ?: compactFilterStatus(lastAnalysis, marketStatusLabel()), marketFilterViews["candle"]?.text?.toString() ?: candleStatusText(lastAnalysis, null, marketActive), captureResultText, lastScanStartedElapsed, expiryAt, scanBuyTime, scanExpiryTime, formatTimer(phoneCycleRemainingSeconds(activeCandlePeriodSeconds())), if (pendingExpiryAt > SystemClock.elapsedRealtime()) formatTimer(((pendingExpiryAt - SystemClock.elapsedRealtime() + 999L) / 1000L).toInt().coerceIn(0, 60)) else "--:--"))
        Log.i("BotStockityResultState", "saved scanId=$lastScanId expiryAt=$expiryAt factors=${factors.size}")
    }

    private fun restoreLastScanDisplay() {
        val now = SystemClock.elapsedRealtime()
        val saved = lastScanDisplayState.current(now)
        if (saved == null) { if (lastScanDisplayState.expired) showExpiredScanState(); return }
        signalValueViews["SIGNAL"]?.text = saved.signal
        signalValueViews["SCORE"]?.text = saved.score
        signalValueViews["BUY"]?.text = saved.buy
        signalValueViews["SELISIH"]?.text = saved.difference
        signalValueViews["SELL"]?.text = saved.sell
        saved.buy.removeSuffix("%").toFloatOrNull()?.let { signalProgressViews["BUY"]?.setSplit(it, 0f, GREEN) }
        saved.sell.removeSuffix("%").toFloatOrNull()?.let { signalProgressViews["SELL"]?.setSplit(0f, it, RED) }
        saved.difference.removeSuffix("%").toFloatOrNull()?.let { signalProgressViews["SELISIH"]?.setSplit(it, 0f, if (saved.buy.removeSuffix("%").toFloatOrNull().orZero() >= saved.sell.removeSuffix("%").toFloatOrNull().orZero()) GREEN else RED) }
        saved.factors.forEach { (name, item) ->
            factorValueViews[name]?.text = item.value
            factorLabelViews[name]?.text = item.label
            factorLabelViews[name]?.setTextColor(directionColor(item.label, 0.0))
            factorDetails[name] = item.detail
            val parts = Regex("BUY\\s+([0-9.]+)\\s*\\|\\s*SELL\\s+([0-9.]+)").find(item.value)
            parts?.let { factorProgressViews[name]?.setSplit(it.groupValues[1].toFloatOrNull() ?: 0f, it.groupValues[2].toFloatOrNull() ?: 0f) }
        }
        marketFilterViews["status"]?.text = saved.marketFilterStatus
        marketFilterViews["candle"]?.text = saved.marketFilterCandle
        captureResultText = saved.captureResult
        bindCaptureResult()
        val age = lastScanDisplayState.ageSeconds(now) ?: 0L
        signalReasonView?.text = (saved.reason.ifBlank { if (saved.signal == "WAIT") "WAIT" else "Faktor searah ${saved.signal}" }) + " • SCAN ${age} dtk lalu"
        refreshCompactBar()
    }

    private fun showResetScanState() {
        lastStage6Result = null
        signalValueViews["SIGNAL"]?.text = "RESET"
        listOf("SCORE", "BUY", "SELISIH", "SELL").forEach { signalValueViews[it]?.text = "—" }
        signalReasonView?.text = "Hasil SCAN direset"
        factorValueViews.keys.forEach { name -> factorValueViews[name]?.text = "Belum dipindai"; factorLabelViews[name]?.text = "Belum dipindai"; factorDetails[name] = "Belum ada hasil. Tekan SCAN." }
        marketFilterViews["status"]?.text = "Belum dipindai"
        marketFilterViews["candle"]?.text = "Belum dipindai"
        captureResultText = "Hasil SCAN direset"
        captureBitmap?.takeUnless { it.isRecycled }?.recycle(); captureBitmap = null
        bindCaptureResult()
        refreshCompactBar()
    }

    private fun isLastScanDisplayExpired(): Boolean {
        lastScanDisplayState.current(SystemClock.elapsedRealtime())
        return lastScanDisplayState.expired
    }

    private fun showExpiredMarketFilterState() {
        marketFilterViews["status"]?.text = "Hasil kedaluwarsa"
        marketFilterViews["candle"]?.text = "Silakan SCAN ulang"
    }

    private fun showExpiredScanState() {
        lastStage6Result = null
        signalValueViews["SIGNAL"]?.text = "KEDALUWARSA"
        listOf("SCORE", "BUY", "SELISIH", "SELL").forEach { signalValueViews[it]?.text = "—" }
        signalReasonView?.text = "Hasil SCAN kedaluwarsa"
        factorValueViews.keys.forEach { name -> factorValueViews[name]?.text = "Hasil kedaluwarsa"; factorLabelViews[name]?.text = "Silakan SCAN ulang" }
        marketFilterViews["status"]?.text = "Hasil kedaluwarsa"
        marketFilterViews["candle"]?.text = "Silakan SCAN ulang"
        captureResultText = "Hasil SCAN kedaluwarsa • silakan SCAN ulang"
        bindCaptureResult()
        refreshCompactBar()
    }

    private fun refreshLastScanDisplayAge() {
        val now = SystemClock.elapsedRealtime()
        val saved = lastScanDisplayState.current(now)
        if (saved == null) { if (lastScanDisplayState.expired) showExpiredScanState(); return }
        val age = lastScanDisplayState.ageSeconds(now) ?: return
        val reason = saved.reason.ifBlank { if (saved.signal == "WAIT") "WAIT" else "Faktor searah ${saved.signal}" }
        signalReasonView?.text = "$reason • SCAN ${age} dtk lalu"
        refreshCompactBar()
    }
    private fun playSignalAlert(signal: String) {
        if (signal != "BUY" && signal != "SELL") return
        val prefs = getSharedPreferences("internal_panel_auto_scan_settings", MODE_PRIVATE)
        if (!prefs.getBoolean("signal_sound_enabled", true)) return
        try {
            if (signalToneGenerator == null) {
                signalToneGenerator = ToneGenerator(AudioManager.STREAM_NOTIFICATION, 85)
            }
            val tone = if (signal == "BUY") ToneGenerator.TONE_PROP_ACK else ToneGenerator.TONE_PROP_BEEP
            signalToneGenerator?.startTone(tone, 450)
        } catch (e: Exception) {
            Log.w("BotStockitySignalSound", "Nada sinyal gagal diputar: ${e.message}")
        }
    }

    private fun updateSignalViews() {
        val r = lastStage6Result ?: return
        val signalView = signalValueViews["SIGNAL"]
        signalView?.text = r.signal
        // Warna hanya presentasi dari hasil yang sudah diputuskan Stage 6.
        signalView?.setTextColor(when (r.signal) {
            "BUY" -> GREEN
            "SELL" -> RED
            else -> Color.rgb(245, 194, 76)
        })
        signalView?.animate()?.cancel()
        signalView?.scaleX = 1f
        signalView?.scaleY = 1f
        signalView?.animate()?.scaleX(1.04f)?.scaleY(1.04f)?.setDuration(110L)?.withEndAction {
            signalView.animate().scaleX(1f).scaleY(1f).setDuration(130L).start()
        }?.start()
        signalValueViews["SCORE"]?.text = "%.3f".format(Locale.US, r.score)
        signalValueViews["BUY"]?.text = "%.1f%%".format(Locale.US, r.buy)
        signalValueViews["SELISIH"]?.text = "%.1f%%".format(Locale.US, r.difference)
        signalValueViews["SELL"]?.text = "%.1f%%".format(Locale.US, r.sell)
        signalProgressViews["BUY"]?.setSplit(r.buy.toFloat(), 0f, GREEN)
        signalProgressViews["SELL"]?.setSplit(0f, r.sell.toFloat(), RED)
        signalProgressViews["SELISIH"]?.setSplit(kotlin.math.abs(r.difference).toFloat(), 0f, when { r.buy > r.sell -> GREEN; r.sell > r.buy -> RED; else -> MUTED })
        val directionLabel = if (r.signal == "BUY") "BUY" else "SELL"
        val alignedCount = if (r.signal == "BUY") r.buyAlignedFactors else r.sellAlignedFactors
        signalReasonView?.text = if (r.signal == "WAIT") r.waitReason else
            "Faktor searah $directionLabel: $alignedCount/${selectedFactorNames().size}"
        if (!expanded) refreshCompactBar()
    }

    private fun Float?.orZero(): Float = this ?: 0f

    private fun directionColor(label: String, strength: Double): Int {
        val normalized = label.lowercase(Locale.US)
        return when {
            normalized.contains("bullish") || normalized.contains("buy") -> GREEN
            normalized.contains("bearish") || normalized.contains("sell") -> RED
            strength > 0.0 -> GREEN
            strength < 0.0 -> RED
            else -> MUTED
        }
    }

    private inner class SplitProgressView(context: Context) : View(context) {
        private val backgroundPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(65, 155, 170, 190) }
        private val buyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = GREEN }
        private val sellPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = RED }
        private val rect = RectF()
        private var buyFraction = 0f
        private var sellFraction = 0f
        private var singleColor = GREEN
        private var animator: ValueAnimator? = null
        fun setSplit(buy: Float, sell: Float, single: Int? = null) {
            val nextBuy = (buy / 100f).coerceIn(0f, 1f)
            val nextSell = (sell / 100f).coerceIn(0f, 1f)
            singleColor = single ?: GREEN
            animator?.cancel()
            val fromBuy = buyFraction; val fromSell = sellFraction
            animator = ValueAnimator.ofFloat(0f, 1f).apply {
                duration = 220L
                addUpdateListener { animation ->
                    val t = animation.animatedValue as Float
                    buyFraction = fromBuy + (nextBuy - fromBuy) * t
                    sellFraction = fromSell + (nextSell - fromSell) * t
                    invalidate()
                }
                start()
            }
        }
        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val radius = height / 2f
            rect.set(0f, 0f, width.toFloat(), height.toFloat())
            canvas.drawRoundRect(rect, radius, radius, backgroundPaint)
            val total = (buyFraction + sellFraction).coerceAtMost(1f)
            if (total <= 0f) return
            if (sellFraction <= 0f) {
                rect.set(0f, 0f, width * buyFraction, height.toFloat())
                buyPaint.color = singleColor
                canvas.drawRoundRect(rect, radius, radius, buyPaint)
            } else {
                val split = width * buyFraction
                rect.set(0f, 0f, split, height.toFloat())
                canvas.drawRoundRect(rect, radius, radius, buyPaint)
                rect.set(split, 0f, (split + width * sellFraction).coerceAtMost(width.toFloat()), height.toFloat())
                canvas.drawRoundRect(rect, radius, radius, sellPaint)
            }
        }
    }

    private fun parsePriceValue(raw: String): Double? {
        var value = raw.trim().replace(Regex("[^0-9,.-]"), "")
        if (value.isBlank()) return null
        val comma = value.lastIndexOf(',')
        val dot = value.lastIndexOf('.')
        value = when {
            comma >= 0 && dot >= 0 && comma > dot -> value.replace(".", "").replace(',', '.')
            comma >= 0 && dot >= 0 -> value.replace(",", "")
            comma >= 0 -> value.replace(',', '.')
            else -> value
        }
        return value.toDoubleOrNull()?.takeIf { it.isFinite() && it > 0.0 }
    }

    private fun signalLogFile() = File(filesDir, "internal_stockity_signal_log.csv")

    // CSV INTERNAL memakai skema kanonis yang sama persis dengan EKSTERNAL v2.
    private val signalCsvLegacyHeader = listOf(
        "eventType", "scanId", "time", "apkVersion", "market", "payout",
        "trend", "priceAction", "supportResistance", "momentum", "candlestick", "bollingerEma",
        "score", "signal", "waitReason", "buyTime", "expiryTime", "entryPrice", "entryPriceReason",
        "outcome", "outcomeMode", "expiryPrice", "payoutReference", "payoutLatest",
        "candleAgePhoneSeconds", "stockityTimerAgeComparisonSeconds", "candleAgeDifferenceSeconds",
        "candleAgeTimeframe", "phoneClockAtScan", "rsi14", "macd12269", "stochastic1433", "adx14", "activeFactors"
    )
    private val signalCsvHeaderV2 = listOf(
        "schemaVersion", "eventType", "scanId", "time", "apkVersion", "market", "payout",
        "strategyName", "configId", "activeFactors", "marketRegime", "marketFilterEnabled",
        "marketFilterStatus", "marketFilterReason", "minimumDifferencePoints", "sidewaysFilterEnabled",
        "minimumBuyTimeEnabled", "minimumBuyTimeSeconds", "timeframe", "trend", "priceAction", "supportResistance", "momentum", "candlestick", "bollingerEma",
        "rsi14", "macd12269", "stochastic1433", "adx14", "factorReadingsJson",
        "score", "signal", "waitReason", "buyTime", "expiryTime", "entryPrice", "entryPriceReason",
        "payoutReference", "payoutLatest", "outcome", "outcomeMode", "expiryPrice",
        "candleAgePhoneSeconds", "stockityTimerAgeComparisonSeconds", "candleAgeDifferenceSeconds",
        "candleAgeTimeframe", "phoneClockAtScan"
    )

    private fun parseSignalCsvRows(source: String): List<List<String>> {
        val rows = mutableListOf<List<String>>()
        var row = mutableListOf<String>()
        val field = StringBuilder()
        var quoted = false
        var i = 0
        while (i < source.length) {
            val ch = source[i]
            when {
                ch == '"' && quoted && i + 1 < source.length && source[i + 1] == '"' -> { field.append('"'); i++ }
                ch == '"' -> quoted = !quoted
                ch == ',' && !quoted -> { row.add(field.toString()); field.setLength(0) }
                (ch == '\n' || ch == '\r') && !quoted -> {
                    if (ch == '\r' && i + 1 < source.length && source[i + 1] == '\n') i++
                    row.add(field.toString()); field.setLength(0)
                    if (row.any { it.isNotEmpty() }) rows.add(row.toList())
                    row.clear()
                }
                else -> field.append(ch)
            }
            i++
        }
        if (field.isNotEmpty() || row.isNotEmpty()) {
            row.add(field.toString())
            if (row.any { it.isNotEmpty() }) rows.add(row.toList())
        }
        return rows
    }

    private fun internalStrategyName(active: List<String>): String =
        favoriteFactorStrategies().firstOrNull { it.factors == active }?.name ?: "Custom"

    private fun internalFactorReadingsJson(): String {
        val root = JSONObject()
        lastStage5CReadings.forEach { (name, reading) ->
            root.put(name, JSONObject().apply {
                put("strength", reading.strength); put("buy", reading.buy); put("sell", reading.sell)
                put("weight", reading.weight); put("detail", reading.detail)
                put("diagnostics", JSONObject(reading.diagnostics))
            })
        }
        lastOptionalFactorReadings.forEach { (name, reading) ->
            root.put(name, JSONObject().apply {
                put("strength", reading.strength); put("buy", reading.buy); put("sell", reading.sell)
                put("weight", reading.weight); put("detail", reading.detail)
            })
        }
        return root.toString()
    }

    private fun canonicalSignalCsvRow(values: List<String>): List<String> {
        val legacy = signalCsvLegacyHeader.mapIndexed { index, key -> key to values.getOrNull(index).orEmpty() }.toMap()
        val active = selectedFactorNames()
        val timeframe = if (lastScanCandlePeriodSeconds == 300) "M5" else "M1"
        val filterReason = lastAnalysis?.filterReason.orEmpty()
        val minimumBuyTimeEnabled = isMinimumBuyTimeEnabled()
        val minimumBuyTimeSeconds = minimumBuyTimeSeconds()
        val configSnapshot = listOf(active.joinToString("|"), minimumSignalDifferencePoints().toString(),
            isSidewaysFilterEnabled().toString(), minimumBuyTimeEnabled.toString(), minimumBuyTimeSeconds.toString(),
            timeframe).joinToString(";")
        val extras = mapOf(
            "schemaVersion" to "2",
            "strategyName" to if (legacy["eventType"] == "OUTCOME") "" else internalStrategyName(active),
            "configId" to "cfg-" + Integer.toHexString(configSnapshot.hashCode()),
            "activeFactors" to active.joinToString("|"),
            "marketRegime" to marketRegimeLabel().removePrefix("KONDISI: ").trim(),
            "marketFilterEnabled" to isSidewaysFilterEnabled().toString(),
            "marketFilterStatus" to filterReason,
            "marketFilterReason" to filterReason,
            "minimumDifferencePoints" to minimumSignalDifferencePoints().toString(),
            "sidewaysFilterEnabled" to isSidewaysFilterEnabled().toString(),
            "minimumBuyTimeEnabled" to minimumBuyTimeEnabled.toString(),
            "minimumBuyTimeSeconds" to minimumBuyTimeSeconds.toString(),
            "timeframe" to timeframe,
            "rsi14" to lastOptionalFactorReadings["RSI (14)"]?.strength?.toString().orEmpty(),
            "macd12269" to lastOptionalFactorReadings["MACD (12,26,9)"]?.strength?.toString().orEmpty(),
            "stochastic1433" to lastOptionalFactorReadings["Stochastic (14,3,3)"]?.strength?.toString().orEmpty(),
            "adx14" to lastOptionalFactorReadings["ADX (14)"]?.strength?.toString().orEmpty(),
            "factorReadingsJson" to if (legacy["eventType"] == "OUTCOME") "" else internalFactorReadingsJson(),
            "candleAgePhoneSeconds" to (lastTemporaryAgeAtScan?.toString() ?: ""),
            // INTERNAL memakai jam HP; tidak ada pembacaan timer Stockity untuk dibandingkan.
            "stockityTimerAgeComparisonSeconds" to "",
            "candleAgeDifferenceSeconds" to "",
            "candleAgeTimeframe" to timeframe,
            "phoneClockAtScan" to (lastPhoneClockAtScanMillis?.let {
                SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US).format(Date(it))
            } ?: "")
        )
        return signalCsvHeaderV2.map { key -> extras[key] ?: legacy[key].orEmpty() }
    }

    private fun appendSignalCsv(values: List<String>) {
        try {
            val file = signalLogFile()
            if (file.exists() && file.length() > 0L) {
                val existing = parseSignalCsvRows(file.readText(Charsets.UTF_8))
                if (existing.isNotEmpty() && existing.first() != signalCsvHeaderV2) {
                    val oldHeader = existing.first()
                    val migrated = existing.drop(1).map { row ->
                        val mapped = mutableMapOf<String, String>().apply {
                            oldHeader.forEachIndexed { index, key -> put(key, row.getOrNull(index) ?: "") }
                        }
                        // CSV lama INTERNAL: SCAN gagal/OUTCOME pernah kehilangan dua kolom payout,
                        // sehingga kolom umur candle dan seterusnya bergeser dua posisi ke kiri.
                        if (oldHeader == signalCsvLegacyHeader && row.size == 32) {
                            mapped["payoutReference"] = ""
                            mapped["payoutLatest"] = ""
                            mapped["candleAgePhoneSeconds"] = row.getOrNull(22) ?: ""
                            mapped["stockityTimerAgeComparisonSeconds"] = row.getOrNull(23) ?: ""
                            mapped["candleAgeDifferenceSeconds"] = row.getOrNull(24) ?: ""
                            mapped["candleAgeTimeframe"] = row.getOrNull(25) ?: ""
                            mapped["phoneClockAtScan"] = row.getOrNull(26) ?: ""
                            mapped["rsi14"] = row.getOrNull(27) ?: ""
                            mapped["macd12269"] = row.getOrNull(28) ?: ""
                            mapped["stochastic1433"] = row.getOrNull(29) ?: ""
                            mapped["adx14"] = row.getOrNull(30) ?: ""
                            mapped["activeFactors"] = row.getOrNull(31) ?: ""
                        }
                        val converted = signalCsvHeaderV2.map { key ->
                            when (key) {
                                "schemaVersion" -> if (oldHeader.contains("schemaVersion")) mapped[key].orEmpty() else "1"
                                else -> mapped[key].orEmpty()
                            }
                        }
                        Stage6Engine.csvRow(converted)
                    }
                    file.writeText(Stage6Engine.csvRow(signalCsvHeaderV2) + "\n" +
                        if (migrated.isEmpty()) "" else migrated.joinToString("\n", postfix = "\n"), Charsets.UTF_8)
                }
            }
            if (!file.exists() || file.length() == 0L) {
                file.writeText(Stage6Engine.csvRow(signalCsvHeaderV2) + "\n", Charsets.UTF_8)
            }
            val period = lastScanCandlePeriodSeconds
            val phoneAge = lastTemporaryAgeAtScan?.toString() ?: ""
            val clockAtScan = lastPhoneClockAtScanMillis?.let {
                SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US).format(Date(it))
            } ?: ""
            val optionalValues = if (values.firstOrNull() == "SCAN") {
                listOf("RSI (14)", "MACD (12,26,9)", "Stochastic (14,3,3)", "ADX (14)")
                    .map { lastOptionalFactorReadings[it]?.strength?.toString().orEmpty() }
            } else listOf("", "", "", "")
            val activeFactors = if (values.firstOrNull() == "SCAN") selectedFactorNames().joinToString("|") else ""
            val legacyValues = values + listOf(phoneAge, "", "", if (period == 300) "M5" else "M1", clockAtScan) +
                optionalValues + activeFactors
            openFileOutput(file.name, MODE_APPEND).bufferedWriter(Charsets.UTF_8).use {
                it.appendLine(Stage6Engine.csvRow(canonicalSignalCsvRow(legacyValues)))
            }
        } catch (e: Exception) {
            Log.e("BotStockitySignalLog", "Gagal menulis CSV sinyal", e)
        }
    }

    private fun recordRejectedScan(reason: String) {
        lastTemporaryAgeAtScan = null
        lastPhoneClockAtScanMillis = null
        val logMarket = if (marketActive) market else "UNKNOWN"
        val logPayout = if (marketActive) payout else "--"
        val waitReason = "SCAN gagal: $reason"
        lastStage6Result = Stage6Result(0.0, 50.0, 50.0, 0.0, "WAIT", waitReason, 0, 0, 0)
        updateSignalViews()
        val version = packageManager.getPackageInfo(packageName, 0).versionName ?: "tidak diketahui"
        appendSignalCsv(listOf(
            "SCAN", lastScanId, scanStartedAtIso, version, logMarket, logPayout,
            "", "", "", "", "", "", "", "WAIT", waitReason, scanBuyTime, scanExpiryTime,
            "", lastScanPriceReason, "", "", "", payoutReference(logMarket), logPayout
        ))
        val prefs = getSharedPreferences("internal_panel_stockity_signal_stats", MODE_PRIVATE)
        val markets = prefs.getStringSet("markets", emptySet())?.toMutableSet() ?: mutableSetOf()
        if (logMarket.isNotBlank()) markets.add(logMarket)
        val edit = prefs.edit().putStringSet("markets", markets)
            .putInt("global:WAIT", prefs.getInt("global:WAIT", 0) + 1)
        if (logMarket.isNotBlank()) {
            edit.putString("payout:$logMarket", logPayout)
                .putInt("market:$logMarket:WAIT", prefs.getInt("market:$logMarket:WAIT", 0) + 1)
        }
        edit.apply()
    }

    private fun recordSignalScan(strengths: List<Double>, result: Stage6Result) {
        val version = packageManager.getPackageInfo(packageName, 0).versionName ?: "tidak diketahui"
        appendSignalCsv(listOf(
            "SCAN", lastScanId, scanStartedAtIso, version, csvMarketName(), payout,
            *strengths.map { it.toString() }.toTypedArray(),
            result.score.toString(), result.signal, result.waitReason, scanBuyTime, scanExpiryTime,
            lastScanPrice?.toString() ?: "", lastScanPriceReason, "", "", "", payoutReference(), payout
        ))
        val prefs = getSharedPreferences("internal_panel_stockity_signal_stats", MODE_PRIVATE)
        val markets = prefs.getStringSet("markets", emptySet())?.toMutableSet() ?: mutableSetOf()
        markets.add(market)
        prefs.edit().putStringSet("markets", markets)
            .putString("payout:$market", payout)
            .putInt("global:BUY", prefs.getInt("global:BUY", 0) + if (result.signal == "BUY") 1 else 0)
            .putInt("global:SELL", prefs.getInt("global:SELL", 0) + if (result.signal == "SELL") 1 else 0)
            .putInt("global:WAIT", prefs.getInt("global:WAIT", 0) + if (result.signal == "WAIT") 1 else 0)
            .putInt("market:$market:BUY", prefs.getInt("market:$market:BUY", 0) + if (result.signal == "BUY") 1 else 0)
            .putInt("market:$market:SELL", prefs.getInt("market:$market:SELL", 0) + if (result.signal == "SELL") 1 else 0)
            .putInt("market:$market:WAIT", prefs.getInt("market:$market:WAIT", 0) + if (result.signal == "WAIT") 1 else 0)
            .apply()
        // Setiap SCAN baru menyegarkan snapshot candle; evaluasi sinyal lama
        // yang EXP-nya sudah selesai sebelum membuat sinyal valid berikutnya.
        archiveExpiredSignalBeforeReplacement()
        if (result.signal == "BUY" || result.signal == "SELL") {
            pendingSignal = result.signal
            pendingScanId = lastScanId
            pendingMarket = market
            pendingPayout = payout
            pendingEntryPrice = lastScanPrice
            // Sinyal valid yang terdeteksi sebelum pergantian candle disiapkan
            // untuk candle berikutnya. Awal masa berlaku sinyal dan EXP harus
            // tepat bersamaan pada batas candle berdasarkan jam HP.
            val prefs = getSharedPreferences("internal_panel_auto_scan_settings", MODE_PRIVATE)
            val periodSeconds = if (prefs.getBoolean("enabled_m5", false)) 300 else 60
            val nowWall = System.currentTimeMillis()
            val nowElapsed = SystemClock.elapsedRealtime()
            val remainder = Math.floorMod(nowWall / 1000L, periodSeconds.toLong()).toInt()
            val secondsToEntry = if (remainder == 0) 0 else periodSeconds - remainder
            pendingEntryStartAt = nowElapsed + secondsToEntry * 1000L
            pendingEntryStartWallAt = nowWall + secondsToEntry * 1000L
            pendingExpiryAt = pendingEntryStartAt + 60_000L
            pendingExpiryWallAt = pendingEntryStartWallAt + 60_000L
            pendingManualReady = false
            pendingOutcomeRecorded = false
            persistPendingSignal()
        }
    }

    private fun persistPendingSignal() {
        if (pendingSignal != "BUY" && pendingSignal != "SELL") return
        pendingOutcomePrefs.edit()
            .putString("scan_id", pendingScanId)
            .putString("signal", pendingSignal)
            .putString("market", pendingMarket)
            .putString("payout", pendingPayout)
            .putString("entry_price", pendingEntryPrice?.toString().orEmpty())
            .putLong("entry_start_wall", pendingEntryStartWallAt)
            .putLong("expiry_wall", pendingExpiryWallAt)
            .putBoolean("manual_ready", pendingManualReady)
            .putBoolean("manual_only", pendingManualOnly)
            .commit()
    }

    private fun restorePendingSignal() {
        val savedSignal = pendingOutcomePrefs.getString("signal", null)
            ?.uppercase(Locale.US)?.takeIf { it == "BUY" || it == "SELL" } ?: return
        pendingScanId = pendingOutcomePrefs.getString("scan_id", "").orEmpty()
        pendingSignal = savedSignal
        pendingMarket = pendingOutcomePrefs.getString("market", "").orEmpty()
        pendingPayout = pendingOutcomePrefs.getString("payout", "").orEmpty()
        pendingEntryPrice = pendingOutcomePrefs.getString("entry_price", "")
            ?.toDoubleOrNull()?.takeIf { it.isFinite() && it > 0.0 }
        pendingEntryStartWallAt = pendingOutcomePrefs.getLong("entry_start_wall", 0L)
        pendingExpiryWallAt = pendingOutcomePrefs.getLong("expiry_wall", 0L)
        val nowWall = System.currentTimeMillis()
        val nowElapsed = SystemClock.elapsedRealtime()
        pendingEntryStartAt = if (pendingEntryStartWallAt > nowWall) {
            nowElapsed + (pendingEntryStartWallAt - nowWall)
        } else nowElapsed
        pendingExpiryAt = if (pendingExpiryWallAt > nowWall) {
            nowElapsed + (pendingExpiryWallAt - nowWall)
        } else nowElapsed
        // Setelah layanan dimulai ulang melewati waktu EXP, harga saat ini bukan
        // bukti harga tepat pada expiry. Minta konfirmasi manual, jangan menebak.
        pendingManualOnly = pendingOutcomePrefs.getBoolean("manual_only", false) ||
            pendingExpiryWallAt <= nowWall || pendingEntryPrice == null
        pendingManualReady = pendingOutcomePrefs.getBoolean("manual_ready", false) || pendingManualOnly
        pendingOutcomeRecorded = false
        Log.i("BotStockityOutcome", "Pulihkan sinyal tertunda scanId=$pendingScanId signal=$pendingSignal expiryWall=$pendingExpiryWallAt manual=$pendingManualReady")
    }

    private fun clearPendingSignal() {
        pendingOutcomePrefs.edit().clear().commit()
        pendingScanId = ""
        pendingSignal = null
        pendingMarket = ""
        pendingPayout = ""
        pendingEntryPrice = null
        pendingManualReady = false
        pendingEntryStartAt = 0L
        pendingExpiryAt = 0L
        pendingEntryStartWallAt = 0L
        pendingExpiryWallAt = 0L
        pendingManualOnly = false
        pendingOutcomeRecorded = false
    }

    private fun isAnalysisLocked(): Boolean {
        // Kunci hanya selama masa sinyal aktif sampai EXP selesai.
        // Setelah EXP, hasil tetap menunggu input manual tetapi Auto Scan boleh lanjut.
        if (pendingSignal != "BUY" && pendingSignal != "SELL") return false
        if (pendingOutcomeRecorded) return false
        return pendingExpiryAt > 0L && SystemClock.elapsedRealtime() < pendingExpiryAt
    }

    private fun archiveExpiredSignalBeforeReplacement() {
        val signal = pendingSignal ?: return
        if ((signal != "BUY" && signal != "SELL") ||
            pendingExpiryAt <= 0L ||
            SystemClock.elapsedRealtime() < pendingExpiryAt ||
            pendingOutcomeRecorded) return

        // Jika SCAN baru datang setelah masa konfirmasi berakhir, biarkan baris
        // SCAN lama tanpa OUTCOME. PerformanceAnalysis menghitungnya sebagai
        // BELUM TERKLASIFIKASI. Hapus hanya status pending agar sinyal baru
        // dapat mengambil tempat; data CSV lama tetap utuh.
        Log.i("BotStockityOutcome", "Sinyal $signal scanId=$pendingScanId tidak dikonfirmasi; dipindah ke BELUM TERKLASIFIKASI.")
        clearPendingSignal()
    }

    private fun calculateEntryCloseOutcome(signal: String, entry: Double, close: Double): String = when {
        close == entry -> "BATAL"
        signal == "BUY" && close > entry -> "MENANG"
        signal == "BUY" && close < entry -> "KALAH"
        signal == "SELL" && close < entry -> "MENANG"
        signal == "SELL" && close > entry -> "KALAH"
        else -> "BATAL"
    }

    private fun checkPendingSignalExpiry() {
        if (pendingSignal == null || pendingOutcomeRecorded) return
        if (pendingExpiryAt <= 0L) return
        if (SystemClock.elapsedRealtime() < pendingExpiryAt) return
        if (!pendingManualReady) {
            pendingManualReady = true
            pendingManualOnly = true
            persistPendingSignal()
            Log.i("BotStockityOutcome", "EXP selesai; hasil menunggu manual. Auto Scan dibuka kembali.")
        }
    }

    private fun recordSignalOutcome(outcome: String, mode: String, expiryPrice: Double? = null) {
        if (pendingOutcomeRecorded || pendingSignal == null) return
        val time = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ssXXX", Locale.US).format(Date())
        val version = packageManager.getPackageInfo(packageName, 0).versionName ?: "tidak diketahui"
        appendSignalCsv(listOf(
            "OUTCOME", pendingScanId, time, version, pendingMarket, pendingPayout,
            "", "", "", "", "", "", "", pendingSignal ?: "", "", "", "",
            pendingEntryPrice?.toString() ?: "", "", outcome, mode, expiryPrice?.toString() ?: "",
            payoutReference(pendingMarket), pendingPayout
        ))
        val prefs = getSharedPreferences("internal_panel_stockity_signal_stats", MODE_PRIVATE)
        val key = when (outcome) { "MENANG" -> "win"; "KALAH" -> "loss"; else -> "cancel" }
        prefs.edit().putInt("market:$pendingMarket:$key", prefs.getInt("market:$pendingMarket:$key", 0) + 1).apply()
        pendingOutcomeRecorded = true
        val signal = pendingSignal ?: ""
        val comparison = if (expiryPrice != null && pendingEntryPrice != null) {
            val relation = when {
                expiryPrice > pendingEntryPrice!! -> "CLOSE lebih tinggi dari ENTRY"
                expiryPrice < pendingEntryPrice!! -> "CLOSE lebih rendah dari ENTRY"
                else -> "CLOSE sama dengan ENTRY"
            }
            "$signal • $relation • $mode"
        } else "$signal • $mode"
        lastOutcomeDisplay = "$outcome • $comparison"
        signalReasonView?.text = "HASIL: $lastOutcomeDisplay"
        pendingSignal = null
        pendingManualReady = false
        clearPendingSignal()
    }

    private var activeSignalDialog: AlertDialog? = null
    private fun dialogSafeDismiss() { activeSignalDialog?.dismiss(); activeSignalDialog = null }

    private data class InternalSignalSummary(
        val totalSignals: Int, val wins: Int, val losses: Int, val cancelled: Int, val unclassified: Int
    )

    private fun readInternalSignalSummary(): InternalSignalSummary {
        return try {
            val file = signalLogFile()
            if (!file.exists() || file.length() == 0L) return InternalSignalSummary(0, 0, 0, 0, 0)
            val source = file.readText(Charsets.UTF_8)
            val rows = mutableListOf<List<String>>()
            val row = mutableListOf<String>()
            val field = StringBuilder()
            var quoted = false
            var i = 0
            while (i < source.length) {
                val ch = source[i]
                when {
                    ch == '"' && quoted && i + 1 < source.length && source[i + 1] == '"' -> { field.append('"'); i++ }
                    ch == '"' -> quoted = !quoted
                    ch == ',' && !quoted -> { row.add(field.toString()); field.setLength(0) }
                    (ch == '\n' || ch == '\r') && !quoted -> {
                        if (ch == '\r' && i + 1 < source.length && source[i + 1] == '\n') i++
                        row.add(field.toString()); field.setLength(0)
                        if (row.any { it.isNotEmpty() }) rows.add(row.toList())
                        row.clear()
                    }
                    else -> field.append(ch)
                }
                i++
            }
            if (field.isNotEmpty() || row.isNotEmpty()) { row.add(field.toString()); if (row.any { it.isNotEmpty() }) rows.add(row.toList()) }
            val header = rows.firstOrNull()?.mapIndexed { index, name -> name.trim() to index }?.toMap().orEmpty()
            fun value(record: List<String>, key: String) = header[key]?.let { record.getOrNull(it).orEmpty().trim() }.orEmpty()
            val outcomes = linkedMapOf<String, String>()
            val scans = linkedSetOf<String>()
            rows.drop(1).forEach { record ->
                val id = value(record, "scanId")
                when (value(record, "eventType").uppercase(Locale.US)) {
                    "SCAN" -> if (value(record, "signal").uppercase(Locale.US) in setOf("BUY", "SELL") && id.isNotBlank()) scans.add(id)
                    "OUTCOME" -> {
                        val outcome = value(record, "outcome").uppercase(Locale.US)
                        if (id.isNotBlank() && outcome in setOf("MENANG", "KALAH", "BATAL", "WIN", "LOSS")) {
                            outcomes[id] = when (outcome) { "WIN" -> "MENANG"; "LOSS" -> "KALAH"; else -> outcome }
                        }
                    }
                }
            }
            val wins = scans.count { outcomes[it] == "MENANG" }
            val losses = scans.count { outcomes[it] == "KALAH" }
            val cancelled = scans.count { outcomes[it] == "BATAL" }
            InternalSignalSummary(scans.size, wins, losses, cancelled,
                (scans.size - wins - losses - cancelled).coerceAtLeast(0))
        } catch (e: Exception) {
            Log.e("BotStockityStats", "Gagal membaca ringkasan hasil INTERNAL", e)
            InternalSignalSummary(0, 0, 0, 0, 0)
        }
    }

    private fun showSignalDialog() {
        val result = lastStage6Result
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(8), dp(18), dp(10))
        }
        fun heading(value: String) = TextView(this).apply {
            text = value
            textSize = 11f
            setTextColor(CYAN)
            typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.BOLD)
            letterSpacing = 0.08f
            includeFontPadding = false
        }
        fun panel(): LinearLayout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(13), dp(12), dp(13), dp(12))
            background = GradientDrawable().apply {
                setColor(Color.rgb(22, 36, 54))
                cornerRadius = dp(13).toFloat()
                setStroke(dp(1), Color.rgb(47, 70, 94))
            }
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10) }
        }
        val statusCard = panel()
        statusCard.addView(heading("STATUS HASIL SCAN"))
        fun signalMetricRow(items: List<Triple<String, String, Int>>) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                setPadding(0, dp(9), 0, 0)
            }
            items.forEachIndexed { index, item ->
                val tile = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding(dp(10), dp(10), dp(7), dp(10))
                    background = GradientDrawable().apply {
                        setColor(Color.rgb(30, 49, 70))
                        cornerRadius = dp(10).toFloat()
                    }
                    addView(text(item.second, 18, item.third).apply {
                        typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.BOLD)
                    })
                    addView(text(item.first, 9, MUTED).apply { setPadding(0, dp(4), 0, 0) })
                }
                row.addView(tile, LinearLayout.LayoutParams(0, -2, 1f).apply {
                    if (index < items.lastIndex) marginEnd = dp(6)
                })
            }
            statusCard.addView(row)
        }
        val signalName = result?.signal ?: "WAIT"
        val signalColor = when (signalName.uppercase(Locale.US)) {
            "BUY" -> GREEN
            "SELL" -> RED
            else -> Color.rgb(255, 199, 92)
        }
        val signalBadge = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(11), dp(9), dp(11), dp(9))
            background = GradientDrawable().apply {
                setColor(Color.rgb(29, 46, 68))
                cornerRadius = dp(10).toFloat()
            }
            addView(text("SIGNAL", 10, MUTED).apply { letterSpacing = 0.08f },
                LinearLayout.LayoutParams(0, -2, 1f))
            addView(text(signalName, 17, signalColor).apply {
                typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.BOLD)
            })
        }
        statusCard.addView(signalBadge, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(9) })
        run {
            val summary = readInternalSignalSummary()
            signalMetricRow(listOf(
                Triple("TOTAL SINYAL", summary.totalSignals.toString(), CYAN),
                Triple("TOTAL WIN", summary.wins.toString(), GREEN),
                Triple("TOTAL LOSS", summary.losses.toString(), RED)
            ))
            signalMetricRow(listOf(
                Triple("TOTAL BATAL", summary.cancelled.toString(), Color.rgb(255, 199, 92)),
                Triple("BELUM TERKLASIFIKASI", summary.unclassified.toString(), Color.rgb(185, 199, 218))
            ))
        }
        if (result != null) {
            val reason = result.waitReason.ifBlank { "Ambang dan seluruh syarat sinyal terpenuhi." }
            val reasonCard = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(10), dp(9), dp(10), dp(9))
                background = GradientDrawable().apply {
                    setColor(Color.rgb(17, 29, 45))
                    cornerRadius = dp(9).toFloat()
                }
                addView(text("ALASAN KEPUTUSAN", 9, CYAN).apply {
                    typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.BOLD)
                })
                addView(text(reason, 11, Color.WHITE).apply {
                    setPadding(0, dp(5), 0, 0)
                    setLineSpacing(dp(2).toFloat(), 1f)
                })
            }
            statusCard.addView(reasonCard, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(9) })
        } else {
            statusCard.addView(text("Belum ada hasil SCAN.", 11, MUTED).apply { setPadding(0, dp(8), 0, 0) })
        }
        if (lastOutcomeDisplay.isNotBlank()) {
            statusCard.addView(text("HASIL TERAKHIR  •  $lastOutcomeDisplay", 10, GREEN).apply {
                setPadding(0, dp(9), 0, 0)
            })
        }
        content.addView(statusCard)

        if (pendingSignal != null) {
            val pendingCard = panel()
            pendingCard.addView(heading("STATUS EXP"))
            val nowElapsed = SystemClock.elapsedRealtime()
            val expiryStatus = when {
                pendingManualReady -> "EXP selesai. Catat hasil manual:"
                pendingEntryStartAt > nowElapsed -> "Sinyal $pendingSignal terkunci. Menunggu candle entry dibuka."
                pendingExpiryAt > nowElapsed -> "EXP berjalan: ${formatTimer(((pendingExpiryAt - nowElapsed + 999L) / 1000L).toInt())}."
                else -> "EXP selesai. Catat hasil manual:"
            }
            pendingCard.addView(text(expiryStatus, 12, CYAN).apply { setPadding(0, dp(8), 0, 0) })
            if (pendingExpiryAt <= 0L && !pendingManualReady) {
                pendingCard.addView(Button(this@InternalOverlayService).apply {
                    text = "KONFIRMASI EXPIRY SELESAI"
                    setOnClickListener {
                        pendingManualReady = true
                        persistPendingSignal()
                        dialogSafeDismiss()
                        showSignalDialog()
                    }
                })
            }
            if (pendingManualReady) {
                val outcomeRow = LinearLayout(this@InternalOverlayService).apply {
                    orientation = LinearLayout.HORIZONTAL
                    setPadding(0, dp(10), 0, 0)
                }
                fun outcomeButton(label: String, outcome: String, color: Int, stroke: Int) =
                    Button(this@InternalOverlayService).apply {
                        text = label
                        textSize = 12f
                        isAllCaps = false
                        minHeight = 0
                        minimumHeight = 0
                        minWidth = 0
                        minimumWidth = 0
                        gravity = Gravity.CENTER
                        includeFontPadding = false
                        setPadding(dp(2), 0, dp(2), 0)
                        setTextColor(Color.WHITE)
                        background = GradientDrawable().apply {
                            setColor(color)
                            cornerRadius = dp(10).toFloat()
                            setStroke(dp(2), stroke)
                        }
                        setOnClickListener {
                            recordSignalOutcome(outcome, "manual_button")
                            dialogSafeDismiss()
                            showSignalDialog()
                        }
                    }
                val buttonHeight = dp(60)
                outcomeRow.gravity = Gravity.CENTER_VERTICAL
                outcomeRow.addView(outcomeButton("WIN", "MENANG", Color.rgb(19, 145, 65), Color.rgb(89, 220, 133)),
                    LinearLayout.LayoutParams(0, buttonHeight, 1f).apply { marginEnd = dp(6) })
                outcomeRow.addView(outcomeButton("LOSS", "KALAH", Color.rgb(174, 39, 43), Color.rgb(245, 111, 116)),
                    LinearLayout.LayoutParams(0, buttonHeight, 1f).apply { marginEnd = dp(6) })
                outcomeRow.addView(outcomeButton("BATAL", "BATAL", Color.rgb(69, 91, 115), Color.rgb(164, 184, 205)),
                    LinearLayout.LayoutParams(0, buttonHeight, 1f))
                pendingCard.addView(outcomeRow)
            }
            content.addView(pendingCard)
        }

        val scoreSettingsCard = panel()
        scoreSettingsCard.addView(heading("PENGATURAN SELISIH SKOR"))
        scoreSettingsCard.addView(text(
            "Atur jarak minimum BUY/SELL. Nilai awal 15 poin. Perubahan berlaku mulai SCAN berikutnya; rumus dan bobot faktor tidak berubah.",
            11, MUTED
        ).apply { setPadding(0, dp(7), 0, dp(9)) })
        val scoreSettingRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val scoreGapInput = android.widget.EditText(this).apply {
            setText(minimumSignalDifferencePoints().toString())
            hint = "15"
            inputType = android.text.InputType.TYPE_CLASS_NUMBER
            textSize = 16f
            setTextColor(Color.WHITE)
            setHintTextColor(MUTED)
            gravity = Gravity.CENTER
            setSingleLine(true)
            filters = arrayOf(android.text.InputFilter.LengthFilter(2))
            background = GradientDrawable().apply {
                setColor(Color.rgb(13, 25, 40))
                cornerRadius = dp(9).toFloat()
                setStroke(dp(1), Color.rgb(54, 91, 119))
            }
        }
        scoreSettingRow.addView(scoreGapInput, LinearLayout.LayoutParams(dp(82), dp(46)))
        scoreSettingRow.addView(text("poin (1–50)", 11, MUTED).apply {
            setPadding(dp(9), 0, dp(8), 0)
        }, LinearLayout.LayoutParams(0, -2, 1f))
        val saveScoreGapButton = Button(this).apply {
            text = "SIMPAN"
            textSize = 11f
            isAllCaps = false
            setTextColor(Color.WHITE)
            background = GradientDrawable().apply {
                setColor(Color.rgb(8, 126, 151))
                cornerRadius = dp(9).toFloat()
            }
            setOnClickListener {
                val value = scoreGapInput.text?.toString()?.toIntOrNull()
                if (value == null || value !in 1..50) {
                    android.widget.Toast.makeText(this@InternalOverlayService, "Masukkan nilai 1 sampai 50 poin.", android.widget.Toast.LENGTH_SHORT).show()
                } else {
                    signalScorePrefs.edit().putInt("minimum_difference_points", value).apply()
                    android.widget.Toast.makeText(this@InternalOverlayService, "Selisih minimum $value poin disimpan. Berlaku pada SCAN berikutnya.", android.widget.Toast.LENGTH_SHORT).show()
                    dialogSafeDismiss()
                    showSignalDialog()
                }
            }
        }
        scoreSettingRow.addView(saveScoreGapButton, LinearLayout.LayoutParams(dp(104), dp(46)))
        scoreSettingsCard.addView(scoreSettingRow)
        content.addView(scoreSettingsCard)

        val buyTimeSettingsCard = panel()
        buyTimeSettingsCard.addView(heading("BATAS MINIMUM WAKTU BELI"))
        buyTimeSettingsCard.addView(text(
            "Jika ON, sinyal WAIT saat sisa waktu beli di bawah batas. Jika OFF, syarat waktu minimum dilewati; syarat sinyal lainnya tetap berlaku.",
            11, MUTED
        ).apply { setPadding(0, dp(7), 0, dp(9)) })
        val buyTimeEnabled = android.widget.CheckBox(this).apply {
            text = "Aktifkan batas waktu minimum"
            textSize = 12f
            setTextColor(Color.WHITE)
            buttonTintList = android.content.res.ColorStateList.valueOf(CYAN)
            isChecked = isMinimumBuyTimeEnabled()
        }
        buyTimeSettingsCard.addView(buyTimeEnabled)
        val buyTimeRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(7), 0, 0)
        }
        val buyTimeInput = android.widget.EditText(this).apply {
            setText(minimumBuyTimeSeconds().toString())
            hint = "10"
            inputType = android.text.InputType.TYPE_CLASS_NUMBER
            textSize = 16f
            setTextColor(Color.WHITE)
            setHintTextColor(MUTED)
            gravity = Gravity.CENTER
            setSingleLine(true)
            filters = arrayOf(android.text.InputFilter.LengthFilter(2))
            background = GradientDrawable().apply {
                setColor(Color.rgb(13, 25, 40))
                cornerRadius = dp(9).toFloat()
                setStroke(dp(1), Color.rgb(54, 91, 119))
            }
        }
        buyTimeRow.addView(buyTimeInput, LinearLayout.LayoutParams(dp(82), dp(46)))
        buyTimeRow.addView(text("detik (1–59)", 11, MUTED).apply {
            setPadding(dp(9), 0, dp(8), 0)
        }, LinearLayout.LayoutParams(0, -2, 1f))
        val saveBuyTimeButton = Button(this).apply {
            text = "SIMPAN"
            textSize = 11f
            isAllCaps = false
            setTextColor(Color.WHITE)
            background = GradientDrawable().apply {
                setColor(Color.rgb(8, 126, 151))
                cornerRadius = dp(9).toFloat()
            }
            setOnClickListener {
                val value = buyTimeInput.text?.toString()?.toIntOrNull()
                if (value == null || value !in 1..59) {
                    android.widget.Toast.makeText(this@InternalOverlayService, "Masukkan nilai 1 sampai 59 detik.", android.widget.Toast.LENGTH_SHORT).show()
                } else {
                    buyTimePrefs.edit()
                        .putBoolean("minimum_buy_time_enabled", buyTimeEnabled.isChecked)
                        .putInt("minimum_buy_time_seconds", value)
                        .apply()
                    val status = if (buyTimeEnabled.isChecked) "ON: minimum $value detik" else "OFF: batas waktu minimum dinonaktifkan"
                    android.widget.Toast.makeText(this@InternalOverlayService, "$status. Berlaku pada SCAN berikutnya.", android.widget.Toast.LENGTH_SHORT).show()
                    dialogSafeDismiss()
                    showSignalDialog()
                }
            }
        }
        buyTimeRow.addView(saveBuyTimeButton, LinearLayout.LayoutParams(dp(104), dp(46)))
        buyTimeSettingsCard.addView(buyTimeRow)
        content.addView(buyTimeSettingsCard)



        val autoScanCard = panel()
        autoScanCard.addView(heading("AUTO SCAN"))
        autoScanCard.addView(text(
            "Pilih satu timeframe. Countdown tetap mengikuti jam HP; Auto Scan hanya mengatur pemicu SCAN otomatis.",
            11, MUTED
        ).apply { setPadding(0, dp(7), 0, dp(9)) })
        val autoScanPrefs = getSharedPreferences("internal_panel_auto_scan_settings", MODE_PRIVATE)
        val autoScanStatus = text("", 12, CYAN).apply {
            setPadding(0, 0, 0, dp(8))
        }
        // Detik pemicu disimpan terpisah untuk M1 dan M5.
        // Nilainya adalah sisa detik menuju batas candle menurut jam HP.
        fun autoScanSecondSettingRow(timeframe: String, preferenceKey: String): LinearLayout {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, dp(3), 0, dp(7))
            }
            row.addView(text("$timeframe • Mulai saat sisa", 11, MUTED), LinearLayout.LayoutParams(0, -2, 1f))
            val secondInput = android.widget.EditText(this).apply {
                setText(autoScanPrefs.getInt(preferenceKey, 40).coerceIn(1, 59).toString())
                inputType = android.text.InputType.TYPE_CLASS_NUMBER
                textSize = 14f
                setTextColor(Color.WHITE)
                setHintTextColor(MUTED)
                gravity = Gravity.CENTER
                setSingleLine(true)
                filters = arrayOf(android.text.InputFilter.LengthFilter(2))
                background = GradientDrawable().apply {
                    setColor(Color.rgb(13, 25, 40))
                    cornerRadius = dp(8).toFloat()
                    setStroke(dp(1), Color.rgb(54, 91, 119))
                }
            }
            row.addView(secondInput, LinearLayout.LayoutParams(dp(58), dp(40)))
            row.addView(text("detik", 10, MUTED).apply {
                setPadding(dp(6), 0, dp(6), 0)
            })
            val saveButton = Button(this).apply {
                text = "SIMPAN"
                textSize = 10f
                isAllCaps = false
                setTextColor(Color.WHITE)
                background = GradientDrawable().apply {
                    setColor(Color.rgb(8, 126, 151))
                    cornerRadius = dp(8).toFloat()
                }
                setOnClickListener {
                    val seconds = secondInput.text?.toString()?.toIntOrNull()
                    if (seconds == null || seconds !in 1..59) {
                        android.widget.Toast.makeText(
                            this@InternalOverlayService,
                            "Masukkan detik 1 sampai 59.",
                            android.widget.Toast.LENGTH_SHORT
                        ).show()
                    } else {
                        autoScanPrefs.edit().putInt(preferenceKey, seconds).apply()
                        lastAutoScanAttemptAt = 0L
                        android.widget.Toast.makeText(
                            this@InternalOverlayService,
                            "$timeframe mulai SCAN saat sisa $seconds detik. Pengaturan disimpan.",
                            android.widget.Toast.LENGTH_SHORT
                        ).show()
                    }
                }
            }
            row.addView(saveButton, LinearLayout.LayoutParams(dp(82), dp(40)))
            return row
        }
        autoScanCard.addView(autoScanSecondSettingRow("M1", "scan_second"))
        autoScanCard.addView(autoScanSecondSettingRow("M5", "scan_second_m5"))

        val autoScanButtons = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        fun refreshAutoScanControls() {
            val m1Enabled = autoScanPrefs.getBoolean("enabled", false)
            val m5Enabled = autoScanPrefs.getBoolean("enabled_m5", false)
            autoScanStatus.text = when {
                m1Enabled -> "Status: AUTO SCAN M1 AKTIF"
                m5Enabled -> "Status: AUTO SCAN M5 AKTIF"
                else -> "Status: AUTO SCAN NONAKTIF"
            }
            autoScanButtons.removeAllViews()
            listOf("M1", "M5").forEach { timeframe ->
                val isM1 = timeframe == "M1"
                val enabled = if (isM1) m1Enabled else m5Enabled
                val button = Button(this@InternalOverlayService).apply {
                    text = "AUTO SCAN $timeframe: " + if (enabled) "ON" else "OFF"
                    textSize = 11f
                    isAllCaps = false
                    setTextColor(Color.WHITE)
                    background = GradientDrawable().apply {
                        setColor(if (enabled) Color.rgb(8, 126, 151) else Color.rgb(35, 51, 70))
                        cornerRadius = dp(9).toFloat()
                        setStroke(dp(1), if (enabled) CYAN else Color.rgb(65, 83, 103))
                    }
                    setOnClickListener {
                        val turnOn = !(if (isM1) autoScanPrefs.getBoolean("enabled", false) else autoScanPrefs.getBoolean("enabled_m5", false))
                        autoScanPrefs.edit()
                            .putBoolean("enabled", if (isM1) turnOn else false)
                            .putBoolean("enabled_m5", if (isM1) false else turnOn)
                            .apply()
                        lastAutoScanAttemptAt = 0L
                        refreshAutoScanControls()
                        refreshCompactBar()
                        android.widget.Toast.makeText(
                            this@InternalOverlayService,
                            if (turnOn) "Auto Scan $timeframe diaktifkan." else "Auto Scan $timeframe dimatikan.",
                            android.widget.Toast.LENGTH_SHORT
                        ).show()
                    }
                }
                autoScanButtons.addView(button, LinearLayout.LayoutParams(0, dp(46), 1f).apply {
                    if (isM1) marginEnd = dp(6) else marginStart = dp(6)
                })
            }
        }
        autoScanCard.addView(autoScanStatus)
        autoScanCard.addView(autoScanButtons, LinearLayout.LayoutParams(-1, -2))
        refreshAutoScanControls()
        content.addView(autoScanCard)

        val statsButton = Button(this).apply {
            text = "STATISTIK SINYAL"
            textSize = 12f
            isAllCaps = false
            setTextColor(Color.WHITE)
            background = GradientDrawable().apply {
                setColor(Color.rgb(8, 126, 151))
                cornerRadius = dp(10).toFloat()
            }
            setOnClickListener { showSignalStatsDialog() }
        }
        content.addView(statsButton, LinearLayout.LayoutParams(-1, dp(48)))
        // Konten dibuat scroll agar kartu status, EXP, dan Auto Scan tetap rapi
        // pada layar pendek; tombol Tutup tetap berada di footer dialog.
        val signalScroll = android.widget.ScrollView(this).apply {
            isFillViewport = false
            clipToPadding = false
            addView(content)
        }
        val dialog = AlertDialog.Builder(this).setTitle("Sinyal dan hasil").setView(signalScroll)
            .setPositiveButton("Tutup", null).create()
        dialog.window?.setType(WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY)
        activeSignalDialog = dialog
        dialog.show()

        // Ripple feedback untuk seluruh tombol di dialog Sinyal dan hasil,
        // tanpa mengganti warna, bentuk, ukuran, atau aksi tombol.
        fun applyRippleToButtons(view: android.view.View) {
            if (view is Button) {
                val baseBackground = view.background?.constantState?.newDrawable()?.mutate()
                    ?: android.graphics.drawable.ColorDrawable(Color.TRANSPARENT)
                view.background = android.graphics.drawable.RippleDrawable(
                    android.content.res.ColorStateList.valueOf(Color.argb(72, 255, 255, 255)),
                    baseBackground,
                    null
                )
            } else if (view is android.view.ViewGroup) {
                for (index in 0 until view.childCount) {
                    applyRippleToButtons(view.getChildAt(index))
                }
            }
        }
        applyRippleToButtons(signalScroll)
        dialog.getButton(AlertDialog.BUTTON_POSITIVE)?.let(::applyRippleToButtons)

        dialog.window?.setLayout(
            (resources.displayMetrics.widthPixels * 0.92f).toInt(),
            (resources.displayMetrics.heightPixels * 0.82f).toInt()
        )
    }

    private fun exportSignalCsvToDownloads(): String {
        if (Build.VERSION.SDK_INT < 29) return "Ekspor CSV ke Download memerlukan Android 10+."
        val source = signalLogFile()
        if (!source.exists() || source.length() == 0L) return "Belum ada log SCAN untuk diekspor."
        val filename = "stockity_signal_log_" + SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date()) + ".csv"
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, filename)
            put(MediaStore.MediaColumns.MIME_TYPE, "text/csv")
            put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/BotStockity")
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val uri = contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
            ?: return "Gagal membuat file CSV di Download/BotStockity."
        return try {
            contentResolver.openOutputStream(uri)?.use { output ->
                source.inputStream().use { input -> input.copyTo(output) }
            } ?: throw IllegalStateException("stream CSV tidak tersedia")
            contentResolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
            "CSV tersimpan: Download/BotStockity/$filename"
        } catch (e: Exception) {
            contentResolver.delete(uri, null, null)
            "Gagal mengekspor CSV: ${e.message ?: e.javaClass.simpleName}"
        }
    }

    private fun readCsvSignalCounts(): Triple<Int, Int, Int> {
        return try {
            val file = signalLogFile()
            if (!file.exists() || file.length() == 0L) return Triple(0, 0, 0)
            val source = file.readText(Charsets.UTF_8)
            val rows = mutableListOf<List<String>>()
            val row = mutableListOf<String>()
            val field = StringBuilder()
            var quoted = false
            var i = 0
            while (i < source.length) {
                val ch = source[i]
                when {
                    ch == '"' && quoted && i + 1 < source.length && source[i + 1] == '"' -> {
                        field.append('"'); i++
                    }
                    ch == '"' -> quoted = !quoted
                    ch == ',' && !quoted -> { row.add(field.toString()); field.setLength(0) }
                    (ch == '\n' || ch == '\r') && !quoted -> {
                        if (ch == '\r' && i + 1 < source.length && source[i + 1] == '\n') i++
                        row.add(field.toString()); field.setLength(0)
                        if (row.any { it.isNotEmpty() }) rows.add(row.toList())
                        row.clear()
                    }
                    else -> field.append(ch)
                }
                i++
            }
            if (field.isNotEmpty() || row.isNotEmpty()) {
                row.add(field.toString())
                if (row.any { it.isNotEmpty() }) rows.add(row.toList())
            }
            val header = rows.firstOrNull()?.mapIndexed { index, name -> name.trim() to index }?.toMap().orEmpty()
            fun value(record: List<String>, key: String) = header[key]?.let { record.getOrNull(it).orEmpty().trim() }.orEmpty()
            var buy = 0
            var sell = 0
            var wait = 0
            rows.drop(1).forEach { record ->
                if (value(record, "eventType").equals("SCAN", true)) {
                    when (value(record, "signal").uppercase(Locale.US)) {
                        "BUY" -> buy++
                        "SELL" -> sell++
                        "WAIT" -> wait++
                    }
                }
            }
            Triple(buy, sell, wait)
        } catch (e: Exception) {
            Log.e("BotStockityStats", "Gagal membaca statistik SCAN dari CSV", e)
            Triple(0, 0, 0)
        }
    }

    private fun readCsvOutcomeCounts(): Pair<Int, Int> {
        return try {
            val file = signalLogFile()
            if (!file.exists() || file.length() == 0L) return 0 to 0
            val source = file.readText(Charsets.UTF_8)
            val rows = mutableListOf<List<String>>()
            val row = mutableListOf<String>()
            val field = StringBuilder()
            var quoted = false
            var i = 0
            while (i < source.length) {
                val ch = source[i]
                when {
                    ch == '"' && quoted && i + 1 < source.length && source[i + 1] == '"' -> {
                        field.append('"'); i++
                    }
                    ch == '"' -> quoted = !quoted
                    ch == ',' && !quoted -> { row.add(field.toString()); field.setLength(0) }
                    (ch == '\n' || ch == '\r') && !quoted -> {
                        if (ch == '\r' && i + 1 < source.length && source[i + 1] == '\n') i++
                        row.add(field.toString()); field.setLength(0)
                        if (row.any { it.isNotEmpty() }) rows.add(row.toList())
                        row.clear()
                    }
                    else -> field.append(ch)
                }
                i++
            }
            if (field.isNotEmpty() || row.isNotEmpty()) {
                row.add(field.toString())
                if (row.any { it.isNotEmpty() }) rows.add(row.toList())
            }
            val header = rows.firstOrNull()?.mapIndexed { index, name -> name.trim() to index }?.toMap().orEmpty()
            fun value(record: List<String>, key: String) =
                header[key]?.let { record.getOrNull(it).orEmpty().trim() }.orEmpty()
            var wins = 0
            var losses = 0
            rows.drop(1).forEach { record ->
                if (value(record, "eventType").equals("OUTCOME", true)) {
                    when (value(record, "outcome").uppercase(Locale.US)) {
                        "MENANG", "WIN" -> wins++
                        "KALAH", "LOSS" -> losses++
                    }
                }
            }
            wins to losses
        } catch (e: Exception) {
            Log.e("BotStockityStats", "Gagal membaca hasil WIN/LOSS dari CSV", e)
            0 to 0
        }
    }

    private fun showSignalStatsDialog() {
        val prefs = getSharedPreferences("internal_panel_stockity_signal_stats", MODE_PRIVATE)
        val markets = prefs.getStringSet("markets", emptySet())?.sorted().orEmpty()
        val csvCounts = readCsvSignalCounts()
        // CSV menjadi sumber utama; penghitung lama tetap dipertahankan sebagai fallback
        // agar statistik sebelum format CSV terbaru tidak hilang.
        val globalBuy = maxOf(csvCounts.first, prefs.getInt("global:BUY", 0))
        val globalSell = maxOf(csvCounts.second, prefs.getInt("global:SELL", 0))
        val globalWait = maxOf(csvCounts.third, prefs.getInt("global:WAIT", 0))
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(8), dp(16), dp(8))
        }
        val scroll = android.widget.ScrollView(this).apply {
            isFillViewport = false
            addView(root)
        }
        fun title(value: String) = TextView(this).apply {
            text = value
            textSize = 11f
            setTextColor(CYAN)
            typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.BOLD)
            letterSpacing = 0.08f
            includeFontPadding = false
        }
        fun statCard(): LinearLayout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(13), dp(12), dp(13), dp(12))
            background = GradientDrawable().apply {
                setColor(Color.rgb(22, 36, 54))
                cornerRadius = dp(13).toFloat()
                setStroke(dp(1), Color.rgb(47, 70, 94))
            }
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10) }
        }
        val totals = statCard()
        totals.addView(title("RINGKASAN SINYAL"))
        val countRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(10), 0, 0)
        }
        fun countTile(name: String, count: Int, color: Int) {
            val tile = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(9), dp(9), dp(5), dp(9))
                background = GradientDrawable().apply {
                    setColor(Color.rgb(30, 49, 70))
                    cornerRadius = dp(10).toFloat()
                }
                addView(TextView(this@InternalOverlayService).apply {
                    text = count.toString()
                    textSize = 22f
                    setTextColor(color)
                    typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.BOLD)
                })
                addView(TextView(this@InternalOverlayService).apply {
                    text = name
                    textSize = 10f
                    setTextColor(Color.rgb(160, 178, 198))
                })
            }
            countRow.addView(tile, LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = dp(6) })
        }
        countTile("BUY", globalBuy, GREEN)
        countTile("SELL", globalSell, RED)
        countTile("WAIT", globalWait, Color.rgb(190, 204, 220))
        totals.addView(countRow)
        root.addView(totals)

        // Ringkasan hasil global: sinyal valid BUY/SELL, hasil WIN/LOSS, dan win rate.
        val csvOutcomes = readCsvOutcomeCounts()
        val storedWins = markets.sumOf { prefs.getInt("market:$it:win", 0) }
        val storedLosses = markets.sumOf { prefs.getInt("market:$it:loss", 0) }
        val totalWins = maxOf(csvOutcomes.first, storedWins)
        val totalLosses = maxOf(csvOutcomes.second, storedLosses)
        val totalValidSignals = globalBuy + globalSell
        val completedOutcomes = totalWins + totalLosses
        val overallWinRate = if (completedOutcomes > 0) totalWins * 100.0 / completedOutcomes else null
        val resultCard = statCard()
        resultCard.addView(title("RINGKASAN HASIL SINYAL"))
        val resultRows = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(10), 0, 0)
        }
        fun resultTile(label: String, value: String, color: Int, row: LinearLayout) {
            val tile = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(9), dp(9), dp(5), dp(9))
                background = GradientDrawable().apply {
                    setColor(Color.rgb(30, 49, 70))
                    cornerRadius = dp(10).toFloat()
                }
                addView(TextView(this@InternalOverlayService).apply {
                    text = value
                    textSize = 22f
                    setTextColor(color)
                    typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.BOLD)
                })
                addView(TextView(this@InternalOverlayService).apply {
                    text = label
                    textSize = 10f
                    setTextColor(Color.rgb(160, 178, 198))
                })
            }
            row.addView(tile, LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = dp(6) })
        }
        val firstResultRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        resultTile("Total sinyal valid", totalValidSignals.toString(), Color.WHITE, firstResultRow)
        resultTile("WIN", totalWins.toString(), GREEN, firstResultRow)
        resultRows.addView(firstResultRow)
        val secondResultRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(6), 0, 0)
        }
        resultTile("LOSS", totalLosses.toString(), RED, secondResultRow)
        resultTile("WIN RATE", overallWinRate?.let { "%.1f%%".format(Locale.US, it) } ?: "—",
            GREEN, secondResultRow)
        resultRows.addView(secondResultRow)
        resultCard.addView(resultRows)
        root.addView(resultCard)

        markets.forEach { name ->
            val wins = prefs.getInt("market:$name:win", 0)
            val losses = prefs.getInt("market:$name:loss", 0)
            val cancels = prefs.getInt("market:$name:cancel", 0)
            val sample = wins + losses
            val payoutRaw = prefs.getString("payout:$name", "") ?: ""
            val payoutNumber = payoutRaw.replace("%", "").toDoubleOrNull()
            val payoutValue = payoutNumber?.let { if (payoutRaw.contains("%") || it > 1.0) it / 100.0 else it }
            val breakEven = payoutValue?.takeIf { it >= 0.0 }?.let { 1.0 / (1.0 + it) }
            val winRate = if (sample > 0) wins * 100.0 / sample else null
            val winRateText = winRate?.let { "%.1f%%".format(Locale.US, it) } ?: "—"
            val breakEvenText = breakEven?.let { "%.1f%%".format(Locale.US, it * 100.0) } ?: "—"
            val marketCard = statCard()
            marketCard.addView(title(name.uppercase(Locale.getDefault())))
            val metrics = listOf(
                "Win Rate" to winRateText,
                "Break-even" to breakEvenText,
                "Sampel" to sample.toString(),
                "Batal" to cancels.toString()
            )
            metrics.chunked(2).forEach { pair ->
                val row = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    setPadding(0, dp(9), 0, 0)
                }
                pair.forEach { metric ->
                    val cell = LinearLayout(this).apply {
                        orientation = LinearLayout.VERTICAL
                        addView(TextView(this@InternalOverlayService).apply {
                            text = metric.second
                            textSize = 15f
                            setTextColor(Color.WHITE)
                            typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.BOLD)
                        })
                        addView(TextView(this@InternalOverlayService).apply {
                            text = metric.first
                            textSize = 10f
                            setTextColor(Color.rgb(160, 178, 198))
                        })
                    }
                    row.addView(cell, LinearLayout.LayoutParams(0, -2, 1f))
                }
                marketCard.addView(row)
            }
            if (sample < 100) {
                marketCard.addView(TextView(this).apply {
                    text = "Sampel belum mencapai 100 • hasil belum bermakna"
                    textSize = 10f
                    setTextColor(Color.rgb(255, 190, 92))
                    setPadding(0, dp(10), 0, 0)
                })
            }
            root.addView(marketCard)
        }

        val payoutCard = statCard()
        payoutCard.addView(title("PAYOUT OTOMATIS"))
        payoutCard.addView(TextView(this).apply {
            text = if (payoutReference().isBlank()) "Market $market • menunggu SCAN valid" else "Market $market • ${payoutReference()}"
            textSize = 12f
            setTextColor(Color.WHITE)
            setPadding(0, dp(8), 0, 0)
        })
        root.addView(payoutCard)

        val footer = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), dp(9), dp(12), dp(10))
            background = GradientDrawable().apply {
                setColor(Color.rgb(17, 28, 44))
                cornerRadius = dp(12).toFloat()
            }
        }
        fun actionButton(caption: String, fill: Int, color: Int) = Button(this).apply {
            text = caption
            textSize = 10f
            isAllCaps = false
            setTextColor(color)
            minHeight = dp(44)
            minimumHeight = dp(44)
            setPadding(dp(3), 0, dp(3), 0)
            background = GradientDrawable().apply {
                setColor(fill)
                cornerRadius = dp(9).toFloat()
            }
            stateListAnimator = null
        }
        val exportButton = actionButton("Ekspor CSV", Color.rgb(35, 56, 78), Color.WHITE)
        val resetButton = actionButton("Reset Statistik", Color.rgb(74, 42, 52), RED)
        val closeButton = actionButton("Tutup", Color.rgb(8, 126, 151), Color.WHITE)
        footer.addView(exportButton, LinearLayout.LayoutParams(0, dp(44), 1f).apply { marginEnd = dp(6) })
        footer.addView(resetButton, LinearLayout.LayoutParams(0, dp(44), 1f).apply { marginEnd = dp(6) })
        footer.addView(closeButton, LinearLayout.LayoutParams(0, dp(44), 1f))

        val dialogContent = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
            addView(View(this@InternalOverlayService).apply {
                setBackgroundColor(Color.rgb(43, 59, 78))
            }, LinearLayout.LayoutParams(-1, dp(1)))
            addView(footer, LinearLayout.LayoutParams(-1, -2))
        }
        val dialog = AlertDialog.Builder(this).setTitle("STATISTIK SINYAL")
            .setView(dialogContent).create()
        dialog.window?.setType(WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY)
        dialog.show()
        dialog.window?.setLayout((resources.displayMetrics.widthPixels * 0.92f).toInt(),
            (resources.displayMetrics.heightPixels * 0.78f).toInt())
        exportButton.setOnClickListener {
            val message = exportSignalCsvToDownloads()
            val resultDialog = AlertDialog.Builder(this).setMessage(message).setPositiveButton("Tutup", null).create()
            resultDialog.window?.setType(WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY)
            resultDialog.show()
        }
        resetButton.setOnClickListener {
            val confirm = AlertDialog.Builder(this)
                .setTitle("Reset statistik sinyal?")
                .setMessage("Jumlah BUY, SELL, WAIT, serta data hasil per market akan dihapus dan dimulai dari nol. Riwayat CSV tidak dihapus.")
                .setNegativeButton("Batal", null)
                .setPositiveButton("Reset") { _, _ ->
                    prefs.edit().clear().commit()
                    dialog.dismiss()
                    showSignalStatsDialog()
                    Log.i("BotStockityStats", "Statistik sinyal di-reset oleh pengguna; riwayat CSV dipertahankan")
                }
                .create()
            confirm.window?.setType(WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY)
            confirm.show()
        }
        closeButton.setOnClickListener { dialog.dismiss() }
    }

    private fun statsPrefs() = getSharedPreferences("internal_panel_stockity_cumulative_stats", MODE_PRIVATE)

    private fun loadCumulativeStats() {
        val prefs = statsPrefs()
        totalFilterScans = prefs.getInt("totalFilterScans", 0)
        totalFactorScans = prefs.getInt("totalFactorScans", 0)
        listOf("Data candle kurang", "Pasar sideways", "Volatilitas terlalu rendah",
            "Volatilitas terlalu tinggi", "timer tidak terbaca", "Lolos").forEach { key ->
            filterScanCounts[key] = prefs.getInt("filter:$key", 0)
        }
        listOf("Trend", "Momentum", "Price Action", "Support / Resistance", "Candlestick", "Bollinger + EMA").forEach { key ->
            factorScanCounts[key] = prefs.getInt("factorN:$key", 0)
            factorZeroCounts[key] = prefs.getInt("factorZero:$key", 0)
        }
    }

    private fun saveCumulativeStats() {
        statsPrefs().edit().apply {
            putInt("totalFilterScans", totalFilterScans)
            putInt("totalFactorScans", totalFactorScans)
            filterScanCounts.forEach { (key, value) -> putInt("filter:$key", value) }
            factorScanCounts.forEach { (key, value) -> putInt("factorN:$key", value) }
            factorZeroCounts.forEach { (key, value) -> putInt("factorZero:$key", value) }
        }.apply()
    }

    private fun resetCumulativeStats() {
        lastScanDisplayState.clear()
        // Reset statistik kumulatif dan snapshot hasil SCAN yang sedang ditampilkan.
        totalFilterScans = 0
        totalFactorScans = 0
        filterScanCounts.clear()
        factorScanCounts.clear()
        factorZeroCounts.clear()
        statsPrefs().edit().clear().commit()

        // lastScanDebug menyimpan teks statistik dari SCAN sebelumnya.
        // Perbarui snapshot itu juga supaya dialog Debug tidak menampilkan
        // angka lama setelah penghitung sebenarnya sudah di-reset.
        val retainedDebug = lastScanDebug.lineSequence()
            .filterNot {
                it.startsWith("Filter tertahan kumulatif:") ||
                    it.startsWith("Strength tepat 0 kumulatif:")
            }
            .joinToString("\n")
        lastScanDebug = buildString {
            if (retainedDebug.isNotBlank()) append(retainedDebug).append("\n")
            append("Filter tertahan kumulatif: ").append(filterScanStats()).append("\n")
            append("Strength tepat 0 kumulatif: ").append(factorNeutralStats())
        }
        showResetScanState()
        Log.i("BotStockityStats", "Statistik kumulatif dan snapshot SCAN di-reset; filter=0, SCAN nyata=0")
    }

    private fun filterScanStats(): String {
        if (totalFilterScans == 0) return "belum ada data"
        val reasons = listOf(
            "Data candle kurang" to "data kurang",
            "Pasar sideways" to "sideways",
            "Volatilitas terlalu rendah" to "vol rendah",
            "Volatilitas terlalu tinggi" to "vol tinggi",
            "timer tidak terbaca" to "timer"
        )
        val held = reasons.joinToString(", ") { (key, label) ->
            val count = filterScanCounts[key] ?: 0
            "$label ${"%.1f".format(Locale.US, count * 100.0 / totalFilterScans)}%"
        }
        val heldCount = filterScanCounts.filterKeys { it != "Lolos" }.values.sum()
        return "$held (total tertahan ${"%.1f".format(Locale.US, heldCount * 100.0 / totalFilterScans)}%, n=$totalFilterScans)"
    }

    private fun stage5ALog(result: MarketAnalysisResult, detectedCount: Int): String =
        "waktu=${SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())}, candle=${result.candleCount}/${detectedCount}, " +
            "umur=${result.candleAgeSeconds?.toString() ?: "tidak terbaca"}, sementara=${result.temporaryDecision}, " +
            "trend=${result.trend?.strength?.let { "%.4f".format(Locale.US, it) } ?: "n/a"}, " +
            "momentum=${result.momentum?.strength?.let { "%.4f".format(Locale.US, it) } ?: "n/a"}, " +
            "priceAction=${result.priceAction?.strength?.let { "%.4f".format(Locale.US, it) } ?: "n/a"}, " +
            "supportResistance=${result.supportResistance?.strength?.let { "%.4f".format(Locale.US, it) } ?: "n/a"}, " +
            "ATR=${"%.4f".format(Locale.US, result.atr)}, medianATR=${"%.4f".format(Locale.US, result.medianAtr)}, filter=${result.filterReason}"

    private fun factorNeutralStats(): String {
        if (totalFactorScans == 0) return "belum ada SCAN nyata"
        return listOf("Trend", "Momentum", "Price Action", "Support / Resistance", "Candlestick", "Bollinger + EMA").joinToString(", ") { name ->
            val n = factorScanCounts[name] ?: 0
            val zero = factorZeroCounts[name] ?: 0
            "$name ${if (n == 0) "—" else "%.1f".format(Locale.US, zero * 100.0 / n)}% (0 tepat; n=$n)"
        } + " | total SCAN nyata=$totalFactorScans"
    }

    private fun addFactor(parent: LinearLayout, name: String, value: String): TextView {
        val valueView = text(value, if (name == "Candle" || name == "Status") 10 else 11, MUTED).apply {
            gravity = Gravity.END; maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END; includeFontPadding = false
            if (Build.VERSION.SDK_INT >= 26 && (name == "Candle" || name == "Status")) {
                setAutoSizeTextTypeUniformWithConfiguration(8, 10, 1, android.util.TypedValue.COMPLEX_UNIT_SP)
            }
        }
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(text(name, 12, Color.WHITE), LinearLayout.LayoutParams(0, -2, 1f))
            addView(valueView)
        }
        parent.addView(row)
        return valueView
    }

    private fun metric(name: String, value: String, color: Int) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER
        addView(text(value, 21, color))
        addView(text(name, 11, MUTED))
    }

    private fun headerControl(symbol: String, description: String, action: () -> Unit) =
        TextView(this).apply {
            text = symbol
            textSize = if (symbol == "×") 21f else 19f
            gravity = Gravity.CENTER
            includeFontPadding = false
            setTextColor(Color.rgb(225, 239, 247))
            contentDescription = description
            background = rounded(Color.rgb(34, 52, 76), dp(9))
            setOnClickListener { action() }
        }

    private fun actionButton(title: String, action: () -> Unit) = TextView(this).apply {
        text = title
        textSize = 15f
        gravity = Gravity.CENTER
        includeFontPadding = false
        setTextColor(Color.WHITE)
        background = rounded(Color.rgb(0, 135, 170), dp(12))
        contentDescription = title
        setOnClickListener { action() }
        layoutParams = LinearLayout.LayoutParams(-1, dp(48))
    }

    private fun rounded(color: Int, radius: Int) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = radius.toFloat()
    }

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density + 0.5f).toInt()

    private fun text(value: String, size: Int, color: Int) = TextView(this).apply {
        text = value
        textSize = size.toFloat()
        setTextColor(color)
        setPadding(dp(1), dp(4), dp(1), dp(4))
    }

    override fun onDestroy() {
        if (activeInstance === this) activeInstance = null
        isRunning = false
        try { unregisterReceiver(receiver) } catch (_: Exception) {}
        panel?.let { old ->
            if (panelAttached) {
                try { wm.removeViewImmediate(old) } catch (_: Exception) {}
                panelAttached = false
            }
        }
        panel = null
        panelLayoutParams = null
        handler.removeCallbacks(timerTick)
        handler.removeCallbacks(countdownTick)
        try { signalToneGenerator?.release() } catch (_: Exception) {}
        signalToneGenerator = null
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        const val ACTION_SET_HOST_VISIBLE = "com.trades84.botstockity.INTERNAL_PANEL_HOST_VISIBILITY"
        const val EXTRA_HOST_VISIBLE = "host_visible"
        const val PREFS_HOST = "internal_panel_host_state"
        const val KEY_PANEL_ENABLED = "panel_enabled"
        @Volatile var isRunning: Boolean = false
            private set
        @Volatile private var activeInstance: InternalOverlayService? = null

        /** Detaches/reattaches the overlay window synchronously without stopping SCAN. */
        fun setHostVisibleImmediately(visible: Boolean) {
            activeInstance?.setHostVisible(visible)
        }

        private val CYAN = Color.rgb(35, 205, 220)
        private val MUTED = Color.rgb(155, 170, 190)
        private val CARD = Color.rgb(22, 34, 52)
        private val GREEN = Color.rgb(80, 210, 125)
        private val RED = Color.rgb(255, 105, 95)
    }
}
