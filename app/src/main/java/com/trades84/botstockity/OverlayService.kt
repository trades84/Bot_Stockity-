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
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

class OverlayService : Service() {
    private lateinit var wm: WindowManager
    private var panel: View? = null
    private var expanded = true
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

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.rgb(10, 25, 39))
            setPadding(dp(14), dp(10), dp(14), dp(12))
        }

        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val title = text("BOT STOCKITY  •  v0.1", 18, Color.CYAN)
        header.addView(title, LinearLayout.LayoutParams(0, dp(48), 1f))

        val minimize = Button(this).apply {
            text = if (expanded) "—" else "□"
            textSize = 20f
            contentDescription = if (expanded) "Minimalkan panel" else "Perbesar panel"
            setOnClickListener { expanded = !expanded; render() }
        }
        header.addView(minimize, LinearLayout.LayoutParams(dp(52), dp(44)))

        if (expanded) {
            val close = Button(this).apply {
                text = "×"
                textSize = 20f
                contentDescription = "Tutup panel"
                setOnClickListener { stopSelf() }
            }
            header.addView(close, LinearLayout.LayoutParams(dp(52), dp(44)))
        }
        root.addView(header)

        if (expanded) {
            root.addView(text(market + "    " + payout, 16, Color.WHITE))
            root.addView(text(status, 13, Color.LTGRAY))

            val scroll = ScrollView(this)
            val details = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(0, dp(12), 0, dp(8))
            }
            val age = (System.currentTimeMillis() / 1000L % 60L).toInt()
            details.addView(text(
                "SIGNAL: WAIT  |  SCORE: --  |  EXPIRY: 1 menit\n" +
                "BUY: --   DIFFERENCE: --   SELL: --\n" +
                "Trend: Belum dipindai\nPrice Action: Belum dipindai\n" +
                "Support / Resistance: Belum dipindai\nMomentum: Belum dipindai\n" +
                "Candlestick: Belum dipindai\nBollinger + EMA: Belum dipindai\n" +
                "Market Filter: Belum dipindai\nPerkiraan umur candle: " + age + " detik (jam perangkat)",
                16, Color.WHITE
            ))
            details.addView(Button(this).apply {
                text = "SCAN"
                textSize = 18f
                setOnClickListener {
                    status = "Pindai dimulai"
                    render()
                    Handler(mainLooper).postDelayed({
                        status = "Siap — analisis belum aktif (Tahap 1–2)"
                        render()
                    }, 900)
                }
            }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(58)))
            scroll.addView(details)
            root.addView(scroll, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f
            ))
        } else {
            root.addView(text(market + "  •  " + payout, 12, Color.WHITE))
            root.setPadding(dp(10), dp(4), dp(10), dp(6))
        }

        panel = root
        val params = WindowManager.LayoutParams(
            if (expanded) WindowManager.LayoutParams.MATCH_PARENT else WindowManager.LayoutParams.WRAP_CONTENT,
            if (expanded) WindowManager.LayoutParams.MATCH_PARENT else WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = if (expanded) Gravity.TOP or Gravity.START else Gravity.TOP or Gravity.END
            x = if (expanded) 0 else dp(8)
            y = if (expanded) 0 else dp(36)
        }
        wm.addView(root, params)
    }

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density + 0.5f).toInt()

    private fun text(value: String, size: Int, color: Int) = TextView(this).apply {
        text = value
        textSize = size.toFloat()
        setTextColor(color)
        setPadding(dp(2), dp(5), dp(2), dp(5))
    }

    override fun onDestroy() {
        try { unregisterReceiver(receiver) } catch (_: Exception) {}
        panel?.let { try { wm.removeView(it) } catch (_: Exception) {} }
        panel = null
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
