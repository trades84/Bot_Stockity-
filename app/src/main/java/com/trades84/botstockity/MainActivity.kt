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
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

class MainActivity : Activity() {
    private val bg = Color.rgb(10, 17, 29)
    private val card = Color.rgb(20, 31, 48)
    private val cyan = Color.rgb(0, 220, 235)
    private var statusView: TextView? = null
    private var marketView: TextView? = null
    private var payoutView: TextView? = null
    private lateinit var updateManager: UpdateManager

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                StockityAccessibilityService.ACTION_MARKET -> {
                    marketView?.text = "MARKET: " + (intent.getStringExtra("market") ?: "--")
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
            setPadding(16, 16, 16, 20)
            setBackgroundColor(bg)
        }
        body.addView(label("GENJUR AI  •  v0.1", 23, cyan))
        body.addView(label("Panel kontrol manual Stockity", 13, Color.LTGRAY))
        val marketBox = sectionBox("ACTIVE MARKET")
        marketView = label("MARKET: Belum terbaca", 14, Color.WHITE)
        payoutView = label("PAYOUT: --", 14, Color.WHITE)
        marketBox.addView(marketView)
        marketBox.addView(payoutView)
        body.addView(marketBox)
        statusView = label("Status: Menunggu layanan pembaca", 12, cyan)
        body.addView(statusView)
        addSection(body, "SIGNAL ANALYSIS", listOf("WAIT   |   Score: --   |   Expiry: 1 menit"))
        addSection(body, "BUY / DIFFERENCE / SELL", listOf("BUY: --     DIFFERENCE: --     SELL: --"))
        addSection(body, "FACTOR STATUS", listOf(
            "Trend: Belum dipindai", "Price Action: Belum dipindai",
            "Support / Resistance: Belum dipindai", "Momentum: Belum dipindai",
            "Candlestick: Belum dipindai", "Bollinger + EMA: Belum dipindai"))
        val age = System.currentTimeMillis() / 1000L % 60L
        addSection(body, "MARKET FILTER", listOf(
            "Status: Belum dipindai",
            "Perkiraan umur candle: " + age + " detik (jam perangkat)"))
        body.addView(button("SCAN").apply {
            setOnClickListener {
                statusView?.text = "Status: Pindai dimulai"
                postDelayed({ statusView?.text = "Status: Siap — analisis belum aktif pada Tahap 1–2" }, 900)
            }
        })
        body.addView(button("CEK PEMBARUAN").apply { setOnClickListener { updateManager.checkManually() } })
        body.addView(button("AKTIFKAN IZIN OVERLAY").apply {
            setOnClickListener {
                if (!Settings.canDrawOverlays(this@MainActivity))
                    startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + packageName)))
                else startOverlay()
            }
        })
        body.addView(button("PENGATURAN ACCESSIBILITY").apply {
            setOnClickListener { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
        })
        body.addView(button("TAMPILKAN PANEL MENGAMBANG").apply { setOnClickListener { startOverlay() } })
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

    private fun startOverlay() {
        if (Settings.canDrawOverlays(this)) startService(Intent(this, OverlayService::class.java))
    }
    private fun sectionBox(title: String) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(14, 12, 14, 12)
        setBackgroundColor(card)
        addView(label(title, 13, cyan))
    }
    private fun addSection(parent: LinearLayout, title: String, rows: List<String>) {
        val box = sectionBox(title)
        rows.forEach { box.addView(label(it, 14, Color.WHITE)) }
        val lp = LinearLayout.LayoutParams(-1, -2)
        lp.setMargins(0, 12, 0, 0)
        parent.addView(box, lp)
    }
    private fun label(value: String, size: Int, color: Int) = TextView(this).apply {
        text = value; textSize = size.toFloat(); setTextColor(color); setPadding(2, 5, 2, 5)
    }
    private fun button(value: String) = Button(this).apply {
        text = value; setTextColor(Color.WHITE); setBackgroundColor(Color.rgb(0, 115, 130))
    }
}