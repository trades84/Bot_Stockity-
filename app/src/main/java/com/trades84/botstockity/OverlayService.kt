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
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

class OverlayService : Service() {
    private lateinit var wm: WindowManager
    private var panel: View? = null
    private var expanded = true
    private var market = "Belum terbaca"
    private var payout = "--"
    private var status = "Menunggu layanan pembaca"

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                StockityAccessibilityService.ACTION_MARKET -> {
                    market = intent.getStringExtra("market") ?: "Belum terbaca"
                    payout = intent.getStringExtra("payout") ?: "--"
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
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(receiver, filter, RECEIVER_NOT_EXPORTED)
        else {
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
            setBackgroundColor(Color.rgb(10, 17, 29))
            setPadding(dp(16), dp(8), dp(16), dp(12))
        }
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        header.addView(text("BOT STOCKITY  •  v0.1", 20, Color.CYAN),
            LinearLayout.LayoutParams(0, dp(52), 1f))
        header.addView(Button(this).apply {
            text = if (expanded) "—" else "□"
            textSize = 20f
            contentDescription = if (expanded) "Minimalkan panel" else "Perbesar panel"
            setOnClickListener { expanded = !expanded; render() }
        }, LinearLayout.LayoutParams(dp(54), dp(46)))
        if (expanded) header.addView(Button(this).apply {
            text = "×"
            textSize = 20f
            contentDescription = "Tutup panel"
            setOnClickListener { stopSelf() }
        }, LinearLayout.LayoutParams(dp(50), dp(46)))
        root.addView(header)

        if (expanded) {
            val scroll = ScrollView(this)
            val body = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(0, dp(4), 0, dp(12))
            }

            val active = section("ACTIVE MARKET")
            active.addView(text("MARKET: $market", 18, Color.WHITE))
            active.addView(text("PAYOUT: $payout", 18, Color.WHITE))
            body.addView(active)
            body.addView(text("Status: $status", 16, Color.CYAN).apply {
                setPadding(dp(2), dp(12), dp(2), dp(12))
            })

            addSection(body, "SIGNAL ANALYSIS",
                listOf("WAIT   |   Score: --   |   Expiry: 1 menit"))
            addSection(body, "BUY / DIFFERENCE / SELL",
                listOf("BUY: --     DIFFERENCE: --     SELL: --"))
            addSection(body, "FACTOR STATUS", listOf(
                "Trend: Belum dipindai",
                "Price Action: Belum dipindai",
                "Support / Resistance: Belum dipindai",
                "Momentum: Belum dipindai",
                "Candlestick: Belum dipindai",
                "Bollinger + EMA: Belum dipindai"
            ))
            val age = (System.currentTimeMillis() / 1000L % 60L).toInt()
            addSection(body, "MARKET FILTER", listOf(
                "Status: Belum dipindai",
                "Perkiraan umur candle: $age detik (jam perangkat)"
            ))

            body.addView(actionButton("SCAN") {
                status = "Pindai dimulai"
                render()
                Handler(mainLooper).postDelayed({
                    status = "Siap — analisis belum aktif (Tahap 1–2)"
                    render()
                }, 900)
            })
            body.addView(actionButton("PENGATURAN ACCESSIBILITY") {
                startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            })
            scroll.addView(body)
            root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        } else {
            root.addView(text("MARKET: $market  •  PAYOUT: $payout", 13, Color.WHITE))
        }

        panel = root
        val params = WindowManager.LayoutParams(
            if (expanded) WindowManager.LayoutParams.MATCH_PARENT else WindowManager.LayoutParams.WRAP_CONTENT,
            if (expanded) WindowManager.LayoutParams.MATCH_PARENT else WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = if (expanded) Gravity.TOP or Gravity.START else Gravity.TOP or Gravity.END
            x = if (expanded) 0 else dp(8)
            y = if (expanded) 0 else dp(36)
        }
        wm.addView(root, params)
    }

    private fun section(title: String) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(14), dp(12), dp(14), dp(12))
        setBackgroundColor(Color.rgb(20, 31, 48))
        addView(text(title, 17, Color.CYAN))
    }

    private fun addSection(parent: LinearLayout, title: String, rows: List<String>) {
        val box = section(title)
        rows.forEach { box.addView(text(it, 17, Color.WHITE)) }
        val lp = LinearLayout.LayoutParams(-1, -2)
        lp.setMargins(0, dp(10), 0, 0)
        parent.addView(box, lp)
    }

    private fun actionButton(title: String, action: () -> Unit) = Button(this).apply {
        text = title
        textSize = 17f
        setOnClickListener { action() }
        layoutParams = LinearLayout.LayoutParams(-1, dp(56)).apply {
            topMargin = dp(10)
        }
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
