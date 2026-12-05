package com.trades84.botstockity

import android.app.Activity
import android.content.Intent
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

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val scroll = ScrollView(this)
        val body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(16, 16, 16, 20)
            setBackgroundColor(bg)
        }
        body.addView(label("GENJUR AI  •  v0.1", 23, cyan))
        body.addView(label("Panel kontrol manual Stockity", 13, Color.LTGRAY))
        section(body, "ACTIVE MARKET", listOf("MARKET: Belum terbaca", "PAYOUT: --"))
        statusView = label("Status: Menunggu layanan pembaca", 12, cyan)
        body.addView(statusView)
        section(body, "SIGNAL ANALYSIS", listOf("WAIT   |   Score: --   |   Expiry: 1 menit"))
        section(body, "BUY / DIFFERENCE / SELL", listOf("BUY: --     DIFFERENCE: --     SELL: --"))
        section(body, "FACTOR STATUS", listOf(
            "Trend: Belum dipindai", "Price Action: Belum dipindai",
            "Support / Resistance: Belum dipindai", "Momentum: Belum dipindai",
            "Candlestick: Belum dipindai", "Bollinger + EMA: Belum dipindai"))
        section(body, "MARKET FILTER", listOf("Status: Belum dipindai", "Umur candle (perkiraan jam perangkat): --"))
        body.addView(button("SCAN").apply {
            setOnClickListener {
                statusView?.text = "Status: Pindai dimulai"
                postDelayed({ statusView?.text = "Status: Siap — analisis belum aktif pada Tahap 1–2" }, 900)
            }
        })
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

    private fun startOverlay() {
        if (Settings.canDrawOverlays(this)) startService(Intent(this, OverlayService::class.java))
    }
    private fun section(parent: LinearLayout, title: String, rows: List<String>) {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(14, 12, 14, 12)
            setBackgroundColor(card)
        }
        box.addView(label(title, 13, cyan))
        rows.forEach { box.addView(label(it, 14, Color.WHITE)) }
        val lp = LinearLayout.LayoutParams(-1, -2)
        lp.setMargins(0, 12, 0, 0)
        parent.addView(box, lp)
    }
    private fun label(value: String, size: Int, color: Int) = TextView(this).apply {
        text = value
        textSize = size.toFloat()
        setTextColor(color)
        setPadding(2, 5, 2, 5)
    }
    private fun button(value: String) = Button(this).apply {
        text = value
        setTextColor(Color.WHITE)
        setBackgroundColor(Color.rgb(0, 115, 130))
    }
}
