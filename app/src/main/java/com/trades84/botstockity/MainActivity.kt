package com.trades84.botstockity

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.content.res.ColorStateList
import android.view.MotionEvent
import android.widget.FrameLayout
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.EditText
import android.text.InputType

class MainActivity : Activity() {
    private val bg = Color.rgb(10, 17, 29)
    private val card = Color.rgb(22, 34, 52)
    private val cyan = Color.rgb(35, 205, 220)
    private val muted = Color.rgb(155, 170, 190)
    private var statusView: TextView? = null
    private lateinit var updateManager: UpdateManager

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
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(4), dp(8), dp(4), dp(12))
        }
        header.addView(label("BOT STOCKITY", 27, cyan))
        header.addView(label("Dashboard kontrol dan analisis Stockity", 14, Color.rgb(205, 216, 230)))
        statusView = label("●  SIAP DIGUNAKAN", 13, cyan)
        header.addView(statusView)
        header.addView(label("VERSI " + (packageManager.getPackageInfo(packageName, 0).versionName ?: "--"), 11, muted))
        body.addView(header)

        val updateSection = sectionBox("PEMBARUAN APLIKASI")
        updateSection.addView(actionButton("CEK PEMBARUAN") { updateManager.checkManually() })
        body.addView(updateSection)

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
        body.addView(accessSection)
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
        autoControls.addView(actionButton("ATUR DETIK SCAN M1") {
            val input = EditText(this@MainActivity).apply {
                inputType = InputType.TYPE_CLASS_NUMBER
                setText(autoPrefs.getInt("scan_second", 40).toString())
                setSelection(text.length); hint = "1–59"
            }
            android.app.AlertDialog.Builder(this@MainActivity)
                .setTitle("Detik pemicu Auto Scan M1")
                .setMessage("Masukkan detik countdown M1 (1–59). Contoh 40 berarti mulai saat timer mendekati 00:40.")
                .setView(input).setNegativeButton("Batal", null)
                .setPositiveButton("Simpan") { _, _ ->
                    val value = input.text.toString().toIntOrNull()
                    if (value == null || value !in 1..59) statusView?.text = "Status: Detik harus 1–59"
                    else { autoPrefs.edit().putInt("scan_second", value).apply(); statusView?.text = "Status: Pemicu M1 disetel 00:" + "%02d".format(value) }
                }.show()
        })
        m5Toggle = actionButton("AUTO SCAN M5: OFF") {
            val enable = !autoPrefs.getBoolean("enabled_m5", false)
            autoPrefs.edit().putBoolean("enabled_m5", enable).putBoolean("enabled", false).apply()
            refreshAutoButtons(); updateAutoModeStatus()
        }
        autoControls.addView(m5Toggle)
        autoControls.addView(actionButton("ATUR DETIK SCAN M5") {
            val input = EditText(this@MainActivity).apply {
                inputType = InputType.TYPE_CLASS_NUMBER
                setText(autoPrefs.getInt("scan_second_m5", 40).toString())
                setSelection(text.length); hint = "1–59"
            }
            android.app.AlertDialog.Builder(this@MainActivity)
                .setTitle("Detik pemicu Auto Scan M5")
                .setMessage("Simpan detik pemicu M5 secara terpisah dari M1 (1–59). Pemicu M5 baru akan dijalankan setelah countdown pergantian candle M5 dapat dibaca secara valid.")
                .setView(input).setNegativeButton("Batal", null)
                .setPositiveButton("Simpan") { _, _ ->
                    val value = input.text.toString().toIntOrNull()
                    if (value == null || value !in 1..59) statusView?.text = "Status: Detik harus 1–59"
                    else { autoPrefs.edit().putInt("scan_second_m5", value).apply(); statusView?.text = "Status: Pemicu M5 disimpan pada 00:" + "%02d".format(value) }
                }.show()
        })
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
        body.addView(autoSection)

        val capturePrefs = getSharedPreferences("capture_settings", MODE_PRIVATE)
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
        body.addView(captureSection)

        val validityPrefs = getSharedPreferences("signal_validity_settings", MODE_PRIVATE)
        val validitySection = sectionBox("BATAS KEDALUWARSA & UMUR CANDLE")
        lateinit var signalExpiryToggle: Button
        lateinit var candleAgeToggle: Button
        fun refreshValidityButtons() {
            signalExpiryToggle.text = if (validityPrefs.getBoolean("expiry_enabled", true))
                "BATAS KEDALUWARSA SINYAL: ON" else "BATAS KEDALUWARSA SINYAL: OFF"
            candleAgeToggle.text = if (validityPrefs.getBoolean("candle_age_enabled", true))
                "BATAS UMUR CANDLE: ON" else "BATAS UMUR CANDLE: OFF"
        }
        signalExpiryToggle = actionButton("BATAS KEDALUWARSA SINYAL: ON") {
            val enabled = !validityPrefs.getBoolean("expiry_enabled", true)
            validityPrefs.edit().putBoolean("expiry_enabled", enabled).apply()
            refreshValidityButtons()
            statusView?.text = if (enabled) "Status: batas kedaluwarsa sinyal aktif"
                else "Status: batas kedaluwarsa sinyal nonaktif"
        }
        validitySection.addView(signalExpiryToggle)
        validitySection.addView(actionButton("ATUR BATAS KEDALUWARSA (DETIK)") {
            val input = EditText(this@MainActivity).apply {
                inputType = InputType.TYPE_CLASS_NUMBER
                setText(validityPrefs.getInt("expiry_seconds", 10).toString())
                setSelection(text.length); hint = "1–59"
            }
            android.app.AlertDialog.Builder(this@MainActivity)
                .setTitle("Batas kedaluwarsa sinyal")
                .setMessage("Sinyal BUY/SELL ditandai KEDALUWARSA saat timer EXP tersisa sebanyak atau kurang dari batas ini. Masukkan 1–59 detik.")
                .setView(input).setNegativeButton("Batal", null)
                .setPositiveButton("Simpan") { _, _ ->
                    val value = input.text.toString().toIntOrNull()
                    if (value == null || value !in 1..59) statusView?.text = "Status: batas kedaluwarsa harus 1–59 detik"
                    else {
                        validityPrefs.edit().putInt("expiry_seconds", value).apply()
                        statusView?.text = "Status: batas kedaluwarsa disimpan $value detik"
                    }
                }.show()
        })
        candleAgeToggle = actionButton("BATAS UMUR CANDLE: ON") {
            val enabled = !validityPrefs.getBoolean("candle_age_enabled", true)
            validityPrefs.edit().putBoolean("candle_age_enabled", enabled).apply()
            refreshValidityButtons()
            statusView?.text = if (enabled) "Status: batas umur candle aktif"
                else "Status: batas umur candle nonaktif"
        }
        validitySection.addView(candleAgeToggle)
        validitySection.addView(actionButton("ATUR BATAS UMUR CANDLE (DETIK)") {
            val input = EditText(this@MainActivity).apply {
                inputType = InputType.TYPE_CLASS_NUMBER
                setText(validityPrefs.getInt("candle_age_seconds", 45).toString())
                setSelection(text.length); hint = "1–59"
            }
            android.app.AlertDialog.Builder(this@MainActivity)
                .setTitle("Batas umur candle")
                .setMessage("Candle sementara dimasukkan ke analisis jika umurnya mencapai batas ini. Masukkan 1–59 detik.")
                .setView(input).setNegativeButton("Batal", null)
                .setPositiveButton("Simpan") { _, _ ->
                    val value = input.text.toString().toIntOrNull()
                    if (value == null || value !in 1..59) statusView?.text = "Status: batas umur candle harus 1–59 detik"
                    else {
                        validityPrefs.edit().putInt("candle_age_seconds", value).apply()
                        statusView?.text = "Status: batas umur candle disimpan $value detik"
                    }
                }.show()
        })
        refreshValidityButtons()
        validitySection.addView(label(
            "Default: kedaluwarsa ON 10 detik; umur candle ON 45 detik. Pengaturan diterapkan pada SCAN berikutnya dan tersimpan otomatis.",
            11, muted
        ))
        body.addView(validitySection)

        val panelSection = sectionBox("PANEL ANALISIS")
        panelSection.addView(actionButton("TAMPILKAN PANEL MENGAMBANG") {
            if (Settings.canDrawOverlays(this@MainActivity)) {
                startService(Intent(this@MainActivity, OverlayService::class.java))
            } else {
                startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:" + packageName)))
            }
        })
        body.addView(panelSection)
        body.layoutParams = android.view.ViewGroup.LayoutParams(
            android.view.ViewGroup.LayoutParams.MATCH_PARENT,
            android.view.ViewGroup.LayoutParams.MATCH_PARENT
        )
        scroll.addView(body)
        val root = FrameLayout(this)
        root.addView(scroll, FrameLayout.LayoutParams(-1, -1))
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
        // Minta AccessibilityService membaca ulang window aktif setiap dashboard dibuka.
        sendBroadcast(Intent(StockityAccessibilityService.ACTION_RECHECK).setPackage(packageName))
        if (StockityAccessibilityService.instance != null) {
            statusView?.text = "●  PEMBACA MARKET TERHUBUNG"
        } else {
            statusView?.text = "●  MEMULIHKAN KONEKSI PEMBACA MARKET"
        }
    }

    override fun onStop() {
        try { unregisterReceiver(receiver) } catch (_: Exception) {}
        updateManager.unregister()
        super.onStop()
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
}
