package com.trades84.botstockity

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.content.res.ColorStateList
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.widget.FrameLayout
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.EditText
import android.text.InputType
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.view.View
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.os.Parcel
import android.util.Base64
import java.io.File


private class DashboardNavIcon(context: Context, private val iconType: Int) : View(context) {
    private val iconPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.8f
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private var active = false

    fun setActive(value: Boolean) {
        active = value
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val side = minOf(width, height).toFloat()
        if (side <= 0f) return
        val save = canvas.save()
        canvas.translate((width - side) / 2f, (height - side) / 2f)
        canvas.scale(side / 24f, side / 24f)
        iconPaint.color = if (active) Color.rgb(57, 213, 229) else Color.rgb(154, 170, 189)
        iconPaint.strokeWidth = 1.8f
        when (iconType) {
            0 -> {
                val roof = Path().apply {
                    moveTo(3.5f, 10.5f); lineTo(12f, 3.5f); lineTo(20.5f, 10.5f)
                    moveTo(5.5f, 9.5f); lineTo(5.5f, 20f); lineTo(18.5f, 20f); lineTo(18.5f, 9.5f)
                    moveTo(9.5f, 20f); lineTo(9.5f, 14f); lineTo(14.5f, 14f); lineTo(14.5f, 20f)
                }
                canvas.drawPath(roof, iconPaint)
            }
            1 -> {
                canvas.drawLine(4f, 20f, 4f, 4f, iconPaint)
                canvas.drawLine(4f, 20f, 21f, 20f, iconPaint)
                canvas.drawRoundRect(7f, 12f, 10.5f, 18f, 1f, 1f, iconPaint)
                canvas.drawRoundRect(12f, 8f, 15.5f, 18f, 1f, 1f, iconPaint)
                canvas.drawRoundRect(17f, 4.5f, 20.5f, 18f, 1f, 1f, iconPaint)
                val trend = Path().apply {
                    moveTo(6.5f, 10f); lineTo(11f, 6.5f); lineTo(14f, 8f); lineTo(19.5f, 3.5f)
                }
                canvas.drawPath(trend, iconPaint)
            }
            2 -> {
                canvas.drawArc(4f, 4f, 20f, 20f, 45f, 300f, false, iconPaint)
                val arrow = Path().apply {
                    moveTo(16.5f, 3.8f); lineTo(20.5f, 4.5f); lineTo(19.8f, 8.5f)
                }
                canvas.drawPath(arrow, iconPaint)
                canvas.drawLine(12f, 7.5f, 12f, 12f, iconPaint)
                canvas.drawLine(12f, 12f, 15.5f, 14.5f, iconPaint)
            }
            4 -> {
                canvas.drawCircle(12f, 12f, 3f, iconPaint)
                canvas.drawArc(5f, 3f, 19f, 21f, 0f, 360f, false, iconPaint)
                canvas.drawOval(9f, 3f, 15f, 21f, iconPaint)
                canvas.drawLine(3.5f, 12f, 20.5f, 12f, iconPaint)
            }
            else -> {
                canvas.drawCircle(12f, 12f, 3f, iconPaint)
                val angles = floatArrayOf(0f, 45f, 90f, 135f, 180f, 225f, 270f, 315f)
                angles.forEach { angle ->
                    val radians = Math.toRadians(angle.toDouble())
                    val x1 = (12f + kotlin.math.cos(radians).toFloat() * 6f)
                    val y1 = (12f + kotlin.math.sin(radians).toFloat() * 6f)
                    val x2 = (12f + kotlin.math.cos(radians).toFloat() * 8.5f)
                    val y2 = (12f + kotlin.math.sin(radians).toFloat() * 8.5f)
                    canvas.drawLine(x1, y1, x2, y2, iconPaint)
                }
                canvas.drawCircle(12f, 12f, 9.5f, iconPaint)
            }
        }
        canvas.restoreToCount(save)
    }
}

private data class DashboardSignalStats(
    val wins: Int = 0,
    val losses: Int = 0,
    val cancelled: Int = 0,
    val totalSignals: Int = 0,
    val unclassified: Int = 0,
    val csvTotalSignals: Int = 0,
    val csvWins: Int = 0,
    val csvLosses: Int = 0,
    val csvCancelled: Int = 0,
    val legacyTotalSignals: Int = 0,
    val legacyWins: Int = 0,
    val legacyLosses: Int = 0,
    val legacyCancelled: Int = 0,
    val overCount: Boolean = false
)

