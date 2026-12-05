package com.trades84.botstockity

import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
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
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.ProgressBar
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.ImageView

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
    private var marketTextView: TextView? = null
    private var payoutTextView: TextView? = null
    private var timingTextView: TextView? = null
    private var captureStatusView: TextView? = null
    private var captureThumbnail: ImageView? = null
    private var scanInProgress = false
    private val marketFilterViews = mutableMapOf<String, TextView>()
    private var buyTimerBase: Int? = null
    private var expiryTimerBase: Int? = null
    private var timerBaseAt = 0L
    private lateinit var handler: Handler
    private val timerTick = object : Runnable {
        override fun run() {
            if (marketActive) refreshMarketFilterTimers()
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
                    if (market == nextMarket && payout == nextPayout && buyTime == nextBuyTime && expiryTime == nextExpiryTime && status == "Market terbaca") return
                    market = nextMarket
                    payout = nextPayout
                    buyTime = nextBuyTime
                    expiryTime = nextExpiryTime
                    marketActive = true
                    buyTimerBase = parseTimerSeconds(buyTime)
                    expiryTimerBase = parseTimerSeconds(expiryTime)
                    timerBaseAt = SystemClock.elapsedRealtime()
                    status = "Market terbaca"
                    if (expanded) refreshExpandedPanel() else refreshCompactBar()
                }
                StockityAccessibilityService.ACTION_STATUS -> {
                    val nextStatus = intent.getStringExtra("status") ?: "Status tidak diketahui"
                    if (status == nextStatus) return
                    status = nextStatus
                    marketActive = nextStatus == "Market terbaca"
                    if (!marketActive) {
                        market = if (nextStatus.contains("Stockity tidak aktif", true)) "Stockity tidak aktif" else "Belum terbaca"
                        payout = "--"
                        buyTime = "tidak terbaca"
                        expiryTime = "tidak terbaca"
                        buyTimerBase = null
                        expiryTimerBase = null
                        if (expanded) refreshExpandedPanel() else refreshCompactBar()
                    } else statusTextView?.text = status
                }
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        handler = Handler(mainLooper)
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
        handler.post(timerTick)
    }

    private fun render() {
        if (!Settings.canDrawOverlays(this)) { stopSelf(); return }
        panel?.let { try { wm.removeView(it) } catch (_: Exception) {} }
        compactInfoTextView = null
        marketTextView = null
        payoutTextView = null
        timingTextView = null
        captureStatusView = null
        captureThumbnail = null
        marketFilterViews.clear()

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
        header.addView(text("v" + (packageManager.getPackageInfo(packageName, 0).versionName ?: "--"), 8, MUTED).apply { gravity = Gravity.CENTER; setPadding(0, 0, dp(5), 0) })
        header.addView(text("LIVE PANEL", 7, MUTED).apply { gravity = Gravity.CENTER; includeFontPadding = false; setPadding(dp(2), 0, dp(5), 0) })
        header.addView(headerControl(if (expanded) "−" else "BUKA", if (expanded) "Minimalkan panel" else "Buka kembali panel") {
            if (expanded) minimizePanel() else expandPanel()
        }, LinearLayout.LayoutParams(if (expanded) dp(40) else dp(54), dp(32)).apply { marginStart = dp(5) })
        if (expanded) header.addView(headerControl("×", "Tutup panel") {
            stopSelf()
        }, LinearLayout.LayoutParams(dp(34), dp(28)).apply { marginStart = dp(4) })
        root.addView(header)

        if (expanded) {
            val body = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(0, dp(2), 0, dp(2))
            }

            val marketCard = card("ACTIVE MARKET")
            val marketInfoRow = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            marketTextView = text(market, 16, if (marketActive) Color.WHITE else MUTED).apply { maxLines = 1; includeFontPadding = false }
            marketInfoRow.addView(marketTextView, 
                LinearLayout.LayoutParams(0, -2, 1f).apply {
                    marginEnd = dp(8)
                })
            val payoutCard = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                setPadding(dp(8), dp(5), dp(8), dp(5))
                background = rounded(Color.rgb(32, 49, 72), dp(10))
                addView(text("PAYOUT", 9, CYAN).apply {
                    includeFontPadding = false
                    maxLines = 1
                    setPadding(0, 0, 0, dp(2))
                })
                payoutTextView = text(payout, 15, if (marketActive) Color.WHITE else MUTED).apply {
                    includeFontPadding = false
                    maxLines = 1
                    setPadding(0, 0, 0, 0)
                }
                addView(payoutTextView)
            }
            marketInfoRow.addView(payoutCard, LinearLayout.LayoutParams(dp(108), dp(56)))
            marketCard.addView(marketInfoRow)
            addWeightedCard(body, marketCard, 1.00f)
            addWeightedCard(body, card("STATUS").apply {
                gravity = Gravity.CENTER_VERTICAL
                statusTextView = text(status, 12, Color.WHITE).apply {
                    maxLines = 2
                    setPadding(0, dp(2), 0, dp(2))
                }
                addView(statusTextView)
            }, 0.90f)

            addWeightedCard(body, card("SIGNAL ANALYSIS").apply {
                val signalRow = LinearLayout(this@OverlayService).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                }

                fun signalInfoCard(label: String, value: String, valueSize: Int) =
                    LinearLayout(this@OverlayService).apply {
                        orientation = LinearLayout.VERTICAL
                        gravity = Gravity.CENTER
                        setPadding(dp(4), dp(4), dp(4), dp(4))
                        background = rounded(Color.rgb(34, 52, 76), dp(12))
                        addView(text(label, 10, CYAN).apply {
                            gravity = Gravity.CENTER
                            letterSpacing = 0.015f
                            maxLines = 1
                        })
                        addView(text(value, valueSize, Color.WHITE).apply {
                            gravity = Gravity.CENTER
                            setPadding(0, dp(2), 0, 0)
                            maxLines = 1
                            includeFontPadding = false
                        })
                        layoutParams = LinearLayout.LayoutParams(0, dp(62), 1f)
                    }

                signalRow.addView(signalInfoCard("SIGNAL", "WAIT", 17),
                    LinearLayout.LayoutParams(0, dp(62), 1f).apply { marginEnd = dp(5) })
                signalRow.addView(signalInfoCard("SCORE", "--", 16),
                    LinearLayout.LayoutParams(0, dp(62), 1f).apply {
                        marginStart = dp(2)
                        marginEnd = dp(2)
                    })
                val timingCard = signalInfoCard("WAKTU BELI", buyTime, 11)
                timingTextView = timingCard.getChildAt(1) as TextView
                signalRow.addView(timingCard,
                    LinearLayout.LayoutParams(0, dp(62), 1f).apply { marginStart = dp(5) })
                addView(signalRow)
            }, 1.25f)

            addWeightedCard(body, card("BUY / DIFFERENCE / SELL").apply {
                val metrics = LinearLayout(this@OverlayService).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                }

                fun metricInfoCard(label: String, value: String, color: Int) =
                    LinearLayout(this@OverlayService).apply {
                        orientation = LinearLayout.VERTICAL
                        gravity = Gravity.CENTER
                        setPadding(dp(4), dp(5), dp(4), dp(5))
                        background = rounded(Color.rgb(34, 52, 76), dp(12))
                        addView(text(label, 10, CYAN).apply {
                            gravity = Gravity.CENTER
                            letterSpacing = 0.01f
                            maxLines = 1
                        })
                        addView(text(value, 18, color).apply {
                            gravity = Gravity.CENTER
                            setPadding(0, dp(3), 0, 0)
                            maxLines = 1
                            includeFontPadding = false
                        })
                    }

                metrics.addView(metricInfoCard("BUY", "--", GREEN),
                    LinearLayout.LayoutParams(0, dp(62), 1f).apply { marginEnd = dp(5) })
                metrics.addView(metricInfoCard("DIFFERENCE", "--", Color.WHITE),
                    LinearLayout.LayoutParams(0, dp(62), 1f).apply {
                        marginStart = dp(2)
                        marginEnd = dp(2)
                    })
                metrics.addView(metricInfoCard("SELL", "--", RED),
                    LinearLayout.LayoutParams(0, dp(62), 1f).apply { marginStart = dp(5) })
                addView(metrics)
            }, 0.90f)

            addWeightedCard(body, card("FACTOR STATUS").apply {
                addView(factorGridRow("TREND", "PRICE ACTION"))
                addView(factorGridRow("SUPPORT / RESISTANCE", "MOMENTUM"))
                addView(factorGridRow("CANDLESTICK", "BOLLINGER + EMA"))
            }, 2.70f)

            val buySeconds = parseTimerSeconds(buyTime)
            val expirySeconds = parseTimerSeconds(expiryTime)
            val candleAge = buySeconds?.let { (60 - it).coerceIn(0, 60).toString() + " detik" } ?: "--"
            val timerDifference = if (buySeconds != null && expirySeconds != null) kotlin.math.abs(buySeconds - expirySeconds).toString() + " detik" else "--"
            val deviceClock = java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.getDefault()).format(java.util.Date())
            Log.d("BotStockityTimer", "buy_timer=" + buyTime + "; expiry_timer=" + expiryTime + "; candle_age=" + candleAge + "; device_clock=" + deviceClock)
            addWeightedCard(body, card("MARKET FILTER").apply {
                addFactor(this, "Status", if (marketActive) "Market terbaca" else "—")
                addFactor(this, "Umur candle", if (marketActive) candleAge else "—").also { marketFilterViews["age"] = it }
                addFactor(this, "Kedaluwarsa", if (marketActive) expiryTime else "—").also { marketFilterViews["expiry"] = it }
                addFactor(this, "Selisih timer", if (marketActive) timerDifference else "—").also { marketFilterViews["difference"] = it }
                addFactor(this, "Durasi jika beli sekarang", if (marketActive) expiryTime else "—").also { marketFilterViews["duration"] = it }
            }, 1.35f)

            val scanButton = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER
                isClickable = true
                isFocusable = true
                background = RippleDrawable(
                    ColorStateList.valueOf(Color.argb(65, 255, 255, 255)),
                    rounded(Color.rgb(0, 135, 170), dp(12)),
                    null
                )
                val scanLabel = text("SCAN", 15, Color.WHITE).apply {
                    gravity = Gravity.CENTER
                    includeFontPadding = false
                }
                val scanProgress = ProgressBar(this@OverlayService, null, android.R.attr.progressBarStyleSmall).apply {
                    indeterminateTintList = ColorStateList.valueOf(Color.WHITE)
                    visibility = View.GONE
                }
                addView(scanLabel)
                addView(scanProgress, LinearLayout.LayoutParams(dp(20), dp(20)).apply {
                    marginStart = dp(9)
                })
                setOnClickListener {
                    if (!marketActive) {
                        status = if (market == "Stockity tidak aktif") "SCAN ditolak: Stockity tidak aktif" else "SCAN ditolak: market belum terbaca"
                        statusTextView?.text = status
                        return@setOnClickListener
                    }
                    if (!isEnabled) return@setOnClickListener
                    isEnabled = false
                    scanLabel.text = "MEMINDAI..."
                    scanProgress.visibility = View.VISIBLE
                    animate().scaleX(0.97f).scaleY(0.97f).setDuration(90).withEndAction {
                        animate().scaleX(1f).scaleY(1f).setDuration(120).start()
                    }.start()
                    if (scanInProgress) return@setOnClickListener
                    scanInProgress = true
                    status = "Mengambil tangkapan layar (Mode A)..."
                    statusTextView?.text = status
                    captureStatusView?.text = "Menyiapkan tangkapan layar..."
                    val targetPanel = panel
                    val service = StockityAccessibilityService.instance
                    val params = targetPanel?.layoutParams as? WindowManager.LayoutParams
                    if (targetPanel == null || service == null || params == null) {
                        finishScanUi(this, scanLabel, scanProgress, "Gagal: panel/layanan screenshot tidak tersedia")
                        return@setOnClickListener
                    }
                    try {
                        wm.removeView(targetPanel)
                    } catch (e: Exception) {
                        finishScanUi(this, scanLabel, scanProgress, "Gagal melepas panel: ${e.message ?: "WindowManager error"}")
                        return@setOnClickListener
                    }
                    handler.postDelayed({
                        service.captureDisplay { bitmap, failure ->
                            try {
                                if (panel === targetPanel && targetPanel.parent == null) wm.addView(targetPanel, params)
                            } catch (e: Exception) {
                                Log.e("BotStockityCapture", "Gagal memasang kembali panel", e)
                            }
                            if (bitmap != null && !bitmap.isRecycled) {
                                captureThumbnail?.setImageBitmap(bitmap)
                                captureThumbnail?.visibility = View.VISIBLE
                                captureStatusView?.text = "OK • ${bitmap.width} × ${bitmap.height} px"
                                status = "Tangkapan berhasil • ${bitmap.width} × ${bitmap.height} px"
                            } else {
                                captureStatusView?.text = "GAGAL • ${failure ?: "Bitmap kosong"}"
                                captureThumbnail?.visibility = View.GONE
                                status = "Tangkapan gagal: ${failure ?: "Bitmap kosong"}"
                            }
                            statusTextView?.text = status
                            scanProgress.visibility = View.GONE
                            scanLabel.text = "SCAN"
                            isEnabled = true
                            scanInProgress = false
                        }
                    }, 100L)
                }
                layoutParams = LinearLayout.LayoutParams(-1, dp(52)).apply {
                    topMargin = dp(4)
                }
            }
            body.addView(scanButton)
            addWeightedCard(body, card("HASIL TANGKAPAN").apply {
                captureStatusView = text("Belum ada tangkapan", 11, MUTED)
                addView(captureStatusView)
                captureThumbnail = ImageView(this@OverlayService).apply {
                    scaleType = ImageView.ScaleType.FIT_CENTER
                    visibility = View.GONE
                    adjustViewBounds = true
                    maxHeight = dp(150)
                }
                addView(captureThumbnail, LinearLayout.LayoutParams(-1, dp(150)))
            }, 0.9f)
            val scroll = android.widget.ScrollView(this).apply { isFillViewport = false; clipToPadding = false; setPadding(0, 0, 0, dp(12)); addView(body, android.view.ViewGroup.LayoutParams(-1, -2)) }
            root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        } else {
            compactInfoTextView = text(if (marketActive) "$market  •  PAYOUT $payout" else "Stockity tidak aktif  •  PAYOUT --", 11, MUTED).apply {
                maxLines = 1
                includeFontPadding = false
            }
            root.addView(compactInfoTextView)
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

        panel = root
        val params = WindowManager.LayoutParams(
            if (expanded) WindowManager.LayoutParams.MATCH_PARENT else dp(244),
            if (expanded) WindowManager.LayoutParams.MATCH_PARENT else dp(58),
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            val prefs = getSharedPreferences("floating_bar", MODE_PRIVATE)
            x = if (expanded) 0 else prefs.getInt("x", (resources.displayMetrics.widthPixels - dp(260)).coerceAtLeast(0))
            y = if (expanded) 0 else prefs.getInt("y", dp(36))
        }
        wm.addView(root, params)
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
        statusTextView?.text = status
        timingTextView?.text = if (marketActive) "$buyTime / $expiryTime" else "-- / --"
        refreshMarketFilterTimers()
    }

    private fun refreshMarketFilterTimers() {
        if (!marketActive) {
            marketFilterViews.values.forEach { it.text = "—" }
            return
        }
        val elapsed = ((SystemClock.elapsedRealtime() - timerBaseAt) / 1000L).toInt().coerceAtLeast(0)
        val buy = buyTimerBase?.minus(elapsed)?.coerceAtLeast(0)
        val expiry = expiryTimerBase?.minus(elapsed)?.coerceAtLeast(0)
        fun clock(seconds: Int?) = seconds?.let { "%02d:%02d".format(it / 60, it % 60) } ?: "—"
        val age = buy?.let { (60 - (it % 60)).coerceIn(0, 60).toString() + " detik" } ?: "—"
        val difference = if (buy != null && expiry != null) kotlin.math.abs(buy - expiry).toString() + " detik" else "—"
        marketFilterViews["age"]?.text = age
        marketFilterViews["expiry"]?.text = clock(expiry)
        marketFilterViews["difference"]?.text = difference
        marketFilterViews["duration"]?.text = clock(expiry)
        timingTextView?.text = if (buy != null && expiry != null) "${clock(buy)} / ${clock(expiry)}" else "-- / --"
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

    private fun refreshCompactBar() {
        compactInfoTextView?.apply {
            text = if (marketActive) market + "  •  PAYOUT " + payout else "Stockity tidak aktif  •  PAYOUT --"
            setTextColor(MUTED)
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

    private fun addWeightedCard(parent: LinearLayout, view: View, weight: Float) {
        // Tinggi kartu mengikuti isi; ScrollView menangani konten yang melebihi layar.
        parent.addView(view, LinearLayout.LayoutParams(-1, -2).apply {
            bottomMargin = dp(7)
        })
    }

    private fun card(title: String) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(9), dp(3), dp(9), dp(3))
        background = rounded(CARD, dp(14))
        addView(text(title, 12, CYAN).apply {
            letterSpacing = 0.07f
            setPadding(0, 0, 0, dp(2))
        })
        layoutParams = LinearLayout.LayoutParams(-1, -1)
    }

    private fun factorCard(name: String, value: String) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(8), dp(4), dp(8), dp(4))
        background = rounded(Color.rgb(34, 52, 76), dp(12))
        addView(text(name, 11, CYAN).apply {
            letterSpacing = 0.025f
            setPadding(0, 0, 0, dp(4))
        })
        addView(text(value, 11, MUTED))
        layoutParams = LinearLayout.LayoutParams(-1, -1)
    }

    private fun factorGridRow(left: String, right: String) = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        val leftCard = factorCard(left, "Belum dipindai")
        val rightCard = factorCard(right, "Belum dipindai")
        addView(leftCard, LinearLayout.LayoutParams(0, -2, 1f).apply {
            marginEnd = dp(6)
        })
        addView(rightCard, LinearLayout.LayoutParams(0, -2, 1f).apply {
            marginStart = dp(6)
        })
        layoutParams = LinearLayout.LayoutParams(-1, dp(58)).apply { bottomMargin = dp(5) }
    }

    private fun addFactor(parent: LinearLayout, name: String, value: String): TextView {
        val valueView = text(value, 11, MUTED).apply { gravity = Gravity.END }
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
