package com.trades84.botstockity

import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Color
import android.graphics.PixelFormat
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.provider.Settings
import android.view.Gravity
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView

class OverlayService : Service() {
    private lateinit var wm: WindowManager
    private var panel: LinearLayout? = null
    private var expanded = false
    private var market = "MARKET: --"
    private var payout = "PAYOUT: --"
    private var status = "Menunggu Stockity"

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                StockityAccessibilityService.ACTION_MARKET -> {
                    market = "MARKET: " + (intent.getStringExtra("market") ?: "--")
                    payout = "PAYOUT: " + (intent.getStringExtra("payout") ?: "--")
                    status = "Market terbaca"
                    render()
                }
                StockityAccessibilityService.ACTION_STATUS -> {
                    status = intent.getStringExtra("status") ?: "Status tidak diketahui"
                    render()
                }
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        wm = getSystemService(WINDOW_SERVICE) as WindowManager
        val filter = IntentFilter().apply {
            addAction(StockityAccessibilityService.ACTION_MARKET)
            addAction(StockityAccessibilityService.ACTION_STATUS)
        }
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(receiver, filter, RECEIVER_NOT_EXPORTED)
        } else {
            @Suppress("DEPRECATION")
            registerReceiver(receiver, filter)
        }
        render()
    }

    private fun render() {
        if (!Settings.canDrawOverlays(this)) { stopSelf(); return }
        panel?.let { try { wm.removeView(it) } catch (_: Exception) {} }
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(12, 8, 12, 8)
            setBackgroundColor(Color.rgb(10, 25, 39))
        }
        box.addView(text("GENJUR AI  •  v0.1", 14, Color.CYAN))
        box.addView(text(market + "   " + payout, 12, Color.WHITE))
        box.addView(text(status, 10, Color.LTGRAY))
        val controls = LinearLayout(this)
        controls.addView(Button(this).apply {
            text = if (expanded) "Tutup" else "Buka"
            setOnClickListener { expanded = !expanded; render() }
        })
        controls.addView(Button(this).apply { text = "×"; setOnClickListener { stopSelf() } })
        box.addView(controls)
        if (expanded) {
            val age = (System.currentTimeMillis() / 1000L % 60L).toInt()
            box.addView(text(
                "SIGNAL: WAIT  |  SCORE: --  |  EXPIRY: 1 menit\n" +
                "BUY: --   DIFFERENCE: --   SELL: --\n" +
                "Trend: Belum dipindai\nPrice Action: Belum dipindai\n" +
                "Support / Resistance: Belum dipindai\nMomentum: Belum dipindai\n" +
                "Candlestick: Belum dipindai\nBollinger + EMA: Belum dipindai\n" +
                "Market Filter: Belum dipindai\nPerkiraan umur candle: " + age + " detik (jam perangkat)",
                12, Color.WHITE))
            box.addView(Button(this).apply {
                text = "SCAN"
                setOnClickListener {
                    status = "Pindai dimulai"
                    render()
                    Handler(mainLooper).postDelayed({
                        status = "Siap — analisis belum aktif (Tahap 1–2)"
                        render()
                    }, 900)
                }
            })
        }
        panel = box
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply { gravity = Gravity.TOP or Gravity.END; x = 12; y = 140 }
        wm.addView(box, params)
    }

    private fun text(value: String, size: Int, color: Int) = TextView(this).apply {
        text = value; textSize = size.toFloat(); setTextColor(color); setPadding(2, 4, 2, 4)
    }
    override fun onDestroy() {
        try { unregisterReceiver(receiver) } catch (_: Exception) {}
        panel?.let { try { wm.removeView(it) } catch (_: Exception) {} }
        panel = null
        super.onDestroy()
    }
    override fun onBind(intent: Intent?): IBinder? = null
}