class MainActivity : Activity() {
    private val bg = Color.rgb(10, 17, 29)
    private val card = Color.rgb(22, 34, 52)
    private val cyan = Color.rgb(35, 205, 220)
    private val muted = Color.rgb(155, 170, 190)
    private var statusView: TextView? = null
    private lateinit var updateManager: UpdateManager
    private val dashboardHandler = Handler(Looper.getMainLooper())
    private var dashboardStatsRunnable: Runnable? = null
    private var dashboardWinValue: TextView? = null
    private var dashboardLossValue: TextView? = null
    private var dashboardTotalValue: TextView? = null
    private var dashboardWinRateValue: TextView? = null
    private var dashboardAuditValue: TextView? = null
    private var dashboardCancelledValue: TextView? = null
    private var dashboardUnclassifiedValue: TextView? = null
    private var stockityWebView: WebView? = null
    private var bottomNavigation: LinearLayout? = null
    private var stockityNavVisible = true
    private var currentPage = 0
    private var stockityStateRestored = false
    private var stockityFirstLoadDone = false
    private val stockityReaderHandler = Handler(Looper.getMainLooper())
    private val stockityWebViewReader by lazy { StockityWebViewReader(this) }
    private val stockityReadLoop = object : Runnable {
        override fun run() {
            if (currentPage != 1) return
            stockityWebView?.let { stockityWebViewReader.read(it) }
            stockityReaderHandler.postDelayed(this, 1000L)
        }
    }

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == StockityAccessibilityService.ACTION_STATUS) {
                statusView?.text = "Status: " + (intent.getStringExtra("status") ?: "--")
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        updateManager = UpdateManager(this)
        val scroll = ScrollView(this).apply {
            isFillViewport = true
            setBackgroundColor(bg)
        }
        val body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(16), dp(16), dp(20))
            setBackgroundColor(bg)
        }
        val homeSections = mutableListOf<android.view.View>()
        val analysisSections = mutableListOf<android.view.View>()
        val historySections = mutableListOf<android.view.View>()
        val settingsSections = mutableListOf<android.view.View>()
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(4), dp(8), dp(4), dp(12))
        }
        header.addView(label("BOT STOCKITY", 27, cyan))
        header.addView(label("Dashboard kontrol dan analisis Stockity", 14, Color.rgb(205, 216, 230)))
        statusView = label("●  SIAP DIGUNAKAN", 13, cyan)
        header.addView(statusView)
        header.addView(label("VERSI " + (packageManager.getPackageInfo(packageName, 0).versionName ?: "--"), 11, muted))
        homeSections.add(header)

        val statsSection = sectionBox("STATISTIK SINYAL")
        val resultCards = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(-1, -2)
        }
        fun metricCard(title: String, valueColor: Int): Pair<LinearLayout, TextView> {
            val cardView = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(13), dp(12), dp(13), dp(12))
                background = GradientDrawable().apply {
                    setColor(Color.rgb(17, 29, 46))
                    cornerRadius = dp(13).toFloat()
                    setStroke(dp(1), Color.rgb(43, 61, 82))
                }
            }
            cardView.addView(label(title, 11, muted))
            val valueView = TextView(this).apply {
                text = "0"
                textSize = 27f
                setTypeface(typeface, android.graphics.Typeface.BOLD)
                setTextColor(valueColor)
                setPadding(dp(1), dp(3), dp(1), dp(1))
            }
            cardView.addView(valueView)
            return cardView to valueView
        }
        val (winCard, winValue) = metricCard("WIN", Color.rgb(54, 214, 154))
        val (lossCard, lossValue) = metricCard("LOSS", Color.rgb(255, 119, 125))
        resultCards.addView(winCard, LinearLayout.LayoutParams(0, dp(91), 1f).apply {
            marginEnd = dp(6)
        })
        resultCards.addView(lossCard, LinearLayout.LayoutParams(0, dp(91), 1f).apply {
            marginStart = dp(6)
        })
        statsSection.addView(resultCards)

        val (totalCard, totalValue) = metricCard("TOTAL SINYAL  •  BUY + SELL", Color.rgb(66, 201, 224))
        totalCard.layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(9) }
        val totalFooter = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        totalFooter.addView(label("Win rate hasil selesai", 11, muted), LinearLayout.LayoutParams(0, -2, 1f))
        val winRateValue = TextView(this).apply {
            text = "—"
            textSize = 15f
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            setTextColor(Color.rgb(54, 214, 154))
            setPadding(dp(2), dp(4), dp(2), dp(2))
        }
        totalFooter.addView(winRateValue)
        totalCard.addView(totalFooter)
        statsSection.addView(totalCard)

        val auditCards = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(9) }
        }
        val (cancelCard, cancelValue) = metricCard("BATAL", Color.rgb(231, 180, 86))
        val (unknownCard, unknownValue) = metricCard("BELUM TERKLASIFIKASI", Color.rgb(185, 195, 210))
        auditCards.addView(cancelCard, LinearLayout.LayoutParams(0, dp(82), 1f).apply { marginEnd = dp(6) })
        auditCards.addView(unknownCard, LinearLayout.LayoutParams(0, dp(82), 1f).apply { marginStart = dp(6) })
        statsSection.addView(auditCards)
        val auditValue = label("Audit CSV dan akumulasi lama sedang dimuat…", 10, muted)
        auditValue.setPadding(0, dp(7), 0, 0)
        statsSection.addView(auditValue)
        statsSection.addView(label(
            "WAIT dan SCAN gagal tidak dihitung sebagai total sinyal. Sinyal tanpa hasil tetap masuk total. BELUM TERKLASIFIKASI adalah sisa yang belum dapat dipastikan sebagai pending.",
            10, muted
        ))
        dashboardWinValue = winValue
        dashboardLossValue = lossValue
        dashboardTotalValue = totalValue
        dashboardWinRateValue = winRateValue
        dashboardCancelledValue = cancelValue
        dashboardUnclassifiedValue = unknownValue
        dashboardAuditValue = auditValue
        homeSections.add(statsSection)
        refreshDashboardStats()

        val updateSection = sectionBox("PEMBARUAN APLIKASI")
        updateSection.addView(actionButton("CEK PEMBARUAN") { updateManager.checkManually() })
        settingsSections.add(updateSection)

        val accessSection = sectionBox("AKSES & IZIN APLIKASI")
        accessSection.addView(actionButton("AKTIFKAN IZIN OVERLAY") {
            if (!Settings.canDrawOverlays(this@MainActivity)) {
                startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:" + packageName)))
            } else {
                statusView?.text = "●  Izin overlay sudah aktif"
            }
        })
        accessSection.addView(actionButton("PENGATURAN ACCESSIBILITY") {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        })
        settingsSections.add(accessSection)
        val autoPrefs = getSharedPreferences("auto_scan_settings", MODE_PRIVATE)
        val autoSection = sectionBox("PENGATURAN AUTO SCAN")
        val autoMenuButton = actionButton("BUKA PENGATURAN AUTO SCAN  ▾") { }
        val autoControls = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; visibility = android.view.View.GONE }
        fun updateAutoModeStatus() {
            val m1 = autoPrefs.getBoolean("enabled", false)
            val m5 = autoPrefs.getBoolean("enabled_m5", false)
            statusView?.text = when {
                m1 -> "Status: Auto Scan M1 aktif"
                m5 -> "Status: Auto Scan M5 dipilih — menunggu pembacaan countdown candle M5"
                else -> "Status: Auto Scan nonaktif"
            }
        }
        lateinit var m1Toggle: Button
        lateinit var m5Toggle: Button
        fun refreshAutoButtons() {
            m1Toggle.text = if (autoPrefs.getBoolean("enabled", false)) "AUTO SCAN M1: ON" else "AUTO SCAN M1: OFF"
            m5Toggle.text = if (autoPrefs.getBoolean("enabled_m5", false)) "AUTO SCAN M5: ON" else "AUTO SCAN M5: OFF"
        }
        m1Toggle = actionButton("AUTO SCAN M1: OFF") {
            val enable = !autoPrefs.getBoolean("enabled", false)
            autoPrefs.edit().putBoolean("enabled", enable).putBoolean("enabled_m5", false).apply()
            refreshAutoButtons(); updateAutoModeStatus()
        }
        autoControls.addView(m1Toggle)
        m5Toggle = actionButton("AUTO SCAN M5: OFF") {
            val enable = !autoPrefs.getBoolean("enabled_m5", false)
            autoPrefs.edit().putBoolean("enabled_m5", enable).putBoolean("enabled", false).apply()
            refreshAutoButtons(); updateAutoModeStatus()
        }
        autoControls.addView(m5Toggle)
        lateinit var soundToggle: Button
        soundToggle = actionButton("SUARA SINYAL: ON") {
            val enabled = !autoPrefs.getBoolean("signal_sound_enabled", true)
            autoPrefs.edit().putBoolean("signal_sound_enabled", enabled).apply()
            soundToggle.text = if (enabled) "SUARA SINYAL: ON" else "SUARA SINYAL: OFF"
            statusView?.text = if (enabled) "Status: Nada sinyal diaktifkan" else "Status: Nada sinyal dimatikan"
        }
        soundToggle.text = if (autoPrefs.getBoolean("signal_sound_enabled", true)) "SUARA SINYAL: ON" else "SUARA SINYAL: OFF"
        autoControls.addView(soundToggle)
        autoControls.addView(label("M1 mengikuti siklus M1. M5 mengikuti pergantian candle M5 dan masa berlaku sinyal 1 menit. Hanya satu mode dapat aktif. Countdown candle M5 belum tersedia pada pembaca saat ini; mode M5 belum memicu SCAN otomatis.", 11, muted))
        refreshAutoButtons()
        autoMenuButton.setOnClickListener {
            val show = autoControls.visibility != android.view.View.VISIBLE
            autoControls.visibility = if (show) android.view.View.VISIBLE else android.view.View.GONE
            autoMenuButton.text = if (show) "TUTUP PENGATURAN AUTO SCAN  ▴" else "BUKA PENGATURAN AUTO SCAN  ▾"
        }
        autoSection.addView(autoMenuButton)
        autoSection.addView(autoControls)
        settingsSections.add(autoSection)

        val capturePrefs = getSharedPreferences("internal_panel_capture_settings", MODE_PRIVATE)
        val captureSection = sectionBox("PENYIMPANAN HASIL TANGKAPAN")
        lateinit var captureSaveToggle: Button
        fun refreshCaptureSaveToggle() {
            captureSaveToggle.text = if (capturePrefs.getBoolean("save_capture_images", false))
                "SIMPAN HASIL TANGKAPAN: ON" else "SIMPAN HASIL TANGKAPAN: OFF"
        }
        captureSaveToggle = actionButton("SIMPAN HASIL TANGKAPAN: OFF") {
            val enabled = !capturePrefs.getBoolean("save_capture_images", false)
            capturePrefs.edit().putBoolean("save_capture_images", enabled).apply()
            refreshCaptureSaveToggle()
            statusView?.text = if (enabled) "Status: gambar SCAN akan disimpan ke Galeri"
                else "Status: gambar SCAN tidak disimpan ke Galeri"
        }
        refreshCaptureSaveToggle()
        captureSection.addView(captureSaveToggle)
        captureSection.addView(label(
            "OFF (default): gambar hanya dipakai sementara untuk analisis dan thumbnail. ON: gambar tangkapan asli dan bukti deteksi disimpan ke Pictures/BotStockity. Penyimpanan JSON/CSV tidak terpengaruh.",
            11, muted
        ))
        settingsSections.add(captureSection)

        val validityPrefs = getSharedPreferences("signal_validity_settings", MODE_PRIVATE)
        // Migrasi satu kali: nilai pengaturan lama menjadi nilai awal M1 dan M5,
        // setelah itu masing-masing timeframe tersimpan secara independen.
        listOf("m1", "m5").forEach { tf ->
            val ageEnabledKey = "candle_age_enabled_$tf"
            val ageSecondsKey = "candle_age_seconds_$tf"
            val expiryEnabledKey = "expiry_enabled_$tf"
            val expirySecondsKey = "expiry_seconds_$tf"
            if (!validityPrefs.contains(ageEnabledKey)) validityPrefs.edit()
                .putBoolean(ageEnabledKey, validityPrefs.getBoolean("candle_age_enabled", true)).apply()
            if (!validityPrefs.contains(ageSecondsKey)) validityPrefs.edit()
                .putInt(ageSecondsKey, validityPrefs.getInt("candle_age_seconds", 45).coerceIn(1, 59)).apply()
            if (!validityPrefs.contains(expiryEnabledKey)) validityPrefs.edit()
                .putBoolean(expiryEnabledKey, validityPrefs.getBoolean("expiry_enabled", true)).apply()
            if (!validityPrefs.contains(expirySecondsKey)) validityPrefs.edit()
                .putInt(expirySecondsKey, validityPrefs.getInt("expiry_seconds", 10).coerceIn(1, 59)).apply()
        }
        val validitySection = sectionBox("PENGATURAN UMUR CANDLE & KEDALUWARSA")
        fun addTimeframeValidityDropdown(tf: String, title: String) {
            val controls = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                visibility = android.view.View.GONE
                setPadding(dp(4), dp(2), dp(4), dp(4))
            }
            val menu = actionButton("PENGATURAN $title  ▾") { }
            val closedMenuColor = Color.rgb(0, 115, 145)
            val openMenuColor = Color.rgb(48, 61, 105)
            controls.background = GradientDrawable().apply {
                setColor(Color.rgb(15, 27, 44))
                cornerRadius = dp(12).toFloat()
                setStroke(dp(1), Color.rgb(48, 75, 112))
            }
            controls.setPadding(dp(8), dp(8), dp(8), dp(10))
            fun setMenuAppearance(open: Boolean) {
                menu.background = GradientDrawable().apply {
                    setColor(if (open) openMenuColor else closedMenuColor)
                    cornerRadius = dp(12).toFloat()
                    if (open) setStroke(dp(2), Color.rgb(113, 139, 220))
                }
                menu.setTextColor(if (open) Color.rgb(224, 231, 255) else Color.WHITE)
                menu.alpha = 1f
            }
            fun refresh() {
                val ageOn = validityPrefs.getBoolean("candle_age_enabled_$tf", true)
                val ageMax = if (tf == "m5") 299 else 59
                val ageSeconds = validityPrefs.getInt("candle_age_seconds_$tf", 45).coerceIn(1, ageMax)
                val expiryOn = validityPrefs.getBoolean("expiry_enabled_$tf", true)
                val expirySeconds = validityPrefs.getInt("expiry_seconds_$tf", 10).coerceIn(1, 59)
                controls.findViewWithTag<Button>("ageToggle_$tf")?.text =
                    "BATAS UMUR CANDLE: " + if (ageOn) "ON" else "OFF"
                controls.findViewWithTag<Button>("ageValue_$tf")?.text = "UMUR CANDLE: $ageSeconds DETIK"
                controls.findViewWithTag<Button>("expiryToggle_$tf")?.text =
                    "BATAS KEDALUWARSA: " + if (expiryOn) "ON" else "OFF"
                controls.findViewWithTag<Button>("expiryValue_$tf")?.text = "KEDALUWARSA: $expirySeconds DETIK"
            }
            lateinit var scanSecondButton: Button
            scanSecondButton = actionButton("DETIK SCAN $title") {
                val key = if (tf == "m5") "scan_second_m5" else "scan_second"
                val input = EditText(this@MainActivity).apply {
                    inputType = InputType.TYPE_CLASS_NUMBER
                    setText(autoPrefs.getInt(key, 40).coerceIn(1, 59).toString())
                    setSelection(text.length); hint = "1–59"
                }
                android.app.AlertDialog.Builder(this@MainActivity)
                    .setTitle("Detik Auto Scan $title")
                    .setMessage("Atur sisa detik menuju pergantian candle $title (1–59). Nilai ini terpisah dari timeframe lainnya.")
                    .setView(input).setNegativeButton("Batal", null)
                    .setPositiveButton("Simpan") { _, _ ->
                        val value = input.text.toString().toIntOrNull()
                        if (value == null || value !in 1..59) statusView?.text = "Status: detik scan harus 1–59"
                        else {
                            autoPrefs.edit().putInt(key, value).apply()
                            scanSecondButton.text = "DETIK SCAN $title: $value"
                            statusView?.text = "Status: pemicu $title disimpan pada 00:" + "%02d".format(value)
                        }
                    }.show()
            }
            scanSecondButton.text = "DETIK SCAN $title: " + autoPrefs.getInt(if (tf == "m5") "scan_second_m5" else "scan_second", 40).coerceIn(1, 59)
            controls.addView(scanSecondButton)
            val ageToggle = actionButton("BATAS UMUR CANDLE: ON") {
                val enabled = !validityPrefs.getBoolean("candle_age_enabled_$tf", true)
                validityPrefs.edit().putBoolean("candle_age_enabled_$tf", enabled).apply()
                refresh()
                statusView?.text = "Status: batas umur candle $title " + if (enabled) "aktif" else "nonaktif"
            }.apply { tag = "ageToggle_$tf" }
            val ageValue = actionButton("UMUR CANDLE: 45 DETIK") {
                val input = EditText(this@MainActivity).apply {
                    inputType = InputType.TYPE_CLASS_NUMBER
                    setText(validityPrefs.getInt("candle_age_seconds_$tf", 45).coerceIn(1, if (tf == "m5") 299 else 59).toString())
                    setSelection(text.length); hint = if (tf == "m5") "1–299" else "1–59"
                }
                val ageMax = if (tf == "m5") 299 else 59
                android.app.AlertDialog.Builder(this@MainActivity)
                    .setTitle("Batas umur candle $title")
                    .setMessage("Candle sementara dimasukkan ke analisis jika umurnya mencapai batas ini. Masukkan 1–$ageMax detik.")
                    .setView(input).setNegativeButton("Batal", null)
                    .setPositiveButton("Simpan") { _, _ ->
                        val value = input.text.toString().toIntOrNull()
                        if (value == null || value !in 1..ageMax) statusView?.text = "Status: batas umur harus 1–$ageMax detik"
                        else {
                            validityPrefs.edit().putInt("candle_age_seconds_$tf", value).apply()
                            refresh()
                            statusView?.text = "Status: umur candle $title disimpan $value detik"
                        }
                    }.show()
            }.apply { tag = "ageValue_$tf" }
            val expiryToggle = actionButton("BATAS KEDALUWARSA: ON") {
                val enabled = !validityPrefs.getBoolean("expiry_enabled_$tf", true)
                validityPrefs.edit().putBoolean("expiry_enabled_$tf", enabled).apply()
                refresh()
                statusView?.text = "Status: batas kedaluwarsa $title " + if (enabled) "aktif" else "nonaktif"
            }.apply { tag = "expiryToggle_$tf" }
            val expiryValue = actionButton("KEDALUWARSA: 10 DETIK") {
                val input = EditText(this@MainActivity).apply {
                    inputType = InputType.TYPE_CLASS_NUMBER
                    setText(validityPrefs.getInt("expiry_seconds_$tf", 10).coerceIn(1, 59).toString())
                    setSelection(text.length); hint = "1–59"
                }
                android.app.AlertDialog.Builder(this@MainActivity)
                    .setTitle("Batas kedaluwarsa sinyal $title")
                    .setMessage("Sinyal BUY/SELL ditandai KEDALUWARSA saat timer EXP tersisa sebanyak atau kurang dari batas ini. Durasi EXP tetap 60 detik. Masukkan 1–59 detik.")
                    .setView(input).setNegativeButton("Batal", null)
                    .setPositiveButton("Simpan") { _, _ ->
                        val value = input.text.toString().toIntOrNull()
                        if (value == null || value !in 1..59) statusView?.text = "Status: batas kedaluwarsa harus 1–59 detik"
                        else {
                            validityPrefs.edit().putInt("expiry_seconds_$tf", value).apply()
                            refresh()
                            statusView?.text = "Status: kedaluwarsa $title disimpan $value detik"
                        }
                    }.show()
            }.apply { tag = "expiryValue_$tf" }
            controls.addView(ageToggle)
            controls.addView(ageValue)
            controls.addView(expiryToggle)
            controls.addView(expiryValue)
            refresh()
            setMenuAppearance(false)
            menu.setOnClickListener {
                val show = controls.visibility != android.view.View.VISIBLE
                controls.visibility = if (show) android.view.View.VISIBLE else android.view.View.GONE
                menu.text = if (show) "TUTUP PENGATURAN $title  ▴" else "PENGATURAN $title  ▾"
                setMenuAppearance(show)
            }
            validitySection.addView(menu)
            validitySection.addView(controls)
        }
        addTimeframeValidityDropdown("m1", "M1")
        addTimeframeValidityDropdown("m5", "M5")
        validitySection.addView(label(
            "Pengaturan M1 dan M5 tersimpan terpisah. Default masing-masing: umur candle ON 45 detik; kedaluwarsa ON 10 detik. Durasi EXP tetap 1 menit. Perubahan berlaku pada SCAN berikutnya.",
            11, muted
        ))
        settingsSections.add(validitySection)

        val panelSection = sectionBox("PANEL ANALISIS")
        panelSection.addView(actionButton("TAMPILKAN PANEL MENGAMBANG EKSTERNAL") {
            if (Settings.canDrawOverlays(this@MainActivity)) {
                startService(Intent(this@MainActivity, OverlayService::class.java))
            } else {
                startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:" + packageName)))
            }
        })
        panelSection.addView(actionButton("TAMPILKAN PANEL MENGAMBANG INTERNAL") {
            if (Settings.canDrawOverlays(this@MainActivity)) {
                // Masuk ke tab Stockity Browser internal terlebih dahulu.
                // WebView persisten akan dipakai pembaca DOM/OCR yang sama.
                getSharedPreferences(InternalOverlayService.PREFS_HOST, MODE_PRIVATE)
                    .edit().putBoolean(InternalOverlayService.KEY_PANEL_ENABLED, true).apply()
                bottomNavigation?.getChildAt(1)?.performClick()
                startService(Intent(this@MainActivity, InternalOverlayService::class.java)
                    .putExtra("open_stockity_internal", true)
                    .putExtra("start_mini_panel", true))
            } else {
                startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:" + packageName)))
            }
        })
        analysisSections.add(panelSection)
        body.layoutParams = android.view.ViewGroup.LayoutParams(
            android.view.ViewGroup.LayoutParams.MATCH_PARENT,
            android.view.ViewGroup.LayoutParams.MATCH_PARENT
        )
        val performanceSection = sectionBox("ANALISIS PERFORMA")
        performanceSection.addView(label(
            "Evaluasi SCORE vs hasil WIN/LOSS, perbandingan BUY/SELL, enam faktor, dan riwayat sinyal. Laporan hanya membaca log lokal.",
            11, muted
        ))
        performanceSection.addView(actionButton("BUKA ANALISIS PERFORMA") {
            startActivity(Intent(this@MainActivity, PerformanceAnalysisActivity::class.java))
        })
        analysisSections.add(performanceSection)

        val historySection = sectionBox("RIWAYAT SCAN & SINYAL")
        historySection.addView(label(
            "Lihat riwayat SCAN, hasil WIN/LOSS, SCORE, dan enam faktor melalui laporan performa.",
            11, muted
        ))
        historySection.addView(actionButton("BUKA RIWAYAT SINYAL") {
            startActivity(Intent(this@MainActivity, PerformanceAnalysisActivity::class.java))
        })
        historySections.add(historySection)

        val pages = listOf(homeSections, emptyList(), analysisSections, historySections, settingsSections)
        val navLabels = listOf("BERANDA", "STOCKITY", "ANALISIS", "RIWAYAT", "PENGATURAN")
        scroll.addView(body)
        val webView = createPersistentStockityWebView()
        stockityWebView = webView
        val browserHost = FrameLayout(this).apply {
            setBackgroundColor(Color.rgb(8, 13, 22))
            addView(webView, FrameLayout.LayoutParams(-1, -1))
            var touchDownX = 0f
            var touchDownY = 0f
            var lastTapAt = 0L
            var lastTapX = 0f
            var lastTapY = 0f
            val touchSlop = ViewConfiguration.get(this@MainActivity).scaledTouchSlop.toFloat()
            val doubleTapTimeout = ViewConfiguration.getDoubleTapTimeout().toLong()
            webView.setOnTouchListener { _, event ->
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        touchDownX = event.x
                        touchDownY = event.y
                    }
                    MotionEvent.ACTION_UP -> {
                        val dx = event.x - touchDownX
                        val dy = event.y - touchDownY
                        if (kotlin.math.abs(dx) <= touchSlop && kotlin.math.abs(dy) <= touchSlop) {
                            val now = event.eventTime
                            val closeToLastTap = kotlin.math.abs(event.x - lastTapX) <= dp(48) &&
                                kotlin.math.abs(event.y - lastTapY) <= dp(48)
                            if (now - lastTapAt in 1..doubleTapTimeout && closeToLastTap) {
                                // Double-tap hanya diterima pada elemen grafik, bukan kontrol transaksi.
                                val density = resources.displayMetrics.density
                                val x = (event.x / density).toInt()
                                val y = (event.y / density).toInt()
                                webView.evaluateJavascript(
                                    "(function(x,y){var e=document.elementFromPoint(x,y);for(var i=0;e&&i<6;i++,e=e.parentElement){var t=((e.tagName||'')+' '+(e.id||'')+' '+(e.className||'')).toLowerCase();if(e.tagName==='CANVAS'||/chart|candle|tradingview|highcharts|kline/.test(t))return 'chart';if(/button|input|select|textarea/.test((e.tagName||'').toLowerCase()))return 'control';}return 'other';})($x,$y)"
                                ) { result ->
                                    if (result?.trim('"') == "chart") {
                                        stockityNavVisible = true
                                        bottomNavigation?.visibility = View.VISIBLE
                                    }
                                }
                                lastTapAt = 0L
                            } else {
                                lastTapAt = now
                                lastTapX = event.x
                                lastTapY = event.y
                                // Tap tunggal menyembunyikan navigasi; double-tap menampilkannya kembali.
                                stockityNavVisible = false
                                bottomNavigation?.visibility = View.GONE
                            }
                        }
                    }
                    MotionEvent.ACTION_CANCEL -> Unit
                }
                false
            }

            val browserTools = LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                setPadding(dp(5), dp(5), dp(5), dp(5))
                background = GradientDrawable().apply {
                    setColor(Color.argb(205, 13, 23, 39))
                    cornerRadius = dp(12).toFloat()
                    setStroke(dp(1), Color.rgb(55, 83, 108))
                }
                elevation = dp(8).toFloat()
            }
            fun animateTouch(button: Button) {
                button.isHapticFeedbackEnabled = true
                button.setOnTouchListener { view, event ->
                    when (event.actionMasked) {
                        MotionEvent.ACTION_DOWN -> {
                            view.performHapticFeedback(android.view.HapticFeedbackConstants.VIRTUAL_KEY)
                            view.animate().cancel()
                            view.animate().scaleX(0.88f).scaleY(0.88f).alpha(0.68f).setDuration(70L).start()
                        }
                        MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                            view.animate().cancel()
                            view.animate().scaleX(1f).scaleY(1f).alpha(1f).setDuration(140L).start()
                        }
                    }
                    false
                }
            }
            val backButton = Button(this@MainActivity).apply {
                text = "‹"
                textSize = 22f
                isAllCaps = false
                setTextColor(Color.WHITE)
                minWidth = dp(32); minimumWidth = dp(32)
                minHeight = dp(32); minimumHeight = dp(32)
                setPadding(0, 0, 0, dp(2))
                background = GradientDrawable().apply {
                    setColor(Color.rgb(0, 115, 145))
                    cornerRadius = dp(8).toFloat()
                    setStroke(dp(1), Color.rgb(85, 170, 195))
                }
                contentDescription = "Kembali di browser Stockity"
                isFocusable = true
                setOnClickListener {
                    if (!isEnabled) return@setOnClickListener
                    isEnabled = false
                    if (webView.canGoBack()) {
                        webView.goBack()
                        postDelayed({ isEnabled = true }, 400L)
                    } else {
                        // Stockity adalah SPA: sebagian perpindahan halaman hanya tersimpan
                        // di riwayat JavaScript, bukan selalu di riwayat navigasi native WebView.
                        webView.evaluateJavascript(
                            "(function(){if(window.history.length>1){window.history.back();return 'BACK_REQUESTED';}return 'NO_BROWSER_HISTORY';})()"
                        ) {
                            postDelayed({ isEnabled = true }, 400L)
                        }
                    }
                }
            }.also { animateTouch(it) }
            browserTools.addView(backButton, LinearLayout.LayoutParams(dp(34), dp(34)))
            val zoomRow = LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER
            }
            var manualZoomLevel = getSharedPreferences("stockity_browser", MODE_PRIVATE)
                .getInt("manual_zoom_level", 0).coerceIn(0, 5)
            val zoomLabel = TextView(this@MainActivity).apply {
                text = "Z$manualZoomLevel"
                textSize = 11f
                setTextColor(Color.WHITE)
                gravity = Gravity.CENTER
                minWidth = dp(30)
            }

            fun applyManualZoom(delta: Int) {
                val next = (manualZoomLevel + delta).coerceIn(0, 5)
                if (next == manualZoomLevel) return
                val wheelDelta = if (delta > 0) -120 else 120
                zoomLabel.text = "Z$next…"
                val js = """
                    (function(d){
                      var canvases=Array.prototype.slice.call(document.querySelectorAll('canvas'));
                      canvases=canvases.filter(function(c){
                        var r=c.getBoundingClientRect(),s=getComputedStyle(c);
                        return r.width>80&&r.height>60&&s.display!=='none'&&s.visibility!=='hidden';
                      }).sort(function(a,b){
                        var x=a.getBoundingClientRect(),y=b.getBoundingClientRect();
                        return (y.width*y.height)-(x.width*x.height);
                      });
                      if(!canvases.length)return 'NO_CHART_CANVAS';
                      var canvas=canvases[0],r=canvas.getBoundingClientRect();
                      var target=canvas.parentElement||canvas;
                      var x=r.left+r.width/2,y=r.top+r.height/2;
                      var ev=new WheelEvent('wheel',{deltaY:d,deltaX:0,deltaMode:0,
                        bubbles:true,cancelable:true,clientX:x,clientY:y});
                      target.dispatchEvent(ev);
                      return 'CHART_WHEEL_SENT';
                    })($wheelDelta)
                """.trimIndent()
                webView.evaluateJavascript(js) { result ->
                    if (result?.contains("CHART_WHEEL_SENT") == true) {
                        manualZoomLevel = next
                        getSharedPreferences("stockity_browser", MODE_PRIVATE).edit()
                            .putInt("manual_zoom_level", manualZoomLevel).apply()
                        zoomLabel.text = "Z$manualZoomLevel"
                    } else {
                        zoomLabel.text = "Z$manualZoomLevel"
                    }
                }
            }
            val zoomOut = Button(this@MainActivity).apply {
                text = "−"; isAllCaps = false; textSize = 17f; setTextColor(Color.WHITE)
                minWidth = dp(30); minimumWidth = dp(30); minHeight = dp(34); minimumHeight = dp(34)
                setPadding(0, 0, 0, 0)
                background = GradientDrawable().apply { setColor(Color.rgb(37, 57, 77)); cornerRadius = dp(7).toFloat() }
                setOnClickListener { applyManualZoom(-1) }
            }.also { animateTouch(it) }
            val zoomIn = Button(this@MainActivity).apply {
                text = "+"; isAllCaps = false; textSize = 17f; setTextColor(Color.WHITE)
                minWidth = dp(30); minimumWidth = dp(30); minHeight = dp(34); minimumHeight = dp(34)
                setPadding(0, 0, 0, 0)
                background = GradientDrawable().apply { setColor(Color.rgb(37, 57, 77)); cornerRadius = dp(7).toFloat() }
                setOnClickListener { applyManualZoom(1) }
            }.also { animateTouch(it) }
            zoomRow.addView(zoomOut)
            zoomRow.addView(zoomLabel)
            zoomRow.addView(zoomIn)
            browserTools.addView(zoomRow)
            addView(browserTools, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.END).apply {
                topMargin = dp(72)
                marginEnd = dp(8)
            })
        }
        val contentContainer = FrameLayout(this).apply {
            addView(scroll, FrameLayout.LayoutParams(-1, -1))
            addView(browserHost, FrameLayout.LayoutParams(-1, -1))
            browserHost.visibility = View.GONE
        }
        val root = FrameLayout(this).apply {
            setBackgroundColor(bg)
        }
        root.addView(contentContainer, FrameLayout.LayoutParams(-1, -1))
        val bottomNav = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(dp(7), dp(5), dp(7), dp(7))
            setBackgroundColor(Color.rgb(13, 23, 39))
            elevation = dp(10).toFloat()
        }
        lateinit var navItems: List<LinearLayout>
        lateinit var navIcons: List<DashboardNavIcon>
        fun showPage(index: Int) {
            currentPage = index
            val inStockity = index == 1
            updateInternalPanelHostVisibility(inStockity)
            scroll.visibility = if (inStockity) View.GONE else View.VISIBLE
            browserHost.visibility = if (inStockity) View.VISIBLE else View.GONE
            if (inStockity) {
                ensureStockityLoaded()
                stockityReaderHandler.removeCallbacks(stockityReadLoop)
                stockityReaderHandler.post(stockityReadLoop)
            } else {
                stockityReaderHandler.removeCallbacks(stockityReadLoop)
            }
            if (!inStockity) {
                body.removeAllViews()
                pages[index].forEach { body.addView(it) }
            }
            bottomNavigation?.visibility = View.VISIBLE
            stockityNavVisible = true
            navItems.forEachIndexed { itemIndex, item ->
                val selected = itemIndex == index
                item.setBackground(GradientDrawable().apply {
                    setColor(if (selected) Color.rgb(22, 48, 68) else Color.TRANSPARENT)
                    cornerRadius = dp(10).toFloat()
                })
                item.alpha = if (selected) 1f else 0.82f
                navIcons[itemIndex].setActive(selected)
                (item.getChildAt(1) as TextView).setTextColor(
                    if (selected) cyan else Color.rgb(154, 170, 189)
                )
            }
            val contentParams = contentContainer.layoutParams as FrameLayout.LayoutParams
            contentParams.bottomMargin = if (inStockity) 0 else dp(70)
            contentContainer.layoutParams = contentParams
            if (!inStockity) scroll.scrollTo(0, 0)
        }
        navIcons = navLabels.indices.map { index ->
            DashboardNavIcon(this, index).apply {
                layoutParams = LinearLayout.LayoutParams(dp(25), dp(25))
                contentDescription = navLabels[index]
            }
        }
        navItems = navLabels.mapIndexed { index, title ->
            LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                setPadding(dp(3), dp(7), dp(3), dp(7))
                layoutParams = LinearLayout.LayoutParams(0, dp(62), 1f).apply {
                    setMargins(dp(2), 0, dp(2), 0)
                }
                addView(navIcons[index])
                addView(TextView(this@MainActivity).apply {
                    text = title
                    textSize = 9.5f
                    letterSpacing = 0.015f
                    gravity = Gravity.CENTER
                    setPadding(0, dp(4), 0, 0)
                    setTextColor(Color.rgb(154, 170, 189))
                })
                setOnClickListener { showPage(index) }
                isClickable = true
                isFocusable = true
            }
        }
        navItems.forEach { bottomNav.addView(it) }
        bottomNavigation = bottomNav
        root.addView(bottomNav, FrameLayout.LayoutParams(-1, dp(70), Gravity.BOTTOM))
        showPage(0)
        setContentView(root)
        val splash = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setBackgroundColor(bg)
        }
        val mark = TextView(this).apply {
            text = "BS"
            textSize = 42f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            background = GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                intArrayOf(Color.rgb(0, 170, 195), Color.rgb(22, 75, 112))
            ).apply { cornerRadius = dp(28).toFloat() }
            elevation = dp(12).toFloat()
        }
        splash.addView(mark, LinearLayout.LayoutParams(dp(112), dp(112)))
        splash.addView(TextView(this).apply {
            text = "BOT STOCKITY"
            textSize = 23f
            letterSpacing = 0.08f
            setTextColor(cyan)
            gravity = Gravity.CENTER
            setPadding(0, dp(20), 0, dp(4))
        })
        splash.addView(TextView(this).apply {
            text = "PEMBACA MARKET"
            textSize = 11f
            letterSpacing = 0.18f
            setTextColor(muted)
            gravity = Gravity.CENTER
        })
        root.addView(splash, FrameLayout.LayoutParams(-1, -1))
        setContentView(root)
        splash.alpha = 0f
        splash.scaleX = 0.94f
        splash.scaleY = 0.94f
        splash.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(380).withEndAction {
            splash.postDelayed({
                splash.animate().alpha(0f).scaleX(1.04f).scaleY(1.04f)
                    .setDuration(320).withEndAction { root.removeView(splash) }.start()
            }, 650)
        }.start()
    }

    private fun createPersistentStockityWebView(): WebView {
        val webView = WebView(this)
        webView.settings.javaScriptEnabled = true
        webView.settings.domStorageEnabled = true
        webView.settings.databaseEnabled = true
        webView.settings.javaScriptCanOpenWindowsAutomatically = false
        webView.settings.setSupportMultipleWindows(false)
        webView.settings.allowFileAccess = false
        webView.settings.allowContentAccess = false
        webView.settings.setGeolocationEnabled(false)
        webView.settings.setSupportZoom(false)
        webView.settings.builtInZoomControls = false
        webView.settings.displayZoomControls = false
        CookieManager.getInstance().setAcceptCookie(true)
        CookieManager.getInstance().setAcceptThirdPartyCookies(webView, true)
        WebView.setWebContentsDebuggingEnabled((applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) != 0)
        webView.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean = false

            override fun onPageStarted(view: WebView, url: String, favicon: android.graphics.Bitmap?) {
                stockityReaderHandler.removeCallbacks(stockityReadLoop)
                super.onPageStarted(view, url, favicon)
            }

            override fun onPageFinished(view: WebView, url: String) {
                super.onPageFinished(view, url)
                getSharedPreferences("stockity_browser", MODE_PRIVATE).edit().putString("last_url", url).apply()
                val savedZoomLevel = getSharedPreferences("stockity_browser", MODE_PRIVATE)
                    .getInt("manual_zoom_level", 0).coerceIn(0, 5)
                if (savedZoomLevel > 0) {
                    view.postDelayed({
                        val wheelSteps = savedZoomLevel
                        val replayJs = """
                            (function(n){
                              var canvases=Array.prototype.slice.call(document.querySelectorAll('canvas'));
                              canvases=canvases.filter(function(c){
                                var r=c.getBoundingClientRect(),s=getComputedStyle(c);
                                return r.width>80&&r.height>60&&s.display!=='none'&&s.visibility!=='hidden';
                              }).sort(function(a,b){
                                var x=a.getBoundingClientRect(),y=b.getBoundingClientRect();
                                return (y.width*y.height)-(x.width*x.height);
                              });
                              if(!canvases.length)return 'NO_CHART_CANVAS';
                              var c=canvases[0],r=c.getBoundingClientRect(),t=c.parentElement||c;
                              for(var i=0;i<n;i++)t.dispatchEvent(new WheelEvent('wheel',{
                                deltaY:-120,deltaX:0,deltaMode:0,bubbles:true,cancelable:true,
                                clientX:r.left+r.width/2,clientY:r.top+r.height/2
                              }));
                              return 'CHART_ZOOM_RESTORED';
                            })($wheelSteps)
                        """.trimIndent()
                        view.evaluateJavascript(replayJs, null)
                    }, 1200L)
                }
                if (currentPage == 1) {
                    stockityReaderHandler.removeCallbacks(stockityReadLoop)
                    stockityReaderHandler.post(stockityReadLoop)
                }
            }
        }
        webView.webChromeClient = WebChromeClient()
        val saved = getSharedPreferences("stockity_browser", MODE_PRIVATE).getString("web_state", null)
        var restored = false
        if (!saved.isNullOrBlank()) {
            try {
                val bytes = Base64.decode(saved, Base64.DEFAULT)
                val parcel = Parcel.obtain()
                parcel.unmarshall(bytes, 0, bytes.size)
                parcel.setDataPosition(0)
                val state = parcel.readBundle(javaClass.classLoader)
                parcel.recycle()
                if (state != null && webView.restoreState(state) != null) restored = true
            } catch (_: Exception) { }
        }
        stockityStateRestored = restored
        return webView
    }

    private fun ensureStockityLoaded() {
        val webView = stockityWebView ?: return
        if (stockityStateRestored || stockityFirstLoadDone) return
        stockityFirstLoadDone = true
        val lastUrl = getSharedPreferences("stockity_browser", MODE_PRIVATE).getString("last_url", null)
        webView.loadUrl(lastUrl ?: STOCKITY_START_URL)
    }

    private fun saveStockityWebViewState() {
        val webView = stockityWebView ?: return
        try {
            val state = Bundle()
            webView.saveState(state)
            val parcel = Parcel.obtain()
            parcel.writeBundle(state)
            val bytes = parcel.marshall()
            parcel.recycle()
            getSharedPreferences("stockity_browser", MODE_PRIVATE).edit()
                .putString("web_state", Base64.encodeToString(bytes, Base64.NO_WRAP)).apply()
            CookieManager.getInstance().flush()
        } catch (_: Exception) { }
    }

    private fun toggleStockityNavigation() {
        if (currentPage != 1) return
        stockityNavVisible = !stockityNavVisible
        bottomNavigation?.visibility = if (stockityNavVisible) View.VISIBLE else View.GONE
    }

    override fun onSaveInstanceState(outState: Bundle) {
        saveStockityWebViewState()
        super.onSaveInstanceState(outState)
    }

    private fun updateInternalPanelHostVisibility(visible: Boolean) {
        if (!InternalOverlayService.isRunning) return
        startService(Intent(this, InternalOverlayService::class.java)
            .setAction(InternalOverlayService.ACTION_SET_HOST_VISIBLE)
            .putExtra(InternalOverlayService.EXTRA_HOST_VISIBLE, visible))
    }

    override fun onResume() {
        super.onResume()
        stockityWebView?.let { webView ->
            InternalWebViewCapture.attach(this, webView, bottomNavigation)
        }
        updateInternalPanelHostVisibility(currentPage == 1)
    }

    override fun onPause() {
        updateInternalPanelHostVisibility(false)
        InternalWebViewCapture.detach(this)
        saveStockityWebViewState()
        super.onPause()
    }

    override fun onDestroy() {
        stockityReaderHandler.removeCallbacks(stockityReadLoop)
        InternalWebViewCapture.detach(this)
        stockityWebViewReader.close()
        stockityWebView?.apply { stopLoading(); removeAllViews(); destroy() }
        stockityWebView = null
        super.onDestroy()
    }

    override fun onStart() {
        super.onStart()
        val filter = IntentFilter().apply {
            addAction(StockityAccessibilityService.ACTION_STATUS)
        }
        if (android.os.Build.VERSION.SDK_INT >= 33) registerReceiver(receiver, filter, RECEIVER_NOT_EXPORTED)
        else {
            @Suppress("DEPRECATION")
            registerReceiver(receiver, filter)
        }
        updateManager.register()
        updateManager.installDownloadedApk()
        updateManager.checkAutomatically()
        refreshDashboardStats()
        dashboardStatsRunnable?.let { dashboardHandler.removeCallbacks(it) }
        dashboardStatsRunnable = object : Runnable {
            override fun run() {
                refreshDashboardStats()
                dashboardHandler.postDelayed(this, 5000L)
            }
        }.also { dashboardHandler.postDelayed(it, 5000L) }
        // Minta AccessibilityService membaca ulang window aktif setiap dashboard dibuka.
        sendBroadcast(Intent(StockityAccessibilityService.ACTION_RECHECK).setPackage(packageName))
        if (StockityAccessibilityService.instance != null) {
            statusView?.text = "●  PEMBACA MARKET TERHUBUNG"
        } else {
            statusView?.text = "●  MEMULIHKAN KONEKSI PEMBACA MARKET"
        }
    }

    override fun onStop() {
        dashboardStatsRunnable?.let { dashboardHandler.removeCallbacks(it) }
        dashboardStatsRunnable = null
        try { unregisterReceiver(receiver) } catch (_: Exception) {}
        updateManager.unregister()
        super.onStop()
    }

    private fun refreshDashboardStats() {
        val stats = readDashboardSignalStats()
        dashboardWinValue?.text = stats.wins.toString()
        dashboardLossValue?.text = stats.losses.toString()
        dashboardTotalValue?.text = stats.totalSignals.toString()
        dashboardCancelledValue?.text = stats.cancelled.toString()
        dashboardUnclassifiedValue?.text = stats.unclassified.toString()
        val completed = stats.wins + stats.losses
        dashboardWinRateValue?.text = if (completed > 0) {
            "%.1f%%".format(java.util.Locale.US, stats.wins * 100.0 / completed)
        } else "—"
        dashboardAuditValue?.text =
            "Sumber tunggal: stockity_signal_log.csv • ${stats.csvTotalSignals} sinyal • WIN ${stats.csvWins}, LOSS ${stats.csvLosses}, BATAL ${stats.csvCancelled}\n" +
            "Statistik lama yang tidak memiliki pasangan scanId tidak dicampurkan ke laporan." +
            if (stats.overCount) "\nPERIKSA: jumlah hasil melebihi total sinyal." else ""
    }

    private fun readDashboardSignalStats(): DashboardSignalStats {
        return try {
            val file = File(filesDir, "stockity_signal_log.csv")
            val records = if (file.exists() && file.length() > 0L) {
                parseDashboardCsv(file.readText(Charsets.UTF_8))
            } else emptyList()
            val header = records.firstOrNull()
                ?.mapIndexed { index, name -> name.trim() to index }?.toMap().orEmpty()
            fun field(row: List<String>, name: String): String =
                header[name]?.let { row.getOrNull(it).orEmpty().trim() }.orEmpty()

            val signals = linkedMapOf<String, String>()
            val outcomes = linkedMapOf<String, String>()
            records.drop(1).forEach { row ->
                val event = field(row, "eventType").uppercase(java.util.Locale.US)
                val id = field(row, "scanId")
                if (id.isBlank()) return@forEach
                when (event) {
                    "SCAN" -> {
                        val signal = field(row, "signal").uppercase(java.util.Locale.US)
                        if (signal == "BUY" || signal == "SELL" || signal == "WAIT") signals[id] = signal
                    }
                    "OUTCOME" -> {
                        val primary = field(row, "outcome").uppercase(java.util.Locale.US)
                        val shifted = field(row, "outcomeMode").uppercase(java.util.Locale.US)
                        val outcome = if (primary in setOf("MENANG", "KALAH", "BATAL")) primary
                            else shifted.takeIf { it in setOf("MENANG", "KALAH", "BATAL") }.orEmpty()
                        if (outcome.isNotBlank()) outcomes[id] = outcome
                    }
                }
            }

            val buy = signals.values.count { it == "BUY" }
            val sell = signals.values.count { it == "SELL" }
            val wait = signals.values.count { it == "WAIT" }
            val wins = signals.filter { it.value == "BUY" || it.value == "SELL" }
                .count { outcomes[it.key] == "MENANG" }
            val losses = signals.filter { it.value == "BUY" || it.value == "SELL" }
                .count { outcomes[it.key] == "KALAH" }
            val cancelled = signals.filter { it.value == "BUY" || it.value == "SELL" }
                .count { outcomes[it.key] == "BATAL" }
            val totalSignals = buy + sell
            val classified = wins + losses + cancelled
            DashboardSignalStats(
                wins = wins,
                losses = losses,
                cancelled = cancelled,
                totalSignals = totalSignals,
                unclassified = (totalSignals - classified).coerceAtLeast(0),
                csvTotalSignals = totalSignals,
                csvWins = wins,
                csvLosses = losses,
                csvCancelled = cancelled,
                legacyTotalSignals = 0,
                legacyWins = 0,
                legacyLosses = 0,
                legacyCancelled = 0,
                overCount = classified > totalSignals
            )
        } catch (_: Exception) {
            DashboardSignalStats()
        }
    }

    private fun parseDashboardCsv(source: String): List<List<String>> {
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

    private fun sectionBox(title: String) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(16), dp(14), dp(16), dp(16))
        background = GradientDrawable().apply {
            setColor(card)
            cornerRadius = dp(14).toFloat()
        }
        val lp = LinearLayout.LayoutParams(-1, -2)
        lp.setMargins(0, dp(10), 0, 0)
        layoutParams = lp
        addView(label(title, 13, cyan))
    }

    private fun actionButton(value: String, action: () -> Unit) = Button(this).apply {
        text = value
        textSize = 14f
        setTextColor(Color.WHITE)
        isAllCaps = false
        val buttonColor = Color.rgb(0, 115, 145)
        val shape = GradientDrawable().apply {
            setColor(buttonColor)
            cornerRadius = dp(12).toFloat()
        }
        val rippleMask = GradientDrawable().apply {
            setColor(Color.WHITE)
            cornerRadius = dp(12).toFloat()
        }
        background = RippleDrawable(
            ColorStateList.valueOf(Color.argb(75, 220, 250, 255)),
            shape,
            rippleMask
        )
        stateListAnimator = null
        setOnTouchListener { view, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> view.animate()
                    .scaleX(0.975f).scaleY(0.975f).alpha(0.92f)
                    .setDuration(75L).start()
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> view.animate()
                    .scaleX(1f).scaleY(1f).alpha(1f)
                    .setDuration(130L).start()
            }
            false
        }
        setOnClickListener { action() }
        layoutParams = LinearLayout.LayoutParams(-1, dp(52)).apply {
            topMargin = dp(7)
        }
    }

    private fun label(value: String, size: Int, color: Int) = TextView(this).apply {
        text = value
        textSize = size.toFloat()
        setTextColor(color)
        setPadding(dp(2), dp(5), dp(2), dp(5))
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density + 0.5f).toInt()

    companion object {
        private const val STOCKITY_START_URL = "https://stockity-mr.com/auth?invite_code=8a7c5dcebfbb153fe2789f292b8dccd1#SignUp"
    }
}
