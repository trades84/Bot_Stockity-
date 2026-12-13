package com.trades84.botstockity

import android.app.Service
import android.app.AlertDialog
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.ContentValues
import android.graphics.Color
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
import android.widget.TextView
import android.widget.Switch
import android.media.AudioManager
import android.media.ToneGenerator
import android.widget.ImageView
import java.io.File

class OverlayService : Service() {
    private lateinit var wm: WindowManager
    private var panel: View? = null
    private var expanded = true
    private var market = "Belum terbaca"
    private var payout = "--"
    private var buyTime = "tidak terbaca"
    private var expiryTime = "tidak terbaca"
    private var marketActive = false
    private var status = "Menunggu layanan pembaca"
    private var statusTextView: TextView? = null
    private var compactInfoTextView: TextView? = null
    private var compactSignalTextView: TextView? = null
    private var compactCountdownTextView: TextView? = null
    private var compactMarketTextView: TextView? = null
    private var marketTextView: TextView? = null
    private var payoutTextView: TextView? = null
    private var timingTextView: TextView? = null
    private var captureStatusView: TextView? = null
    private var captureThumbnail: ImageView? = null
    private var captureResultText = "Belum ada tangkapan"
    private var detectionFile = "—"
    private var captureBitmap: Bitmap? = null
    private var detectionBitmap: Bitmap? = null
    private var lastCaptureFile = "—"
    private var scanInProgress = false
    private var scanButtonView: View? = null
    private var lastAutoScanAttemptAt = 0L
    private var signalToneGenerator: ToneGenerator? = null
    private var lastMarketReadAt = 0L
    private var lastScanDebug = "SCAN belum dijalankan"
    private var layoutAuditSummary = "Audit belum berjalan"
    private val marketFilterViews = mutableMapOf<String, TextView>()
    private val factorValueViews = mutableMapOf<String, TextView>()
    private val factorLabelViews = mutableMapOf<String, TextView>()
    private val factorProgressViews = mutableMapOf<String, ProgressBar>()
    private val factorDetails = mutableMapOf<String, String>()
    private val signalValueViews = mutableMapOf<String, TextView>()
    private val signalProgressViews = mutableMapOf<String, ProgressBar>()
    private var signalReasonView: TextView? = null
    private var lastStage6Result: Stage6Result? = null
    private val payoutReferencePrefs by lazy { getSharedPreferences("stockity_payout_reference", MODE_PRIVATE) }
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
    // Harga entry diambil sekali setelah batas candle entry tercapai, bukan saat SCAN.
    private var pendingEntryCaptureAttempted = false
    private var pendingEntryStartAt = 0L
    private var pendingExpiryAt = 0L
    private var pendingManualReady = false
    private var pendingOutcomeRecorded = false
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
    private var buyTimerBase: Int? = null
    private var expiryTimerBase: Int? = null
    private var timerBaseAt = 0L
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
    private var lastTemporaryAgeAtScan: Int? = null
    private var lastPhoneClockAtScanMillis: Long? = null
    private var lastStockityTimerAgeAtScan: Int? = null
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
                StockityAccessibilityService.ACTION_MARKET -> {
                    val nextMarket = intent.getStringExtra("market") ?: "Belum terbaca"
                    val nextPayout = intent.getStringExtra("payout") ?: "--"
                    val nextBuyTime = intent.getStringExtra("buy_time") ?: "tidak terbaca"
                    val nextExpiryTime = intent.getStringExtra("expiry_time") ?: "tidak terbaca"
                    latestPriceText = intent.getStringExtra("price_text").orEmpty()
                    latestPriceReason = intent.getStringExtra("price_reason") ?: "harga sumbu kanan tidak ditemukan"
                    latestPriceReadAt = intent.getLongExtra("price_read_at", SystemClock.elapsedRealtime())
                    nodeChartTopScreen = intent.getIntExtra("chart_top_screen", -1)
                    nodeChartBottomScreen = intent.getIntExtra("chart_bottom_screen", -1)
                    nodeScreenWidth = intent.getIntExtra("screen_width", 0)
                    nodeScreenHeight = intent.getIntExtra("screen_height", 0)
                    if (market == nextMarket && payout == nextPayout && buyTime == nextBuyTime && expiryTime == nextExpiryTime && status == "Market terbaca") {
                        lastMarketReadAt = intent.getLongExtra("read_at", SystemClock.elapsedRealtime())
                        marketActive = true
                        return
                    }
                    market = nextMarket
                    payout = nextPayout
                    buyTime = nextBuyTime
                    expiryTime = nextExpiryTime
                    lastMarketReadAt = intent.getLongExtra("read_at", SystemClock.elapsedRealtime())
                    marketActive = true
                    buyTimerBase = parseTimerSeconds(buyTime)
                    expiryTimerBase = parseTimerSeconds(expiryTime)
                    timerBaseAt = SystemClock.elapsedRealtime()
                    status = "Market terbaca"
                    if (expanded) refreshExpandedPanel() else refreshCompactBar()
                }
                StockityAccessibilityService.ACTION_STATUS -> {
                    val nextStatus = intent.getStringExtra("status") ?: "Status tidak diketahui"
                    if (hasFreshMarketRead()) return
                    status = nextStatus
                    marketActive = false
                    if (expanded) refreshExpandedPanel() else refreshCompactBar()
                }
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        handler = Handler(mainLooper)
        wm = getSystemService(WINDOW_SERVICE) as WindowManager
        loadCumulativeStats()
        val filter = IntentFilter().apply {
            addAction(StockityAccessibilityService.ACTION_MARKET)
            addAction(StockityAccessibilityService.ACTION_STATUS)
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
        panel?.let { try { wm.removeView(it) } catch (_: Exception) {} }
        compactInfoTextView = null
        // Keep the last full-panel SCAN control as a detached action trigger while
        // the mini panel is active. Its click handler runs the same capture pipeline
        // against the current panel window, without expanding the UI.
        if (expanded) scanButtonView = null
        compactSignalTextView = null
        compactCountdownTextView = null
        marketTextView = null
        payoutTextView = null
        timingTextView = null
        captureStatusView = null
        captureThumbnail = null
        marketFilterViews.clear()
        factorValueViews.clear()
        factorLabelViews.clear()
        factorProgressViews.clear()
        factorDetails.clear()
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
                val row = horizontalRow()
                marketTextView = text(market, if (compact) 12 else 14, if (marketActive) Color.WHITE else MUTED).apply { maxLines = 1; includeFontPadding = false }
                row.addView(marketTextView, LinearLayout.LayoutParams(0, -2, 1f))
                val info = LinearLayout(this@OverlayService).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_VERTICAL }
                payoutTextView = text("PAYOUT $payout", 11, GREEN).apply { gravity = Gravity.END; maxLines = 1; includeFontPadding = false }
                statusTextView = text(marketStatusLabel(), 11, MUTED).apply { gravity = Gravity.END; maxLines = 1; includeFontPadding = false }
                info.addView(payoutTextView); info.addView(statusTextView)
                row.addView(info, LinearLayout.LayoutParams(dp(148), -2)); addView(row)
            }
            addWeightedCard(body, marketCard, 0.9f, gap)
            val signalCard = card("SINYAL").apply {
                fun cell(label: String, value: String, color: Int = Color.WHITE) = miniValueCard(label, value, color, compact)
                val top = horizontalRow()
                top.addView(cell("SIGNAL", "WAIT"), weightedCell()); top.addView(cell("SCORE", "--"), weightedCell())
                val time = cell("BELI / EXP", if (marketActive) "$buyTime / $expiryTime" else "-- / --")
                timingTextView = (time as LinearLayout).getChildAt(1) as TextView
                top.addView(time, weightedCell()); addView(top, LinearLayout.LayoutParams(-1, 0, 1f))
                val bottom = horizontalRow()
                bottom.addView(cell("BUY", "--", GREEN), weightedCell()); bottom.addView(cell("SELISIH", "--"), weightedCell()); bottom.addView(cell("SELL", "--", RED), weightedCell())
                addView(bottom, LinearLayout.LayoutParams(-1, 0, 1f))
                setOnClickListener { showSignalDialog() }
            }
            addWeightedCard(body, signalCard, 1.7f, gap)
            val factorCard = card("FAKTOR").apply {
                val factors = listOf("Trend" to true, "Price Action" to true, "Support / Resistance" to true, "Momentum" to true, "Candlestick" to true, "Bollinger + EMA" to true)
                factors.chunked(2).forEach { pair ->
                    val row = horizontalRow()
                    pair.forEach { (name, active) -> row.addView(factorTile(name, compact, active), LinearLayout.LayoutParams(0, -1, 1f).apply { marginStart = dp(3); marginEnd = dp(3) }) }
                    addView(row, LinearLayout.LayoutParams(-1, 0, 1f).apply { topMargin = dp(2); bottomMargin = dp(2) })
                }
            }
            addWeightedCard(body, factorCard, 3.0f, gap)
            val buySeconds = parseTimerSeconds(buyTime)
            val expirySeconds = parseTimerSeconds(expiryTime)
            val liveAge = CandleAgeClock.ageSeconds(System.currentTimeMillis(), activeCandlePeriodSeconds())
            val marketFilter = card("MARKET FILTER").apply {
                addFactor(this, "Status", compactFilterStatus(lastAnalysis, marketStatusLabel()))
                    .also { marketFilterViews["status"] = it }
                addFactor(this, "Candle", candleStatusText(lastAnalysis, liveAge, marketActive))
                    .also { marketFilterViews["candle"] = it }
                setOnClickListener {
                    val analysis = lastAnalysis
                    val currentBuy = currentTimerSeconds(buyTimerBase)
                    val currentExpiry = currentTimerSeconds(expiryTimerBase)
                    val currentPeriod = activeCandlePeriodSeconds()
                    val currentAge = CandleAgeClock.ageSeconds(System.currentTimeMillis(), currentPeriod)
                    val currentStockityAge = currentBuy?.let { Math.floorMod(currentPeriod - 30 - it, currentPeriod) }
                    val message = buildString {
                        append("Status: ").append(analysis?.filterReason ?: marketStatusLabel())
                        append("\nWaktu beli: ").append(currentBuy?.let { formatTimer(it) } ?: "timer tidak terbaca")
                        append("\nKedaluwarsa: ").append(currentExpiry?.let { formatTimer(it) } ?: "timer tidak terbaca")
                        append("\nSelisih timer: ").append(
                            if (currentBuy != null && currentExpiry != null) "${kotlin.math.abs(currentBuy - currentExpiry)} detik" else "tidak terbaca"
                        )
                        append("\nUmur (jam HP): ").append("${currentAge} detik")
                        append("\nUmur (timer Stockity, pembanding): ").append(currentStockityAge?.let { "$it detik" } ?: "timer tidak terbaca")
                        append("\nSelisih umur: ").append(currentStockityAge?.let { "${kotlin.math.abs(currentAge - it)} detik" } ?: "tidak terbaca")
                        append("\nUmur candle saat SCAN: ").append(analysis?.candleAgeSeconds?.let { "${it} detik" } ?: "timer tidak terbaca")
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
                    val filterPrefs = getSharedPreferences("market_filter_settings", MODE_PRIVATE)
                    val sidewaysEnabled = filterPrefs.getBoolean("sideways_filter_enabled", true)
                    val dialogContent = LinearLayout(this@OverlayService).apply {
                        orientation = LinearLayout.VERTICAL
                        setPadding(dp(20), dp(8), dp(20), dp(4))
                    }
                    val sidewaysSwitch = Switch(this@OverlayService).apply {
                        text = "Filter sideways"
                        textSize = 15f
                        isChecked = sidewaysEnabled
                    }
                    dialogContent.addView(sidewaysSwitch, LinearLayout.LayoutParams(-1, -2))

                    val detailTable = android.widget.TableLayout(this@OverlayService).apply {
                        isStretchAllColumns = true
                        setPadding(0, dp(10), 0, 0)
                    }
                    val detailLines = message.lines().filter { it.isNotBlank() }
                    detailLines.forEachIndexed { index, line ->
                        val separator = line.indexOf(':')
                        val labelText = if (separator > 0) line.substring(0, separator).trim() else "Detail"
                        val valueText = if (separator > 0) line.substring(separator + 1).trim() else line
                        val row = android.widget.TableRow(this@OverlayService)
                        val labelView = text(labelText, 12, Color.DKGRAY).apply {
                            setTypeface(typeface, android.graphics.Typeface.BOLD)
                            setPadding(dp(8), dp(9), dp(8), dp(9))
                            gravity = Gravity.CENTER_VERTICAL
                            minWidth = dp(112)
                        }
                        val valueView = text(valueText, 13, Color.DKGRAY).apply {
                            setPadding(dp(8), dp(9), dp(8), dp(9))
                            gravity = Gravity.CENTER_VERTICAL
                        }
                        row.addView(labelView, android.widget.TableRow.LayoutParams(0, -2, 0.42f))
                        row.addView(valueView, android.widget.TableRow.LayoutParams(0, -2, 0.58f))
                        detailTable.addView(row, android.widget.TableLayout.LayoutParams(-1, -2))
                        if (index < detailLines.lastIndex) {
                            detailTable.addView(View(this@OverlayService).apply {
                                setBackgroundColor(Color.rgb(218, 224, 233))
                            }, android.widget.TableLayout.LayoutParams(-1, dp(1)))
                        }
                    }
                    val detailScroll = android.widget.ScrollView(this@OverlayService).apply {
                        isFillViewport = true
                        addView(detailTable, android.view.ViewGroup.LayoutParams(-1, -2))
                    }
                    dialogContent.addView(detailScroll, LinearLayout.LayoutParams(-1, dp(360)).apply {
                        topMargin = dp(4)
                    })

                    val dialog = AlertDialog.Builder(this@OverlayService).setTitle("Detail Market Filter")
                        .setView(dialogContent).setPositiveButton("Tutup", null).create()
                    sidewaysSwitch.setOnCheckedChangeListener { _, checked ->
                        filterPrefs.edit().putBoolean("sideways_filter_enabled", checked).apply()
                        android.widget.Toast.makeText(
                            this@OverlayService,
                            if (checked) "Filter sideways ON — berlaku pada SCAN berikutnya."
                            else "Filter sideways OFF — berlaku pada SCAN berikutnya.",
                            android.widget.Toast.LENGTH_SHORT
                        ).show()
                    }
                    dialog.window?.setType(WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY)
                    dialog.show()
                }
            }
            addWeightedCard(body, marketFilter, 1.2f, gap)
            val captureCard = card("HASIL TANGKAPAN").apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.TOP
                minimumHeight = dp(84)
                val captureContent = LinearLayout(this@OverlayService).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    captureStatusView = text(captureResultText, 10, if (captureResultText.startsWith("OK")) GREEN else MUTED).apply {
                        gravity = Gravity.CENTER_VERTICAL
                        maxLines = 2
                        minHeight = dp(38)
                        includeFontPadding = false
                    }
                    addView(captureStatusView, LinearLayout.LayoutParams(0, -1, 1f))
                    captureThumbnail = ImageView(this@OverlayService).apply {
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
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER; isClickable = true; isFocusable = true
                background = RippleDrawable(ColorStateList.valueOf(Color.argb(65, 255, 255, 255)), rounded(Color.rgb(0, 135, 170), dp(12)), null)
                val label = text("SCAN", 14, Color.WHITE).apply { gravity = Gravity.CENTER; includeFontPadding = false }
                val progress = ProgressBar(this@OverlayService, null, android.R.attr.progressBarStyleSmall).apply { indeterminateTintList = ColorStateList.valueOf(Color.WHITE); visibility = View.GONE }
                addView(label); addView(progress, LinearLayout.LayoutParams(dp(18), dp(18)).apply { marginStart = dp(8) })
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
                        val lockMessage = if (pendingExpiryAt > 0L) {
                            "Hasil $pendingSignal masih dikunci sampai EXP selesai (${formatTimer(remaining)})."
                        } else {
                            "Hasil $pendingSignal masih dikunci. Timer EXP tidak terbaca; konfirmasi EXP selesai melalui dialog sinyal."
                        }
                        android.widget.Toast.makeText(this@OverlayService, lockMessage, android.widget.Toast.LENGTH_SHORT).show()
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
                    scanBuyTime = currentTimerSeconds(buyTimerBase)?.let { formatTimer(it) } ?: "tidak terbaca"
                    scanExpiryTime = currentTimerSeconds(expiryTimerBase)?.let { formatTimer(it) } ?: "tidak terbaca"
                    lastScanCandlePeriodSeconds = activeCandlePeriodSeconds()
                    lastPhoneClockAtScanMillis = System.currentTimeMillis()
                    lastTemporaryAgeAtScan = CandleAgeClock.ageSeconds(lastPhoneClockAtScanMillis!!, lastScanCandlePeriodSeconds)
                    lastStockityTimerAgeAtScan = parseTimerSeconds(scanBuyTime)?.let { Math.floorMod(lastScanCandlePeriodSeconds - 30 - it, lastScanCandlePeriodSeconds) }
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
                    isEnabled = false; scanInProgress = true; label.text = "MEMINDAI..."; progress.visibility = View.VISIBLE
                    val target = panel; val service = StockityAccessibilityService.instance; val params = target?.layoutParams as? WindowManager.LayoutParams
                    if (target == null || service == null || params == null) {
                        captureResultText = "GAGAL: panel/layanan screenshot tidak tersedia"; captureBitmap = null
                        recordRejectedScan(captureResultText)
                        bindCaptureResult(); Log.i("BotStockityCapture", captureResultText)
                        finishScanUi(this, label, progress, captureResultText); return@setOnClickListener
                    }
                    val useWindowCapture = Build.VERSION.SDK_INT >= 34
                    val hiddenAt = SystemClock.elapsedRealtime()
                    val originalVisibility = target.visibility
                    var hiddenMsAtReattach = -1L
                    var screenshotCallMs = 0L
                    val completed = AtomicBoolean(false)
                    val panelRestored = AtomicBoolean(false)
                    lateinit var timeout: Runnable
                    lateinit var processingTimeout: Runnable
                    fun restorePanel() {
                        if (!useWindowCapture && panelRestored.compareAndSet(false, true)) {
                            try {
                                // Keep the overlay window attached. Only hide its drawing surface
                                // for the Android 11–13 display screenshot, then restore visibility.
                                target.visibility = originalVisibility
                                hiddenMsAtReattach = SystemClock.elapsedRealtime() - hiddenAt
                            } catch (e: Exception) {
                                panelRestored.set(false)
                                Log.e("BotStockityCapture", "Gagal menampilkan kembali panel", e)
                            }
                        }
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
                                val nodeBoundsValid = nodeChartTopScreen >= 0 && nodeChartBottomScreen > nodeChartTopScreen && nodeScreenHeight > 0
                                val scaledTop = if (nodeBoundsValid) (nodeChartTopScreen.toDouble() * original.height / nodeScreenHeight).toInt() else null
                                val scaledBottom = if (nodeBoundsValid) (nodeChartBottomScreen.toDouble() * original.height / nodeScreenHeight).toInt() else null
                                val detection = CandleDetector.detect(original, scanBuyTime, scaledTop, scaledBottom,
                                    if (nodeBoundsValid) "node" else "proporsi", lastScanCandlePeriodSeconds, lastTemporaryAgeAtScan)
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
                                val factorStartedAt = SystemClock.elapsedRealtime()
                                val candleAgePrefs = getSharedPreferences("signal_validity_settings", MODE_PRIVATE)
                                val scanTimeframeKey = if (lastScanCandlePeriodSeconds == 300) "m5" else "m1"
                                val candleAgeLimit = if (candleAgePrefs.getBoolean("candle_age_enabled_$scanTimeframeKey", true))
                                    candleAgePrefs.getInt("candle_age_seconds_$scanTimeframeKey", 45).coerceIn(1, if (lastScanCandlePeriodSeconds == 300) 299 else 59) else 0
                                lastAnalysis = MarketAnalysis.evaluate(
                                    factorCandles, detection.timerReadable, scanBuyTime,
                                    MarketAnalysis.Config(
                                        temporaryMinAgeSeconds = candleAgeLimit,
                                        candlePeriodSeconds = lastScanCandlePeriodSeconds,
                                        phoneCandleAgeSeconds = lastTemporaryAgeAtScan,
                                        sidewaysFilterEnabled = getSharedPreferences("market_filter_settings", MODE_PRIVATE)
                                            .getBoolean("sideways_filter_enabled", true)
                                    )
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
                                val stage6Strengths = listOf(
                                    lastAnalysis!!.trend?.strength ?: 0.0,
                                    stage5b.priceAction.strength,
                                    stage5b.supportResistance.strength,
                                    lastAnalysis!!.momentum?.strength ?: 0.0,
                                    stage5cCandlestick.strength,
                                    stage5cBollinger.strength
                                )
                                val signalSettings = getSharedPreferences("signal_settings", MODE_PRIVATE)
                                val minAlignedFactors = signalSettings.getInt("min_aligned_factors", Stage6Engine.MIN_ALIGNED_FACTORS).coerceIn(3, 6)
                                val minScoreDifference = signalSettings.getInt("min_score_difference", 10).let { if (it < 5) 10 else it.coerceAtMost(30) }.toDouble()
                                lastStage6Result = Stage6Engine.evaluate(
                                    stage6Strengths, lastAnalysis!!.filterPassed, parseTimerSeconds(scanBuyTime),
                                    minAlignedFactors = minAlignedFactors,
                                    minScoreDifference = minScoreDifference
                                )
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
                        progress.visibility = View.GONE; label.text = "SCAN"; isEnabled = true; scanInProgress = false
                        lastScanDebug = "Tahap: tangkap API=${captureMs} ms • deteksi=${detectionMs} ms • hitung faktor=${factorMs} ms • tampil UI=diukur saat render\n" +
                            "Total SCAN (tombol sampai semua faktor tampil): menghitung…\n" +
                            "File tangkapan: $lastCaptureFile\nFile bukti: $detectionFile\nFilter tertahan kumulatif: ${filterScanStats()}\nStrength tepat 0 kumulatif: ${factorNeutralStats()}\n$detectionValidation"
                        bindCaptureResult()
                        saveLastScanDisplay()
                        Log.i("BotStockityCandleHistory", saveLastScanCandlesJson(archiveOnly = true))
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
                        finishCapture(null, "tidak ada respons dari API screenshot dalam 2 detik", SystemClock.elapsedRealtime() - scanStartedAt)
                    }
                    processingTimeout = Runnable {
                        finishCapture(null, "API screenshot merespons, tetapi pemrosesan gambar tidak selesai dalam 8 detik", SystemClock.elapsedRealtime() - scanStartedAt)
                    }
                    handler.postDelayed(timeout, 2000L)
                    try {
                        val startScreenshot = {
                            try {
                                service.captureDisplay(onScreenshotReady = { apiMs ->
                                    handler.post {
                                        // Screenshot display sudah diambil; tampilkan panel lagi
                                        // sebelum proses penyalinan bitmap berjalan di background.
                                        handler.removeCallbacks(timeout)
                                        screenshotCallMs = apiMs
                                        restorePanel()
                                        if (!completed.get()) handler.postDelayed(processingTimeout, 8000L)
                                    }
                                }) { bitmap, failure, captureCallMs ->
                                    handler.post { finishCapture(bitmap, failure, captureCallMs) }
                                }
                            } catch (e: Exception) {
                                handler.post {
                                    finishCapture(null, "pemanggilan API screenshot gagal: ${e.message ?: e.javaClass.simpleName}", SystemClock.elapsedRealtime() - scanStartedAt)
                                }
                            }
                        }
                        if (!useWindowCapture) {
                            // Sembunyikan isi panel saja, bukan melepas window dari WindowManager.
                            // Beri satu jeda frame agar Android 11 sempat menggambar chart tanpa overlay.
                            target.visibility = View.INVISIBLE
                            handler.postDelayed({ if (!completed.get()) startScreenshot() }, 90L)
                        } else {
                            startScreenshot()
                        }
                    } catch (e: Exception) {
                        handler.post {
                            finishCapture(null, "pemanggilan API screenshot gagal: ${e.message ?: e.javaClass.simpleName}", SystemClock.elapsedRealtime() - scanStartedAt)
                        }
                    }
                }
            }
            root.addView(body, LinearLayout.LayoutParams(-1, 0, 1f))
            root.post { runLayoutAudit(root) }
            scanButtonView = scanButton
            root.addView(scanButton, LinearLayout.LayoutParams(-1, dp(if (compact) 42 else 46)).apply { topMargin = dp(3) })
        } else {
            compactInfoTextView = text(if (marketActive) "$market  •  PAYOUT $payout" else "Stockity tidak aktif  •  PAYOUT --", 10, MUTED).apply {
                maxLines = 1
                includeFontPadding = false
                setPadding(0, 0, 0, 0)
            }
            root.addView(compactInfoTextView, LinearLayout.LayoutParams(-1, dp(16)))
            compactCountdownTextView = text(compactCountdownLabel(), 10, CYAN).apply {
                maxLines = 1
                includeFontPadding = false
                setPadding(0, 0, 0, 0)
            }
            root.addView(compactCountdownTextView, LinearLayout.LayoutParams(-1, dp(15)))
            compactSignalTextView = text("WAIT", 13, Color.rgb(242, 201, 76)).apply {
                // Preserve the existing left alignment and use the remaining mini-panel height.
                gravity = Gravity.START or Gravity.CENTER_VERTICAL
                includeFontPadding = false
                typeface = android.graphics.Typeface.DEFAULT_BOLD
                setPadding(0, 0, 0, 0)
                maxLines = 2
                ellipsize = android.text.TextUtils.TruncateAt.END
            }
            root.addView(compactSignalTextView, LinearLayout.LayoutParams(-1, 0, 1f).apply {
                topMargin = dp(1)
            })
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
                        if (moved) getSharedPreferences("floating_bar", MODE_PRIVATE).edit().putInt("x", lp.x).putInt("y", lp.y).apply()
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
        val prefs = getSharedPreferences("floating_bar", MODE_PRIVATE)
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
        val compactWidth = (resources.displayMetrics.widthPixels * 0.70f).toInt().coerceAtLeast(dp(120))
        val compactX = prefs.getInt("x", dp(7)).coerceIn(0, (resources.displayMetrics.widthPixels - compactWidth).coerceAtLeast(0))
        val params = WindowManager.LayoutParams(
            if (expanded) WindowManager.LayoutParams.MATCH_PARENT else compactWidth,
            if (expanded) WindowManager.LayoutParams.MATCH_PARENT else dp(58),
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = if (expanded) 0 else compactX
            y = if (expanded) 0 else prefs.getInt("y", dp(36))
        }
        wm.addView(root, params)
        restoreLastScanDisplay()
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

        val textColor = Color.rgb(32, 38, 48)
        val headerColor = Color.rgb(55, 75, 105)
        val lineColor = Color.rgb(218, 224, 233)
        fun dp(value: Int) = (value * density).toInt()

        fun tableCell(value: String, header: Boolean, minWidth: Int): TextView =
            TextView(this).apply {
                text = value
                textSize = if (header) 12f else 13f
                setTextColor(if (header) Color.WHITE else textColor)
                if (header) setTypeface(typeface, android.graphics.Typeface.BOLD)
                setPadding(dp(9), dp(9), dp(9), dp(9))
                gravity = Gravity.CENTER_VERTICAL
                this.minWidth = dp(minWidth)
                if (header) setBackgroundColor(headerColor)
            }

        fun addDebugRow(table: android.widget.TableLayout, values: List<String>, widths: List<Int>, header: Boolean) {
            val row = android.widget.TableRow(this)
            values.forEachIndexed { index, value ->
                row.addView(tableCell(value, header, widths[index]))
            }
            table.addView(row, android.view.ViewGroup.LayoutParams(-2, -2))
            if (!header) {
                table.addView(View(this).apply { setBackgroundColor(lineColor) },
                    android.widget.TableLayout.LayoutParams(-1, dp(1)))
            }
        }

        val body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(8), dp(16), dp(8))
        }

        fun sectionTitle(value: String) {
            body.addView(TextView(this).apply {
                text = value
                textSize = 13f
                setTextColor(headerColor)
                setTypeface(typeface, android.graphics.Typeface.BOLD)
                setPadding(0, dp(12), 0, dp(7))
            })
        }

        sectionTitle("INFORMASI SCAN")
        val infoTable = android.widget.TableLayout(this).apply { isStretchAllColumns = true }
        addDebugRow(infoTable, listOf("Informasi", "Detail"), listOf(145, 230), true)

        val debugLines = lastScanDebug.lines().filter { it.isNotBlank() }
        debugLines.forEachIndexed { index, line ->
            val split = line.indexOf(':')
            val label = if (split > 0) line.substring(0, split).trim() else if (index == 0) "Status" else "Detail"
            val value = if (split > 0) line.substring(split + 1).trim() else line
            addDebugRow(infoTable, listOf(label, value), listOf(145, 230), false)
        }
        addDebugRow(infoTable, listOf("Lokasi file terakhir", lastCaptureFile), listOf(145, 230), false)
        body.addView(infoTable)

        sectionTitle("INFORMASI LAYAR")
        val screenTable = android.widget.TableLayout(this).apply { isStretchAllColumns = true }
        addDebugRow(screenTable, listOf("Parameter", "Nilai"), listOf(145, 230), true)
        listOf(
            "Resolusi layar" to "${metrics.widthPixels} × ${metrics.heightPixels} px",
            "Density" to "%.2f".format(Locale.US, density),
            "Tinggi tersedia" to "$available px (${(available / density).toInt()} dp)",
            "Tinggi konten" to "$contentHeight px (${(contentHeight / density).toInt()} dp)"
        ).forEach { (label, value) ->
            addDebugRow(screenTable, listOf(label, value), listOf(145, 230), false)
        }
        body.addView(screenTable)

        sectionTitle("HASIL AUDIT LAYOUT")
        val auditTable = android.widget.TableLayout(this)
        val auditWidths = listOf(155, 85, 95, 90)
        addDebugRow(auditTable, listOf("Komponen", "Tinggi", "Teks", "Status"), auditWidths, true)
        val auditLines = layoutAuditSummary.lines().filter { it.isNotBlank() }
        val auditSummary = auditLines.firstOrNull().orEmpty()
        val auditRows = auditLines.drop(1)
        auditRows.forEach { line ->
            val kind = line.substringBefore(':').trim()
            val height = Regex("tinggi=([^,]+)").find(line)?.groupValues?.getOrNull(1) ?: "—"
            val text = Regex("teks=([^,]+)").find(line)?.groupValues?.getOrNull(1) ?: "—"
            val status = if (line.endsWith("LULUS")) "LULUS" else if (line.endsWith("GAGAL")) "GAGAL" else "—"
            addDebugRow(auditTable, listOf(kind, height, text, status), auditWidths, false)
        }
        if (auditRows.isEmpty()) {
            addDebugRow(auditTable, listOf("Belum ada audit", "—", "—", "—"), auditWidths, false)
        }
        val auditScroll = android.widget.HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = true
            addView(auditTable, android.view.ViewGroup.LayoutParams(-2, -2))
        }
        body.addView(auditScroll, LinearLayout.LayoutParams(-1, -2))
        body.addView(TextView(this).apply {
            text = auditSummary
            textSize = 12f
            setTextColor(textColor)
            setPadding(0, dp(7), 0, dp(3))
        })

        val scroll = android.widget.ScrollView(this).apply {
            isFillViewport = true
            addView(body, android.view.ViewGroup.LayoutParams(-1, -2))
        }
        val dialog = AlertDialog.Builder(this)
            .setTitle("Debug SCAN")
            .setView(scroll)
            .setNeutralButton("Ekspor riwayat candle", null)
            .setNegativeButton("Reset statistik", null)
            .setPositiveButton("Tutup", null)
            .create()

        // Dialog harus menjadi jendela overlay tersendiri karena panel induk
        // memakai FLAG_NOT_FOCUSABLE.
        dialog.window?.setType(WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY)
        dialog.show()
        dialog.window?.setLayout(
            (resources.displayMetrics.widthPixels * 0.94f).toInt(),
            (resources.displayMetrics.heightPixels * 0.88f).toInt()
        )
        dialog.getButton(AlertDialog.BUTTON_NEGATIVE)?.setOnClickListener {
            resetCumulativeStats()
            dialog.dismiss()
            showDebugScanDialog(root)
        }
        dialog.getButton(AlertDialog.BUTTON_NEUTRAL)?.setOnClickListener {
            val saved = exportCandleHistoryToDownloads()
            val resultDialog = AlertDialog.Builder(this)
                .setMessage(saved)
                .setPositiveButton("Tutup", null)
                .create()
            resultDialog.window?.setType(WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY)
            resultDialog.show()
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
        payoutTextView?.apply { text = payout; setTextColor(if (marketActive) Color.WHITE else MUTED) }
        statusTextView?.text = marketStatusLabel()
        if (!isLastScanDisplayExpired()) {
            marketFilterViews["status"]?.text = compactFilterStatus(lastAnalysis, marketStatusLabel())
        } else {
            showExpiredMarketFilterState()
        }
        timingTextView?.text = if (marketActive) "$buyTime / $expiryTime" else "-- / --"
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
        val elapsed = ((SystemClock.elapsedRealtime() - timerBaseAt) / 1000L).toInt().coerceAtLeast(0)
        val accessibilityBuy = buyTimerBase?.minus(elapsed)?.coerceAtLeast(0)
        val accessibilityExpiry = expiryTimerBase?.minus(elapsed)?.coerceAtLeast(0)
        val prefs = getSharedPreferences("auto_scan_settings", MODE_PRIVATE)
        val useM5 = prefs.getBoolean("enabled_m5", false)
        val useM1 = prefs.getBoolean("enabled", false)
        val period = if (useM5) 300 else 60
        val usePhoneCycle = useM5 || useM1
        val buy = if (usePhoneCycle) phoneCycleRemainingSeconds(period) else accessibilityBuy
        val nowElapsed = SystemClock.elapsedRealtime()
        val pendingExpiryLabel = when {
            pendingSignal != "BUY" && pendingSignal != "SELL" -> null
            pendingEntryStartAt > nowElapsed -> "menunggu entry"
            pendingExpiryAt > nowElapsed -> formatTimer(((pendingExpiryAt - nowElapsed + 999L) / 1000L).toInt())
            else -> "00:00"
        }
        val expiry = if (pendingExpiryLabel != null) null else if (usePhoneCycle) {
            // Tampilan timer umum tetap mengikuti siklus perangkat.
            val elapsedInCycle = period - phoneCycleRemainingSeconds(period)
            (60 - elapsedInCycle).coerceAtLeast(0)
        } else accessibilityExpiry
        fun clock(seconds: Int?) = seconds?.let { "%02d:%02d".format(it / 60, it % 60) } ?: "—"
        val livePeriodSeconds = activeCandlePeriodSeconds()
        // M5 live age must follow the actual five-minute wall-clock boundary.
        // Keep the existing M1 timer-based display path unchanged.
        val age = if (livePeriodSeconds == 300) {
            CandleAgeClock.ageSeconds(System.currentTimeMillis(), livePeriodSeconds)
        } else {
            accessibilityBuy?.let { Math.floorMod(livePeriodSeconds - 30 - it, livePeriodSeconds) }
        }
        if (!scanExpired) {
            marketFilterViews["candle"]?.text = candleStatusText(lastAnalysis, age, true)
        }
        timingTextView?.text = if (pendingExpiryLabel != null) "${clock(buy)} / $pendingExpiryLabel" else if (buy != null && expiry != null) "${clock(buy)} / ${clock(expiry)}" else "-- / --"
    }

    private fun hasFreshMarketRead(): Boolean = lastMarketReadAt > 0L && SystemClock.elapsedRealtime() - lastMarketReadAt <= 3000L

    private fun marketStatusLabel(): String = when {
        hasFreshMarketRead() -> "Market terbaca"
        lastMarketReadAt > 0L -> "Data usang"
        market.contains("Stockity tidak aktif", true) -> "Stockity tidak aktif"
        else -> "Menunggu pembacaan"
    }

    private fun updateMarketFreshness() {
        val fresh = hasFreshMarketRead()
        if (marketActive != fresh) { marketActive = fresh; if (expanded) refreshExpandedPanel() else refreshCompactBar() }
        if (isLastScanDisplayExpired()) showExpiredMarketFilterState()
        else marketFilterViews["status"]?.text = compactFilterStatus(lastAnalysis, marketStatusLabel())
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
        getSharedPreferences("capture_settings", MODE_PRIVATE).getBoolean("save_capture_images", false)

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
        val image = ImageView(this).apply {
            setImageBitmap(bitmap)
            scaleType = ImageView.ScaleType.FIT_CENTER
            adjustViewBounds = true
            setPadding(dp(8), dp(8), dp(8), dp(8))
        }
        val dialog = AlertDialog.Builder(this)
            .setTitle("Bukti deteksi candle")
            .setView(image)
            .setPositiveButton("Tutup", null)
            .create()
        dialog.window?.setType(WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY)
        dialog.show()
        dialog.window?.setLayout(
            (resources.displayMetrics.widthPixels * 0.94f).toInt(),
            (resources.displayMetrics.heightPixels * 0.82f).toInt()
        )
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
        label.text = "SCAN"
        button.isEnabled = true
        scanInProgress = false
    }

    // Countdown siklus dihitung dari jam perangkat (epoch), bukan timer teks Stockity.
    // Nilai dihitung ulang setiap tick sehingga perubahan jam perangkat langsung dikoreksi.
    private fun phoneCycleRemainingSeconds(periodSeconds: Int): Int {
        val nowSeconds = System.currentTimeMillis() / 1000L
        val remainder = Math.floorMod(nowSeconds, periodSeconds.toLong()).toInt()
        return if (remainder == 0) periodSeconds else periodSeconds - remainder
    }

    private fun checkAutoScanSchedule() {
        val prefs = getSharedPreferences("auto_scan_settings", MODE_PRIVATE)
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
        val expiryRemaining = currentTimerSeconds(expiryTimerBase)
        if (expiryRemaining == null || expiryRemaining <= 0) {
            Log.w("BotStockityAutoScan", "Auto Scan dilewati: timer expiry Stockity tidak terbaca/valid")
            lastAutoScanAttemptAt = now
            return
        }
        val button = scanButtonView
        if (button == null || !button.isEnabled) {
            Log.w("BotStockityAutoScan", "Auto Scan belum siap: aksi SCAN belum tersedia")
            return
        }
        lastAutoScanAttemptAt = now
        Log.i("BotStockityAutoScan", "Pemicu Auto Scan ${if (m5) "M5" else "M1"} dari jam HP; countdown siklus ${formatTimer(remaining)}; expiry Stockity ${formatTimer(expiryRemaining)}")
        button.performClick()
    }

    private fun compactCountdownLabel(): String {
        val prefs = getSharedPreferences("auto_scan_settings", MODE_PRIVATE)
        val mode = when {
            prefs.getBoolean("enabled_m5", false) -> "M5"
            prefs.getBoolean("enabled", false) -> "M1"
            else -> "OFF"
        }
        if (mode == "OFF") return "AUTO SCAN OFF"
        if (!marketActive || !hasFreshMarketRead()) return "$mode • menunggu market aktif"
        val remaining = phoneCycleRemainingSeconds(if (mode == "M5") 300 else 60)
        return "$mode • ${formatTimer(remaining)}"
    }
    private fun refreshCompactBar() {
        val countdown = compactCountdownLabel()
        compactCountdownTextView?.text = countdown
        lastRenderedCountdown = countdown
        compactInfoTextView?.apply {
            text = market + "  •  PAYOUT " + payout + "  •  " + marketStatusLabel()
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
                    text = "BUY  ${"%.0f".format(Locale.US, result.buy)}"
                    setTextColor(GREEN)
                }
                result.signal == "SELL" -> {
                    text = "SELL  ${"%.0f".format(Locale.US, result.sell)}"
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
    private fun card(title: String) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL; setPadding(dp(7), dp(3), dp(7), dp(3)); background = rounded(CARD, dp(12))
        addView(text(title, 10, CYAN).apply { letterSpacing = 0.05f; includeFontPadding = false; maxLines = 1 })
    }
    private fun horizontalRow() = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
    private fun weightedCell() = LinearLayout.LayoutParams(0, -1, 1f).apply { marginStart = dp(2); marginEnd = dp(2) }
    private fun miniValueCard(label: String, value: String, color: Int, compact: Boolean) = LinearLayout(this).apply {
        tag = "signal_cell"
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER
        minimumHeight = dp(42)
        setPadding(dp(3), dp(3), dp(3), dp(3))
        background = RippleDrawable(
            ColorStateList.valueOf(Color.argb(48, 35, 205, 220)),
            GradientDrawable().apply {
                setColor(Color.rgb(27, 45, 68))
                cornerRadius = dp(11).toFloat()
                setStroke(dp(1), Color.rgb(43, 78, 108))
            },
            null
        )
        addView(text(label, 10, CYAN).apply {
            gravity = Gravity.CENTER; includeFontPadding = false; maxLines = 1
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            if (Build.VERSION.SDK_INT >= 26) setAutoSizeTextTypeUniformWithConfiguration(9, 10, 1, android.util.TypedValue.COMPLEX_UNIT_SP)
        })
        addView(text(value, if (compact) 12 else 14, color).apply {
            gravity = Gravity.CENTER; includeFontPadding = false; maxLines = 1
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            if (Build.VERSION.SDK_INT >= 26) setAutoSizeTextTypeUniformWithConfiguration(10, 14, 1, android.util.TypedValue.COMPLEX_UNIT_SP)
        })
        val valueView = getChildAt(1) as TextView
        signalValueViews[label] = valueView
        if (label == "BUY" || label == "SELISIH" || label == "SELL") {
            val tint = when (label) { "BUY" -> GREEN; "SELL" -> RED; else -> CYAN }
            val progress = ProgressBar(this@OverlayService, null, android.R.attr.progressBarStyleHorizontal).apply {
                max = 100
                this.progress = 0
                progressTintList = ColorStateList.valueOf(tint)
                progressBackgroundTintList = ColorStateList.valueOf(Color.rgb(67, 82, 103))
            }
            signalProgressViews[label] = progress
            addView(progress, LinearLayout.LayoutParams(-1, dp(5)).apply {
                setMargins(dp(7), dp(2), dp(7), dp(2))
            })
        }
        val hintView = text(if (label == "SIGNAL") "Menunggu SCAN" else "", 8, MUTED).apply {
            gravity = Gravity.CENTER; maxLines = 1; includeFontPadding = false
            visibility = if (label == "SIGNAL") View.VISIBLE else View.INVISIBLE
        }
        if (label == "SIGNAL") signalReasonView = hintView
        addView(hintView)
    }
    private fun factorTile(name: String, compact: Boolean, active: Boolean) = LinearLayout(this).apply {
        tag = "factor_tile"
        orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER; isClickable = true; isFocusable = true; setPadding(dp(4), dp(2), dp(4), dp(2))
        background = RippleDrawable(
            ColorStateList.valueOf(Color.argb(55, 35, 205, 220)),
            GradientDrawable().apply {
                setColor(Color.rgb(27, 45, 68))
                cornerRadius = dp(12).toFloat()
                setStroke(dp(1), Color.rgb(43, 91, 119))
            },
            null
        )
        addView(text(name, 11, CYAN).apply {
            gravity = Gravity.CENTER; maxLines = 1; includeFontPadding = false
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            if (Build.VERSION.SDK_INT >= 26) setAutoSizeTextTypeUniformWithConfiguration(9, 11, 1, android.util.TypedValue.COMPLEX_UNIT_SP)
        })
        val value = text(if (active) "BUY -- | SELL --" else "Belum aktif", 11, Color.WHITE).apply {
            gravity = Gravity.CENTER; maxLines = 1; includeFontPadding = false
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            if (Build.VERSION.SDK_INT >= 26) setAutoSizeTextTypeUniformWithConfiguration(9, 11, 1, android.util.TypedValue.COMPLEX_UNIT_SP)
        }
        val progress = ProgressBar(this@OverlayService, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            progress = 50
            progressTintList = ColorStateList.valueOf(GREEN)
            progressBackgroundTintList = ColorStateList.valueOf(Color.rgb(67, 82, 103))
            progressDrawable?.setTintList(ColorStateList.valueOf(GREEN))
            visibility = if (active) View.VISIBLE else View.GONE
        }
        val label = text("Belum dipindai", 10, MUTED).apply {
            gravity = Gravity.CENTER; maxLines = 1; includeFontPadding = false
            if (Build.VERSION.SDK_INT >= 26) setAutoSizeTextTypeUniformWithConfiguration(9, 10, 1, android.util.TypedValue.COMPLEX_UNIT_SP)
            visibility = if ((compact && name != "Candlestick" && name != "Bollinger + EMA") || !active) View.GONE else View.VISIBLE
        }
        factorValueViews[name] = value; factorLabelViews[name] = label; factorProgressViews[name] = progress
        addView(value)
        addView(progress, LinearLayout.LayoutParams(-1, dp(5)).apply { setMargins(dp(8), dp(2), dp(8), dp(2)) })
        addView(label)
        if (active) {
            updateFactorTile(name, lastAnalysis)
            lastStage5CReadings[name]?.let { updateStage5CTile(name, it) }
        }
        setOnClickListener {
            if (active) {
                val detailText = factorDetails[name] ?: "Belum ada hasil. Tekan SCAN."
                val density = resources.displayMetrics.density
                fun detailDp(value: Int) = (value * density).toInt()
                val detailBody = LinearLayout(this@OverlayService).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding(detailDp(16), detailDp(8), detailDp(16), detailDp(8))
                }
                val detailTable = android.widget.TableLayout(this@OverlayService).apply {
                    isStretchAllColumns = true
                }
                val detailLines = detailText.lines().filter { it.isNotBlank() }
                detailLines.forEachIndexed { index, line ->
                    val separator = line.indexOf(':')
                    val key = if (separator > 0) line.substring(0, separator).trim() else "Detail"
                    val valueText = if (separator > 0) line.substring(separator + 1).trim() else line
                    val tableRow = android.widget.TableRow(this@OverlayService)
                    val keyView = text(key, 12, Color.DKGRAY).apply {
                        setTypeface(typeface, android.graphics.Typeface.BOLD)
                        setPadding(detailDp(8), detailDp(10), detailDp(8), detailDp(10))
                        gravity = Gravity.CENTER_VERTICAL
                        minWidth = detailDp(112)
                    }
                    val valueView = text(valueText, 13, Color.DKGRAY).apply {
                        setPadding(detailDp(8), detailDp(10), detailDp(8), detailDp(10))
                        gravity = Gravity.CENTER_VERTICAL
                    }
                    tableRow.addView(keyView, android.widget.TableRow.LayoutParams(0, -2, 0.42f))
                    tableRow.addView(valueView, android.widget.TableRow.LayoutParams(0, -2, 0.58f))
                    detailTable.addView(tableRow, android.widget.TableLayout.LayoutParams(-1, -2))
                    if (index < detailLines.lastIndex) {
                        detailTable.addView(View(this@OverlayService).apply {
                            setBackgroundColor(Color.rgb(218, 224, 233))
                        }, android.widget.TableLayout.LayoutParams(-1, detailDp(1)))
                    }
                }
                detailBody.addView(detailTable)
                val detailScroll = android.widget.ScrollView(this@OverlayService).apply {
                    isFillViewport = true
                    addView(detailBody, android.view.ViewGroup.LayoutParams(-1, -2))
                }
                val dialog = AlertDialog.Builder(this@OverlayService).setTitle(name)
                    .setView(detailScroll)
                    .setPositiveButton("Tutup", null).create()
                dialog.window?.setType(WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY)
                dialog.show()
                dialog.window?.setLayout(
                    (resources.displayMetrics.widthPixels * 0.92f).toInt(),
                    android.view.WindowManager.LayoutParams.WRAP_CONTENT
                )
            }
        }
    }

    private fun updateFactorTile(name: String, result: MarketAnalysisResult?) {
        val reading = when (name) { "Trend" -> result?.trend; "Momentum" -> result?.momentum; "Price Action" -> result?.priceAction; "Support / Resistance" -> result?.supportResistance; else -> null }
        val value = factorValueViews[name] ?: return
        val label = factorLabelViews[name]
        if (reading == null) {
            value.text = "BUY -- | SELL --"; label?.text = "Belum dipindai"
            factorDetails[name] = "Data candle belum cukup untuk menghitung faktor."
            return
        }
        value.text = "BUY ${reading.buy} | SELL ${reading.sell}"
        value.animate().cancel()
        value.alpha = 0.72f
        value.translationY = dp(2).toFloat()
        value.animate().alpha(1f).translationY(0f).setDuration(220L).start()
        factorProgressViews[name]?.setProgress(reading.buy.coerceIn(0, 100), true)
        label?.text = reading.label
        label?.setTextColor(when {
            reading.label.contains("bull", true) -> GREEN
            reading.label.contains("bear", true) -> RED
            else -> MUTED
        })
        factorDetails[name] = reading.detail + "\nStrength: ${"%.3f".format(Locale.US, reading.strength)}" +
            "\nDampak: ${"%.4f".format(Locale.US, reading.impact)}" +
            "\nBobot: ${(reading.weight * 100).toInt()}%"
    }

    private fun updateStage5CTile(name: String, reading: Stage5CReading) {
        // Hasil tetap disimpan meskipun kartu faktor sedang tidak terpasang di panel mini.
        lastStage5CReadings[name] = reading
        factorValueViews[name]?.let { value ->
            value.text = "BUY ${reading.buy} | SELL ${reading.sell}"
            value.animate().cancel()
            value.alpha = 0.72f
            value.translationY = dp(2).toFloat()
            value.animate().alpha(1f).translationY(0f).setDuration(220L).start()
        }
        factorProgressViews[name]?.setProgress(reading.buy.coerceIn(0, 100), true)
        factorLabelViews[name]?.apply {
            text = reading.label
            setTextColor(when {
                reading.label.contains("bull", true) -> GREEN
                reading.label.contains("bear", true) -> RED
                else -> MUTED
            })
        }
        factorDetails[name] = reading.detail
    }

    private fun applyStage5A(result: MarketAnalysisResult) {
        updateFactorTile("Trend", result); updateFactorTile("Momentum", result)
        updateFactorTile("Price Action", result); updateFactorTile("Support / Resistance", result)
        marketFilterViews["status"]?.text = compactFilterStatus(result, marketStatusLabel())
        val liveAge = currentTimerSeconds(buyTimerBase)?.let { Math.floorMod(30 - it, 60) }
        marketFilterViews["candle"]?.text = candleStatusText(result, liveAge, marketActive)
    }

    private fun candleStatusText(result: MarketAnalysisResult?, liveAge: Int?, active: Boolean): String {
        val live = if (!active) "live —" else liveAge?.let { "live ${it} dtk" } ?: "live timer tidak terbaca"
        val scanDecision = result?.temporaryDecision ?: "menunggu SCAN"
        return "$live • SCAN: $scanDecision"
    }

    private fun currentTimerSeconds(base: Int?): Int? {
        if (base == null) return null
        val elapsed = ((SystemClock.elapsedRealtime() - timerBaseAt) / 1000L).toInt().coerceAtLeast(0)
        return (base - elapsed).coerceAtLeast(0)
    }

    private fun activeCandlePeriodSeconds(): Int =
        if (getSharedPreferences("auto_scan_settings", MODE_PRIVATE).getBoolean("enabled_m5", false)) 300 else 60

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

    private fun saveLastScanCandlesJson(archiveOnly: Boolean = false): String {
        if (lastDetectedCandles.isEmpty()) return "Gagal: belum ada data candle dari SCAN terakhir."
        if (!archiveOnly && Build.VERSION.SDK_INT < 29) return "Gagal: penyimpanan Download/BotStockity memerlukan Android 10+."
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
            put("nodeAccessMissing", JSONArray().apply { if (nodeChartTopScreen < 0) put("timer chart (Waktu untuk membeli / Hingga kedaluwarsa) atau landmark atas"); if (nodeChartBottomScreen < 0) put("label waktu sumbu X (format mm:ss) atau landmark bawah"); if (nodeScreenWidth <= 0) put("screen_width"); if (nodeScreenHeight <= 0) put("screen_height") })
            put("screenWidth", nodeScreenWidth)
            put("screenHeight", nodeScreenHeight)
        })
        root.put("savedAt", SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ssXXX", Locale.US).format(Date()))
        root.put("scanAt", scanStartedAtIso)
        root.put("scanBuyTime", scanBuyTime)
        root.put("scanExpiryTime", scanExpiryTime)
        root.put("saveBuyTime", currentTimerSeconds(buyTimerBase)?.let { formatTimer(it) } ?: "tidak terbaca")
        root.put("saveExpiryTime", currentTimerSeconds(expiryTimerBase)?.let { formatTimer(it) } ?: "tidak terbaca")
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
            put("stockityTimerAgeComparisonSeconds", lastStockityTimerAgeAtScan ?: JSONObject.NULL)
            put("phoneClockAtScanEpochMillis", lastPhoneClockAtScanMillis ?: JSONObject.NULL)
            put("phoneClockSource", "System.currentTimeMillis; Android device clock; network time synchronization expected")
            put("stockityTimerAgeDifferenceSeconds", if (lastTemporaryAgeAtScan != null && lastStockityTimerAgeAtScan != null) kotlin.math.abs(lastTemporaryAgeAtScan!! - lastStockityTimerAgeAtScan!!) else JSONObject.NULL)
            val validityPrefs = getSharedPreferences("signal_validity_settings", MODE_PRIVATE)
            val timeframeKey = if (lastScanCandlePeriodSeconds == 300) "m5" else "m1"
            put("temporaryAgeLimitSeconds", validityPrefs.getInt("candle_age_seconds_$timeframeKey", 45).coerceIn(1, if (lastScanCandlePeriodSeconds == 300) 299 else 59))
            put("temporaryAgeLimitEnabled", validityPrefs.getBoolean("candle_age_enabled_$timeframeKey", true))
            put("signalExpiryCutoffEnabled", validityPrefs.getBoolean("expiry_enabled_$timeframeKey", true))
            put("signalExpiryCutoffSeconds", validityPrefs.getInt("expiry_seconds_$timeframeKey", 10).coerceIn(1, 59))
            put("validitySettingsTimeframe", timeframeKey.uppercase(Locale.US))
            put("candlePeriodSeconds", lastScanCandlePeriodSeconds)
            put("timeframeAtScan", if (lastScanCandlePeriodSeconds == 300) "M5" else "M1")
            put("temporaryAgeFormula", "M1: second_HP; M5: (minute_HP mod 5) * 60 + second_HP")
            put("temporaryAgeComparisonFormula", "(candlePeriodSeconds - 30 - buyTimerSeconds) mod candlePeriodSeconds; diagnostic only")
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
                !getSharedPreferences("signal_validity_settings", MODE_PRIVATE).getBoolean("candle_age_enabled_${if (lastScanCandlePeriodSeconds == 300) "m5" else "m1"}", true) -> "batas umur OFF: candle sementara diikutkan"
                temporaryIncluded -> "umur jam HP >= ${getSharedPreferences("signal_validity_settings", MODE_PRIVATE).getInt("candle_age_seconds_${if (lastScanCandlePeriodSeconds == 300) "m5" else "m1"}", 45).coerceIn(1, if (lastScanCandlePeriodSeconds == 300) 299 else 59)} detik"
                else -> "umur jam HP < ${getSharedPreferences("signal_validity_settings", MODE_PRIVATE).getInt("candle_age_seconds_${if (lastScanCandlePeriodSeconds == 300) "m5" else "m1"}", 45).coerceIn(1, if (lastScanCandlePeriodSeconds == 300) 299 else 59)} detik"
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
        root.put("factorStrengths", factors)
        val diagnostics = JSONObject()
        result?.trendDiagnostics?.let { d -> diagnostics.put("trend", JSONObject().apply { d.forEach { (k,v) -> put(k,v) } }) }
        result?.momentumDiagnostics?.let { d -> diagnostics.put("momentum", JSONObject().apply { d.forEach { (k,v) -> put(k,v) } }) }
        diagnostics.put("stage5B", JSONObject().apply { lastStage5BDiagnostics.forEach { (k,v) -> put(k,v) } })
        diagnostics.put("stage5C", JSONObject().apply { lastStage5CDiagnostics.forEach { (k,v) -> put(k,v) } })
        root.put("diagnostics", diagnostics)
        val filename = "scan_candles_" + SimpleDateFormat("yyyyMMdd_HHmmss_SSS", Locale.US).format(Date()) + ".json"
        if (archiveOnly) {
            return try {
                val directory = File(filesDir, "candle_scan_history")
                if (!directory.exists()) directory.mkdirs()
                File(directory, filename).writeText(root.toString(2), Charsets.UTF_8)
                val oldFiles = directory.listFiles { file -> file.isFile && file.name.endsWith(".json") }?.sortedBy { it.lastModified() }.orEmpty()
                oldFiles.take((oldFiles.size - 100).coerceAtLeast(0)).forEach { it.delete() }
                "Arsip lokal tersimpan"
            } catch (e: Exception) {
                "Gagal mengarsipkan JSON lokal: " + (e.message ?: e.javaClass.simpleName)
            }
        }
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


    private fun exportCandleHistoryToDownloads(): String {
        if (Build.VERSION.SDK_INT < 29) return "Ekspor riwayat memerlukan Android 10+."
        val directory = File(filesDir, "candle_scan_history")
        val files = directory.listFiles { file -> file.isFile && file.name.endsWith(".json") }
            ?.sortedBy { it.name }.orEmpty()
        if (files.isEmpty()) return "Belum ada riwayat deteksi candle tersimpan."
        return try {
            val scans = JSONArray()
            files.forEach { file -> scans.put(JSONObject(file.readText(Charsets.UTF_8))) }
            val archive = JSONObject()
            archive.put("schema", "BotStockity.CandleDetectionHistory.v1")
            archive.put("scanCount", scans.length())
            archive.put("scans", scans)
            val filename = "botstockity_candle_history_" + SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date()) + ".json"
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, filename)
                put(MediaStore.MediaColumns.MIME_TYPE, "application/json")
                put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/BotStockity")
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            val uri = contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: return "Gagal membuat arsip JSON."
            try {
                contentResolver.openOutputStream(uri)?.bufferedWriter(Charsets.UTF_8)?.use { it.write(archive.toString(2)) }
                    ?: throw IllegalStateException("stream berkas tidak tersedia")
                contentResolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
                "Riwayat candle berhasil diekspor. Jumlah SCAN: " + scans.length()
            } catch (e: Exception) {
                contentResolver.delete(uri, null, null)
                throw e
            }
        } catch (e: Exception) {
            "Gagal mengekspor riwayat: " + (e.message ?: e.javaClass.simpleName)
        }
    }

    private fun saveLastScanDisplay() {
        val result = lastStage6Result ?: return
        val factors = factorValueViews.keys.associateWith { name ->
            FactorDisplaySnapshot(factorValueViews[name]?.text?.toString().orEmpty(), factorLabelViews[name]?.text?.toString().orEmpty(), factorDetails[name].orEmpty())
        }
        val expiryAt = if (result.signal == "BUY" || result.signal == "SELL") {
            val validityPrefs = getSharedPreferences("signal_validity_settings", MODE_PRIVATE)
            val timeframeKey = if (lastScanCandlePeriodSeconds == 300) "m5" else "m1"
            val cutoffEnabled = validityPrefs.getBoolean("expiry_enabled_$timeframeKey", true)
            val cutoffSeconds = validityPrefs.getInt("expiry_seconds_$timeframeKey", 10).coerceIn(1, 59)
            if (cutoffEnabled && pendingExpiryAt > 0L) pendingExpiryAt - cutoffSeconds * 1000L
            else pendingExpiryAt
        } else {
            parseTimerSeconds(scanExpiryTime)?.let { lastScanStartedElapsed + it * 1000L } ?: 0L
        }
        lastScanDisplayState.save(LastScanDisplaySnapshot(result.signal, "%.3f".format(Locale.US, result.score), "%.1f%%".format(Locale.US, result.buy), "%.1f%%".format(Locale.US, result.difference), "%.1f%%".format(Locale.US, result.sell), result.waitReason, factors, marketFilterViews["status"]?.text?.toString() ?: compactFilterStatus(lastAnalysis, marketStatusLabel()), marketFilterViews["candle"]?.text?.toString() ?: candleStatusText(lastAnalysis, null, marketActive), captureResultText, lastScanStartedElapsed, expiryAt, scanBuyTime, scanExpiryTime, currentTimerSeconds(buyTimerBase)?.let(::formatTimer) ?: "tidak terbaca", currentTimerSeconds(expiryTimerBase)?.let(::formatTimer) ?: "tidak terbaca"))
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
        saved.factors.forEach { (name, item) -> factorValueViews[name]?.text = item.value; factorLabelViews[name]?.text = item.label; factorDetails[name] = item.detail }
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
        val prefs = getSharedPreferences("auto_scan_settings", MODE_PRIVATE)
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
        val signalColor = when (r.signal) {
            "BUY" -> GREEN
            "SELL" -> RED
            else -> CYAN
        }
        val signalText = when (r.signal) {
            "BUY" -> "▲ BUY"
            "SELL" -> "▼ SELL"
            else -> "● WAIT"
        }
        fun animateValue(view: TextView?, value: String, color: Int? = null) {
            view ?: return
            view.text = value
            if (color != null) view.setTextColor(color)
            view.animate().cancel()
            view.alpha = 0.72f
            view.translationY = dp(2).toFloat()
            view.animate().alpha(1f).translationY(0f).setDuration(220L).start()
        }
        fun setProgress(label: String, value: Double) {
            val bar = signalProgressViews[label] ?: return
            val target = value.toInt().coerceIn(0, 100)
            if (Build.VERSION.SDK_INT >= 24) bar.setProgress(target, true) else bar.progress = target
        }
        animateValue(signalValueViews["SIGNAL"], signalText, signalColor)
        animateValue(signalValueViews["SCORE"], "%.3f".format(Locale.US, r.score), Color.WHITE)
        animateValue(signalValueViews["BUY"], "%.1f%%".format(Locale.US, r.buy), GREEN)
        animateValue(signalValueViews["SELISIH"], "%.1f%%".format(Locale.US, r.difference), CYAN)
        animateValue(signalValueViews["SELL"], "%.1f%%".format(Locale.US, r.sell), RED)
        setProgress("BUY", r.buy)
        setProgress("SELISIH", r.difference)
        setProgress("SELL", r.sell)
        val directionLabel = if (r.signal == "BUY") "BUY" else "SELL"
        val alignedCount = if (r.signal == "BUY") r.buyAlignedFactors else r.sellAlignedFactors
        signalReasonView?.apply {
            text = if (r.signal == "WAIT") r.waitReason else
                "Faktor searah $directionLabel: $alignedCount/6"
            setTextColor(if (r.signal == "WAIT") MUTED else signalColor)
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

    private fun signalLogFile() = File(filesDir, "stockity_signal_log.csv")

    private fun appendSignalCsv(values: List<String>) {
        try {
            val file = signalLogFile()
            val addedCsvColumns = ",candleAgePhoneSeconds,stockityTimerAgeComparisonSeconds,candleAgeDifferenceSeconds,candleAgeTimeframe,phoneClockAtScan"
            if (file.exists() && file.length() > 0L) {
                val existingCsv = file.readText(Charsets.UTF_8)
                val firstLine = existingCsv.substringBefore("\n")
                if (!firstLine.contains("candleAgePhoneSeconds")) {
                    val migratedCsv = firstLine + addedCsvColumns + existingCsv.removePrefix(firstLine)
                    file.writeText(migratedCsv, Charsets.UTF_8)
                }
            }
            if (!file.exists() || file.length() == 0L) {
                openFileOutput(file.name, MODE_APPEND).bufferedWriter(Charsets.UTF_8).use {
                    it.appendLine("eventType,scanId,time,apkVersion,market,payout,trend,priceAction,supportResistance,momentum,candlestick,bollingerEma,score,signal,waitReason,buyTime,expiryTime,entryPrice,entryPriceReason,outcome,outcomeMode,expiryPrice,payoutReference,payoutLatest,candleAgePhoneSeconds,stockityTimerAgeComparisonSeconds,candleAgeDifferenceSeconds,candleAgeTimeframe,phoneClockAtScan")
                }
            }
            openFileOutput(file.name, MODE_APPEND).bufferedWriter(Charsets.UTF_8).use { out ->
                val period = lastScanCandlePeriodSeconds
                val phoneAge = lastTemporaryAgeAtScan?.toString() ?: ""
                val stockityAge = lastStockityTimerAgeAtScan?.toString() ?: ""
                val ageDifference = if (phoneAge.isNotBlank() && stockityAge.isNotBlank()) kotlin.math.abs(phoneAge.toInt() - stockityAge.toInt()).toString() else ""
                val clockAtScan = lastPhoneClockAtScanMillis?.let { SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US).format(Date(it)) } ?: ""
                val enrichedValues = values + listOf(phoneAge, stockityAge, ageDifference, if (period == 300) "M5" else "M1", clockAtScan)
                out.appendLine(Stage6Engine.csvRow(enrichedValues))
            }
        } catch (e: Exception) {
            Log.e("BotStockitySignalLog", "Gagal menulis CSV sinyal", e)
        }
    }

    private fun recordRejectedScan(reason: String) {
        lastTemporaryAgeAtScan = null
        lastStockityTimerAgeAtScan = null
        lastPhoneClockAtScanMillis = null
        val logMarket = if (marketActive) market else "tidak aktif"
        val logPayout = if (marketActive) payout else "tidak terbaca"
        val waitReason = "SCAN gagal: $reason"
        lastStage6Result = Stage6Result(0.0, 50.0, 50.0, 0.0, "WAIT", waitReason, 0, 0, 0)
        updateSignalViews()
        val version = packageManager.getPackageInfo(packageName, 0).versionName ?: "tidak diketahui"
        appendSignalCsv(listOf(
            "SCAN", lastScanId, scanStartedAtIso, version, logMarket, logPayout,
            "", "", "", "", "", "", "", "WAIT", waitReason, scanBuyTime, scanExpiryTime,
            "", lastScanPriceReason, "", "", ""
        ))
        val prefs = getSharedPreferences("stockity_signal_stats", MODE_PRIVATE)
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
            "SCAN", lastScanId, scanStartedAtIso, version, market, payout,
            *strengths.map { it.toString() }.toTypedArray(),
            result.score.toString(), result.signal, result.waitReason, scanBuyTime, scanExpiryTime,
            lastScanPrice?.toString() ?: "", lastScanPriceReason, "", "", "", payoutReference(), payout
        ))
        val prefs = getSharedPreferences("stockity_signal_stats", MODE_PRIVATE)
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
        if (result.signal == "BUY" || result.signal == "SELL") {
            pendingSignal = result.signal
            pendingScanId = lastScanId
            pendingMarket = market
            pendingPayout = payout
            // Harga SCAN tetap tersimpan pada baris SCAN untuk referensi.
            // Harga entry hasil evaluasi harus berasal dari pembacaan setelah candle entry dibuka.
            pendingEntryPrice = null
            pendingEntryCaptureAttempted = false
            // EXP dimulai pada pembukaan candle entry berikutnya, bukan saat SCAN/sinyal muncul.
            // M1/M5 mengikuti batas siklus jam perangkat; durasi EXP tetap 1 menit.
            val prefs = getSharedPreferences("auto_scan_settings", MODE_PRIVATE)
            val periodSeconds = if (prefs.getBoolean("enabled_m5", false)) 300 else 60
            val nowWall = System.currentTimeMillis()
            val nowElapsed = SystemClock.elapsedRealtime()
            val remainder = Math.floorMod(nowWall / 1000L, periodSeconds.toLong()).toInt()
            val secondsToEntry = if (remainder == 0) 0 else periodSeconds - remainder
            pendingEntryStartAt = nowElapsed + secondsToEntry * 1000L
            pendingExpiryAt = pendingEntryStartAt + 60_000L
            pendingManualReady = false
            pendingOutcomeRecorded = false
        }
    }

    private fun isAnalysisLocked(): Boolean {
        if (pendingSignal != "BUY" && pendingSignal != "SELL") return false
        // Jika timer EXP tidak terbaca, pertahankan kunci sampai pengguna
        // mengonfirmasi EXP selesai dari dialog sinyal.
        if (pendingExpiryAt <= 0L) return true
        return SystemClock.elapsedRealtime() < pendingExpiryAt
    }

    private fun checkPendingSignalExpiry() {
        if (pendingSignal == null || pendingOutcomeRecorded) return
        val nowElapsed = SystemClock.elapsedRealtime()
        if (pendingExpiryAt <= 0L) return

        // Ambil harga entry setelah candle entry benar-benar dimulai.
        // Percobaan hanya sekali agar harga yang datang terlambat tidak menggantikan entry.
        if (!pendingEntryCaptureAttempted && nowElapsed >= pendingEntryStartAt) {
            pendingEntryCaptureAttempted = true
            val entryFresh = latestPriceReadAt > 0L && nowElapsed - latestPriceReadAt <= 3000L
            pendingEntryPrice = if (entryFresh) parsePriceValue(latestPriceText) else null
        }

        if (nowElapsed < pendingExpiryAt) return
        pendingManualReady = true
        val exitFresh = latestPriceReadAt > 0L && nowElapsed - latestPriceReadAt <= 3000L
        val exitPrice = if (exitFresh) parsePriceValue(latestPriceText) else null
        val entry = pendingEntryPrice
        if (entry != null && exitPrice != null) {
            val signal = pendingSignal
            val outcome = when {
                exitPrice == entry -> "BATAL"
                signal == "BUY" && exitPrice > entry -> "MENANG"
                signal == "SELL" && exitPrice < entry -> "MENANG"
                else -> "KALAH"
            }
            recordSignalOutcome(outcome, "otomatis", exitPrice)
        }
    }

    private fun recordSignalOutcome(outcome: String, mode: String, expiryPrice: Double? = null) {
        if (pendingOutcomeRecorded || pendingSignal == null) return
        val time = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ssXXX", Locale.US).format(Date())
        val version = packageManager.getPackageInfo(packageName, 0).versionName ?: "tidak diketahui"
        appendSignalCsv(listOf(
            "OUTCOME", pendingScanId, time, version, pendingMarket, pendingPayout,
            "", "", "", "", "", "", "", pendingSignal ?: "", "", "",
            "", pendingEntryPrice?.toString() ?: "", "", outcome, mode, expiryPrice?.toString() ?: ""
        ))
        val prefs = getSharedPreferences("stockity_signal_stats", MODE_PRIVATE)
        val key = when (outcome) { "MENANG" -> "win"; "KALAH" -> "loss"; else -> "cancel" }
        prefs.edit().putInt("market:$pendingMarket:$key", prefs.getInt("market:$pendingMarket:$key", 0) + 1).apply()
        pendingOutcomeRecorded = true
        lastOutcomeDisplay = "$outcome • $mode"
        signalReasonView?.text = "HASIL: $lastOutcomeDisplay"
        pendingSignal = null
        pendingManualReady = false
        pendingEntryCaptureAttempted = false
        pendingEntryStartAt = 0L
        pendingExpiryAt = 0L
        pendingEntryPrice = null
    }

    private var activeSignalDialog: AlertDialog? = null
    private fun dialogSafeDismiss() { activeSignalDialog?.dismiss(); activeSignalDialog = null }

    private fun showSignalDialog() {
        val result = lastStage6Result
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(8), dp(18), dp(8))
            val signalSummary = if (result == null) "Belum ada hasil SCAN." else {
                val scoreText = "%.4f".format(Locale.US, result.score)
                val buyText = "%.1f".format(Locale.US, result.buy)
                val differenceText = "%.1f".format(Locale.US, result.difference)
                val sellText = "%.1f".format(Locale.US, result.sell)
                val reasonText = result.waitReason.ifBlank { "Ambang dan seluruh syarat sinyal terpenuhi." }
                "Sinyal: ${result.signal}\nScore: $scoreText\nBUY: $buyText • SELISIH: $differenceText • SELL: $sellText\nAlasan: $reasonText"
            }
            addView(text(signalSummary, 13, Color.WHITE))
            if (lastOutcomeDisplay.isNotBlank()) {
                addView(text("Hasil terakhir: $lastOutcomeDisplay", 12, GREEN))
            }
            if (pendingSignal != null) {
                val nowElapsed = SystemClock.elapsedRealtime()
                val expiryStatus = when {
                    pendingManualReady -> "EXP selesai. Catat hasil manual:"
                    pendingEntryStartAt > nowElapsed -> "Sinyal $pendingSignal terkunci. Menunggu candle entry dibuka."
                    pendingExpiryAt > nowElapsed -> "EXP berjalan: ${formatTimer(((pendingExpiryAt - nowElapsed + 999L) / 1000L).toInt())}."
                    else -> "EXP selesai. Catat hasil manual:"
                }
                addView(text(expiryStatus, 12, CYAN))
                if (pendingExpiryAt <= 0L && !pendingManualReady) {
                    addView(Button(this@OverlayService).apply {
                        text = "KONFIRMASI EXPIRY SELESAI"
                        setOnClickListener {
                            pendingManualReady = true
                            dialogSafeDismiss()
                            showSignalDialog()
                        }
                    })
                }
                if (pendingManualReady) {
                    val row = LinearLayout(this@OverlayService).apply { orientation = LinearLayout.HORIZONTAL }
                    listOf("MENANG", "KALAH", "BATAL").forEach { outcome ->
                        val b = Button(this@OverlayService).apply {
                            text = outcome
                            textSize = 10f
                            setOnClickListener {
                                recordSignalOutcome(outcome, "manual")
                                dialogSafeDismiss()
                                showSignalDialog()
                            }
                        }
                        row.addView(b, LinearLayout.LayoutParams(0, dp(44), 1f).apply { marginEnd = dp(3) })
                    }
                    addView(row)
                }
            }
            addView(Button(this@OverlayService).apply {
                text = "PENGATURAN SINYAL"
                setOnClickListener { showSignalSettingsDialog() }
            })
            addView(Button(this@OverlayService).apply {
                text = "STATISTIK SINYAL"
                setOnClickListener { showSignalStatsDialog() }
            })
        }
        val dialog = AlertDialog.Builder(this).setTitle("Sinyal dan hasil").setView(content)
            .setPositiveButton("Tutup", null).create()
        dialog.window?.setType(WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY)
        activeSignalDialog = dialog
        dialog.show()
    }

    private fun showSignalSettingsDialog() {
        val prefs = getSharedPreferences("signal_settings", MODE_PRIVATE)
        val factors = prefs.getInt("min_aligned_factors", Stage6Engine.MIN_ALIGNED_FACTORS).coerceIn(3, 6)
        val difference = prefs.getInt("min_score_difference", 10).let { if (it < 5) 10 else it.coerceAtMost(30) }
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(8), dp(18), dp(8))
            addView(text("Berlaku sama untuk BUY dan SELL. Ambang score otomatis mengikuti selisih yang dipilih. Formula dan bobot faktor tetap.", 12, MUTED))
            addView(Button(this@OverlayService).apply {
                text = "Minimal faktor searah: $factors/6"
                setOnClickListener {
                    val options = (3..6).map { "$it/6 faktor" }.toTypedArray()
                    val choiceDialog = AlertDialog.Builder(this@OverlayService).setTitle("Minimal faktor searah")
                        .setSingleChoiceItems(options, factors - 3) { choiceDialog, which ->
                            val selected = which + 3
                            prefs.edit().putInt("min_aligned_factors", selected).apply()
                            text = "Minimal faktor searah: $selected/6"
                            choiceDialog.dismiss()
                            android.widget.Toast.makeText(this@OverlayService, "Minimal faktor $selected/6 disimpan.", android.widget.Toast.LENGTH_SHORT).show()
                        }.setNegativeButton("Batal", null).create()
                    choiceDialog.window?.setType(WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY)
                    choiceDialog.show()
                }
            })
            addView(Button(this@OverlayService).apply {
                text = "Minimal selisih skor / ambang score: $difference poin / ±${"%.3f".format(Locale.US, difference / 100.0)}"
                setOnClickListener {
                    val values = listOf(5, 10, 15, 20, 25, 30)
                    val options = values.map { "$it poin (score ±${"%.3f".format(Locale.US, it / 100.0)})" }.toTypedArray()
                    val choiceDialog = AlertDialog.Builder(this@OverlayService).setTitle("Minimal selisih skor BUY–SELL")
                        .setSingleChoiceItems(options, values.indexOf(difference).coerceAtLeast(0)) { choiceDialog, which ->
                            val selected = values[which]
                            prefs.edit().putInt("min_score_difference", selected).apply()
                            text = "Minimal selisih skor / ambang score: $selected poin / ±${"%.3f".format(Locale.US, selected / 100.0)}"
                            choiceDialog.dismiss()
                            val note = "Disimpan: selisih minimal $selected poin dan ambang score ±${"%.3f".format(Locale.US, selected / 100.0)}. Berlaku pada SCAN berikutnya."
                            android.widget.Toast.makeText(this@OverlayService, note, android.widget.Toast.LENGTH_LONG).show()
                        }.setNegativeButton("Batal", null).create()
                    choiceDialog.window?.setType(WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY)
                    choiceDialog.show()
                }
            })
        }
        val dialog = AlertDialog.Builder(this).setTitle("Pengaturan Sinyal").setView(content)
            .setPositiveButton("Tutup", null).create()
        dialog.window?.setType(WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY)
        dialog.show()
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

    // Samakan sumber dan aturan hitung ringkasan dengan dashboard MainActivity.
    // Urutan hasil: BUY, SELL, total sinyal, WIN, LOSS, BATAL, belum terklasifikasi.
    private fun readSignalStatsSummary(): IntArray {
        return try {
            val file = signalLogFile()
            val records = if (file.exists() && file.length() > 0L) {
                parseSignalStatsCsv(file.readText(Charsets.UTF_8))
            } else emptyList()
            val header = records.firstOrNull()
                ?.mapIndexed { index, name -> name.trim() to index }?.toMap().orEmpty()
            fun field(row: List<String>, name: String): String =
                header[name]?.let { row.getOrNull(it).orEmpty().trim() }.orEmpty()

            // Samakan parsing dengan halaman Analisis Performa, termasuk CSV lama
            // yang pernah menulis kolom outcome satu posisi lebih awal.
            val signalTypes = linkedMapOf<String, String>()
            val outcomes = linkedMapOf<String, String>()
            records.drop(1).forEachIndexed { index, row ->
                val event = field(row, "eventType").uppercase(Locale.US)
                val idValue = field(row, "scanId")
                val id = idValue.ifBlank { "__row_$index" }
                when (event) {
                    "SCAN" -> {
                        val signal = field(row, "signal").uppercase(Locale.US)
                        if (signal in setOf("BUY", "SELL", "WAIT")) signalTypes[id] = signal
                    }
                    "OUTCOME" -> {
                        val known = setOf("MENANG", "KALAH", "BATAL")
                        val outcome = field(row, "outcome").uppercase(Locale.US).takeIf { it in known }
                            ?: row.firstOrNull { it.trim().uppercase(Locale.US) in known }
                                ?.trim()?.uppercase(Locale.US)
                        if (outcome != null) outcomes[id] = outcome
                    }
                }
            }

            val csvBuy = signalTypes.values.count { it == "BUY" }
            val csvSell = signalTypes.values.count { it == "SELL" }
            val csvWait = signalTypes.values.count { it == "WAIT" }
            val csvWins = signalTypes.filterValues { it == "BUY" || it == "SELL" }.keys.count { outcomes[it] == "MENANG" }
            val csvLosses = signalTypes.filterValues { it == "BUY" || it == "SELL" }.keys.count { outcomes[it] == "KALAH" }
            val csvCancelled = signalTypes.filterValues { it == "BUY" || it == "SELL" }.keys.count { outcomes[it] == "BATAL" }

            val markets = prefsForSignalStats().getStringSet("markets", emptySet()).orEmpty()
            val legacyBuy = prefsForSignalStats().getInt("global:BUY", 0)
            val legacySell = prefsForSignalStats().getInt("global:SELL", 0)
            val legacyWins = markets.sumOf { prefsForSignalStats().getInt("market:$it:win", 0) }
            val legacyLosses = markets.sumOf { prefsForSignalStats().getInt("market:$it:loss", 0) }
            val legacyCancelled = markets.sumOf { prefsForSignalStats().getInt("market:$it:cancel", 0) }

            // CSV adalah sumber utama seluruh riwayat dan harus sama dengan dashboard/Uji 100.
            // Preferensi lama hanya menjadi fallback saat belum ada riwayat CSV.
            val hasCsvHistory = signalTypes.isNotEmpty()
            val buy = if (hasCsvHistory) csvBuy else legacyBuy
            val sell = if (hasCsvHistory) csvSell else legacySell
            val total = if (hasCsvHistory) csvBuy + csvSell else legacyBuy + legacySell
            val wins = if (hasCsvHistory) csvWins else legacyWins
            val losses = if (hasCsvHistory) csvLosses else legacyLosses
            val cancelled = if (hasCsvHistory) csvCancelled else legacyCancelled
            val wait = if (hasCsvHistory) csvWait else prefsForSignalStats().getInt("global:WAIT", 0)
            val unclassified = (total - wins - losses - cancelled).coerceAtLeast(0)
            intArrayOf(buy, sell, total, wins, losses, cancelled, unclassified, wait)
        } catch (e: Exception) {
            Log.e("BotStockityStats", "Gagal membaca ringkasan statistik sinyal", e)
            intArrayOf(0, 0, 0, 0, 0, 0, 0)
        }
    }

    private fun prefsForSignalStats() =
        getSharedPreferences("stockity_signal_stats", MODE_PRIVATE)

    private fun parseSignalStatsCsv(source: String): List<List<String>> {
        val records = mutableListOf<List<String>>()
        val row = mutableListOf<String>()
        val field = StringBuilder()
        var quoted = false
        var index = 0
        while (index < source.length) {
            val char = source[index]
            when {
                char == '"' && quoted && index + 1 < source.length && source[index + 1] == '"' -> {
                    field.append('"')
                    index++
                }
                char == '"' -> quoted = !quoted
                char == ',' && !quoted -> {
                    row.add(field.toString())
                    field.setLength(0)
                }
                (char == '\n' || char == '\r') && !quoted -> {
                    if (char == '\r' && index + 1 < source.length && source[index + 1] == '\n') index++
                    row.add(field.toString())
                    field.setLength(0)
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

    private fun showSignalStatsDialog() {
        val prefs = getSharedPreferences("stockity_signal_stats", MODE_PRIVATE)
        val markets = prefs.getStringSet("markets", emptySet())?.sorted().orEmpty()
        val summaryStats = readSignalStatsSummary()
        val globalBuy = summaryStats[0]
        val globalSell = summaryStats[1]
        val totalSignals = summaryStats[2]
        val globalWait = summaryStats[7]
        val totalWins = summaryStats[3]
        val totalLosses = summaryStats[4]
        val totalCancelled = summaryStats[5]
        val unclassified = summaryStats[6]

        val rows = markets.map { name ->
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
            listOf(
                name,
                winRateText,
                breakEvenText,
                sample.toString(),
                cancels.toString(),
                if (sample < 100) "Sampel < 100" else "—"
            )
        }

        val density = resources.displayMetrics.density
        fun dp(value: Int) = (value * density).toInt()
        val textColor = Color.rgb(32, 38, 48)
        val headerColor = Color.rgb(55, 75, 105)
        val lineColor = Color.rgb(218, 224, 233)

        fun cell(value: String, header: Boolean, minWidth: Int): TextView =
            TextView(this).apply {
                text = value
                textSize = if (header) 12f else 13f
                setTextColor(if (header) Color.WHITE else textColor)
                if (header) setTypeface(typeface, android.graphics.Typeface.BOLD)
                setPadding(dp(9), dp(10), dp(9), dp(10))
                gravity = Gravity.CENTER_VERTICAL
                this.minWidth = dp(minWidth)
                if (header) setBackgroundColor(headerColor)
            }

        fun addTableRow(table: android.widget.TableLayout, values: List<String>, widths: List<Int>, header: Boolean) {
            val row = android.widget.TableRow(this)
            values.forEachIndexed { index, value ->
                row.addView(cell(value, header, widths[index]))
            }
            table.addView(row, android.widget.TableLayout.LayoutParams(-2, -2))
            if (!header) {
                val divider = View(this).apply { setBackgroundColor(lineColor) }
                table.addView(divider, android.widget.TableLayout.LayoutParams(-1, dp(1)))
            }
        }

        val body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(8), dp(16), dp(8))
        }

        val summaryTitle = TextView(this).apply {
            text = "RINGKASAN SINYAL"
            textSize = 13f
            setTextColor(headerColor)
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            setPadding(0, dp(4), 0, dp(7))
        }
        body.addView(summaryTitle)

        val summaryTable = android.widget.TableLayout(this).apply { isStretchAllColumns = true }
        addTableRow(summaryTable, listOf("Jenis statistik", "Jumlah"), listOf(150, 90), true)
        addTableRow(summaryTable, listOf("BUY", globalBuy.toString()), listOf(150, 90), false)
        addTableRow(summaryTable, listOf("SELL", globalSell.toString()), listOf(150, 90), false)
        addTableRow(summaryTable, listOf("TOTAL BUY + SELL (Dashboard)", totalSignals.toString()), listOf(150, 90), false)
        addTableRow(summaryTable, listOf("WIN", totalWins.toString()), listOf(150, 90), false)
        addTableRow(summaryTable, listOf("LOSS", totalLosses.toString()), listOf(150, 90), false)
        addTableRow(summaryTable, listOf("BATAL", totalCancelled.toString()), listOf(150, 90), false)
        addTableRow(summaryTable, listOf("WAIT", globalWait.toString()), listOf(150, 90), false)
        addTableRow(summaryTable, listOf("BELUM TERKLASIFIKASI", unclassified.toString()), listOf(150, 90), false)
        body.addView(summaryTable)

        val marketTitle = TextView(this).apply {
            text = "STATISTIK PER MARKET"
            textSize = 13f
            setTextColor(headerColor)
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            setPadding(0, dp(16), 0, dp(7))
        }
        body.addView(marketTitle)

        val marketTable = android.widget.TableLayout(this)
        val widths = listOf(170, 95, 105, 75, 65, 125)
        addTableRow(
            marketTable,
            listOf("Market", "Win rate", "Break-even", "Sampel", "Batal", "Keterangan"),
            widths,
            true
        )
        if (rows.isEmpty()) {
            addTableRow(marketTable, listOf("Belum ada data", "—", "—", "0", "0", "—"), widths, false)
        } else {
            rows.forEach { row -> addTableRow(marketTable, row, widths, false) }
        }
        val horizontal = android.widget.HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = true
            addView(marketTable, android.view.ViewGroup.LayoutParams(-2, -2))
        }
        body.addView(horizontal, LinearLayout.LayoutParams(-1, -2))

        val ref = payoutReference()
        val payoutInfo = TextView(this).apply {
            text = "Payout otomatis $market: ${if (ref.isBlank()) "menunggu SCAN valid" else ref}"
            textSize = 12f
            setTextColor(textColor)
            setPadding(0, dp(14), 0, dp(4))
        }
        body.addView(payoutInfo)

        val scroll = android.widget.ScrollView(this).apply {
            isFillViewport = true
            addView(body, android.view.ViewGroup.LayoutParams(-1, -2))
        }
        val dialog = AlertDialog.Builder(this).setTitle("Statistik sinyal")
            .setView(scroll)
            .setNegativeButton("RESET STATISTIK", null)
            .setNeutralButton("EKSPOR CSV", null)
            .setPositiveButton("Tutup", null).create()
        dialog.window?.setType(WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY)
        dialog.show()
        dialog.window?.setLayout(
            (resources.displayMetrics.widthPixels * 0.94f).toInt(),
            (resources.displayMetrics.heightPixels * 0.88f).toInt()
        )
        dialog.getButton(AlertDialog.BUTTON_NEGATIVE)?.setOnClickListener {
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
        dialog.getButton(AlertDialog.BUTTON_NEUTRAL)?.setOnClickListener {
            val message = exportSignalCsvToDownloads()
            val resultDialog = AlertDialog.Builder(this).setMessage(message).setPositiveButton("Tutup", null).create()
            resultDialog.window?.setType(WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY)
            resultDialog.show()
        }
    }

    private fun statsPrefs() = getSharedPreferences("stockity_cumulative_stats", MODE_PRIVATE)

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
        try { unregisterReceiver(receiver) } catch (_: Exception) {}
        panel?.let { try { wm.removeView(it) } catch (_: Exception) {} }
        panel = null
        handler.removeCallbacks(timerTick)
        handler.removeCallbacks(countdownTick)
        try { signalToneGenerator?.release() } catch (_: Exception) {}
        signalToneGenerator = null
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        private val CYAN = Color.rgb(35, 205, 220)
        private val MUTED = Color.rgb(155, 170, 190)
        private val CARD = Color.rgb(22, 34, 52)
        private val GREEN = Color.rgb(80, 210, 125)
        private val RED = Color.rgb(255, 105, 95)
    }
}
