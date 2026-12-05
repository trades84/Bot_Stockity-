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
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

class MainActivity : Activity() {
    private val bg = Color.rgb(10, 17, 29)
    private val card = Color.rgb(22, 34, 52)
    private val cyan = Color.rgb(35, 205, 220)
    private val muted = Color.rgb(155, 170, 190)
    private var statusView: TextView? = null
    private var marketView: TextView? = null
    private var payoutView: TextView? = null
    private lateinit var updateManager: UpdateManager

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                StockityAccessibilityService.ACTION_MARKET -> {
                    marketView?.text = "MARKET: " + (intent.getStringExtra("market") ?: "Belum terbaca")
                    payoutView?.text = "PAYOUT: " + (intent.getStringExtra("payout") ?: "--")
                    statusView?.text = "Status: Market terbaca"
                }
                StockityAccessibilityService.ACTION_STATUS ->
                    statusView?.text = "Status: " + (intent.getStringExtra("status") ?: "--")
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        updateManager = UpdateManager(this)
        val scroll = ScrollView(this)
        val body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(16), dp(16), dp(20))
            setBackgroundColor(bg)
        }
        body.addView(label("BOT STOCKITY", 24, cyan))
        body.addView(label("Dashboard kontrol dan analisis Stockity", 14, muted))
        val marketBox = sectionBox("ACTIVE MARKET")
        marketView = label("MARKET: Belum terbaca", 17, Color.WHITE)
        payoutView = label("PAYOUT: --", 16, Color.WHITE)
        marketBox.addView(marketView)
        marketBox.addView(payoutView)
        body.addView(marketBox)
        statusView = label("Status: Menunggu layanan pembaca", 14, cyan)
        body.addView(sectionBox("STATUS").apply { addView(statusView) })
        addSection(body, "SIGNAL ANALYSIS", listOf("WAIT   |   Score: --   |   Expiry: 1 menit"))
        addSection(body, "BUY / DIFFERENCE / SELL", listOf("BUY: --     DIFFERENCE: --     SELL: --"))
        addSection(body, "FACTOR STATUS", listOf(
            "Trend: Belum dipindai", "Price Action: Belum dipindai",
            "Support / Resistance: Belum dipindai", "Momentum: Belum dipindai",
            "Candlestick: Belum dipindai", "Bollinger + EMA: Belum dipindai"))
        val age = System.currentTimeMillis() / 1000L % 60L
        addSection(body, "MARKET FILTER", listOf(
            "Status: Belum dipindai",
            "Perkiraan umur candle: $age detik (jam perangkat)"))
        body.addView(actionButton("SCAN") {
            statusView?.text = "Status: Pindai dimulai"
            statusView?.postDelayed({ statusView?.text = "Status: Siap — analisis belum aktif pada Tahap 1–2" }, 900)
        })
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
        body.addView(actionButton("TAMPILKAN PANEL MENGAMBANG") {
            if (Settings.canDrawOverlays(this@MainActivity)) {
                startService(Intent(this@MainActivity, OverlayService::class.java))
            } else {
                startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:" + packageName)))
            }
        })
        scroll.addView(body)
        setContentView(scroll)
    }

    override fun onStart() {
        super.onStart()
        val filter = IntentFilter().apply {
            addAction(StockityAccessibilityService.ACTION_MARKET)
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

    private fun addSection(parent: LinearLayout, title: String, rows: List<String>) {
        val box = sectionBox(title)
        rows.forEach { box.addView(label(it, 15, Color.WHITE)) }
        parent.addView(box)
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
