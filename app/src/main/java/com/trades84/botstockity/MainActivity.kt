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
        body.addView(label("BOT STOCKITY", 24, cyan))
        body.addView(label("Dashboard kontrol dan analisis Stockity", 14, muted))
        body.addView(label("Kontrol aplikasi dan akses panel analisis", 14, muted))
        statusView = label("Siap digunakan", 13, cyan)
        body.addView(statusView)
        body.addView(label("Versi " + (packageManager.getPackageInfo(packageName, 0).versionName ?: "--"), 11, muted))
        body.addView(actionButton("CEK PEMBARUAN") { updateManager.checkManually() })
        body.addView(actionButton("AKTIFKAN IZIN OVERLAY") {
            if (!Settings.canDrawOverlays(this@MainActivity)) {
                startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:" + packageName)))
            } else {
                statusView?.text = "Status: Izin overlay sudah aktif"
            }
        })
        body.addView(actionButton("PENGATURAN ACCESSIBILITY") {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        })
        body.addView(actionButton("UJI MODE TANGKAPAN") {
            android.app.AlertDialog.Builder(this@MainActivity)
                .setTitle("Uji Mode Tangkapan")
                .setMessage("Uji otomatis A/B/C belum aman dijalankan pada build ini karena hasil sebelumnya tidak tampil dan proses dapat melewati 20 detik. Tombol ini belum menjalankan pengujian agar tidak menyajikan hasil perkiraan.")
                .setPositiveButton("Tutup", null)
                .show()
        })
        val autoPrefs = getSharedPreferences("auto_scan_settings", MODE_PRIVATE)
        lateinit var autoScanToggle: Button
        autoScanToggle = actionButton(
            if (autoPrefs.getBoolean("enabled", false)) "AUTO SCAN: ON" else "AUTO SCAN: OFF"
        ) {
            val enabled = !autoPrefs.getBoolean("enabled", false)
            autoPrefs.edit().putBoolean("enabled", enabled).apply()
            autoScanToggle.text = if (enabled) "AUTO SCAN: ON" else "AUTO SCAN: OFF"
            statusView?.text = if (enabled) "Status: Auto Scan aktif" else "Status: Auto Scan nonaktif"
        }
        body.addView(autoScanToggle)
        body.addView(actionButton("ATUR DETIK SCAN (DEFAULT 40)") {
            val input = EditText(this@MainActivity).apply {
                inputType = InputType.TYPE_CLASS_NUMBER
                setText(autoPrefs.getInt("scan_second", 40).toString())
                setSelection(text.length)
                hint = "1–59"
            }
            android.app.AlertDialog.Builder(this@MainActivity)
                .setTitle("Detik pemicu Auto Scan")
                .setMessage("Masukkan detik countdown M1 (1–59). Contoh 40 berarti mulai saat timer mendekati 00:40.")
                .setView(input)
                .setNegativeButton("Batal", null)
                .setPositiveButton("Simpan") { _, _ ->
                    val value = input.text.toString().toIntOrNull()
                    if (value == null || value !in 1..59) {
                        statusView?.text = "Status: Detik harus 1–59"
                    } else {
                        autoPrefs.edit().putInt("scan_second", value).apply()
                        statusView?.text = "Status: Auto Scan disetel pada 00:" + "%02d".format(value)
                    }
                }.show()
        })
        body.addView(actionButton("TAMPILKAN PANEL MENGAMBANG") {
            if (Settings.canDrawOverlays(this@MainActivity)) {
                startService(Intent(this@MainActivity, OverlayService::class.java))
            } else {
                startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:" + packageName)))
            }
        })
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
    }

    override fun onStop() {
        try { unregisterReceiver(receiver) } catch (_: Exception) {}
        updateManager.unregister()
        super.onStop()
    }

    private fun sectionBox(title: String) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(14), dp(12), dp(14), dp(14))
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
        setBackgroundColor(Color.rgb(0, 115, 145))
        setOnClickListener { action() }
        layoutParams = LinearLayout.LayoutParams(-1, dp(52)).apply {
            topMargin = dp(8)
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
