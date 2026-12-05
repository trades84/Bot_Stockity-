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
    private var comparisonTextView: TextView? = null
    private var comparisonThumbnail: ImageView? = null
    private var comparisonRunning = false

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
                        if (expanded) refreshExpandedPanel() else refreshCompactBar()
                    } else statusTextView?.text = status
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
        compactInfoTextView = null
        marketTextView = null
        payoutTextView = null
        timingTextView = null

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
                addFactor(this, "Status", if (marketActive) "Market terbaca" else "Stockity tidak aktif")
                addFactor(this, "Umur candle", candleAge)
                addFactor(this, "Kedaluwarsa", expiryTime)
                addFactor(this, "Selisih timer", timerDifference)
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
                    status = "Pemindaian dimulai"
                    statusTextView?.text = status
                    Handler(mainLooper).postDelayed({
                        scanProgress.visibility = View.GONE
                        scanLabel.text = "SCAN"
                        isEnabled = true
                        status = "Siap — analisis belum aktif (Tahap 1–2)"
                        statusTextView?.text = status
                    }, 900)
                }
                layoutParams = LinearLayout.LayoutParams(-1, dp(52)).apply {
                    topMargin = dp(4)
                }
            }
            body.addView(scanButton)
            val testCard = card("UJI MODE TANGKAPAN").apply {
                comparisonTextView = text("Belum diuji di perangkat ini", 10, MUTED)
                addView(comparisonTextView)
                comparisonThumbnail = ImageView(this@OverlayService).apply {
                    scaleType = ImageView.ScaleType.CENTER_INSIDE
                    visibility = View.GONE
                }
                addView(comparisonThumbnail, LinearLayout.LayoutParams(-1, dp(86)))
                addView(headerControl("UJI MODE", "Jalankan perbandingan A, B, C") {
                    if (!comparisonRunning) runCaptureComparison()
                }, LinearLayout.LayoutParams(-1, dp(38)))
            }
            addWeightedCard(body, testCard, 1.0f)
            root.addView(body, LinearLayout.LayoutParams(-1, 0, 1f))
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

    private data class Trial(val mode: String, val delay: Int, val attempt: Int)
    private fun runCaptureComparison() {
        val service = StockityAccessibilityService.instance
        val view = panel
        if (service == null || view == null) { comparisonTextView?.text = "Uji gagal: layanan aksesibilitas tidak aktif"; return }
        comparisonRunning = true
        comparisonTextView?.text = "Uji berjalan; jangan pindah aplikasi"
        val trials = mutableListOf<Trial>()
        for (mode in listOf("A", "B")) for (delay in listOf(0, 50, 100, 150, 300)) for (n in 1..5) trials.add(Trial(mode, delay, n))
        for (n in 1..5) trials.add(Trial("C", 0, n))
        val clean = mutableMapOf<String, Int>()
        val total = mutableMapOf<String, Long>()
        var index = 0
        val handler = Handler(mainLooper)
        fun next() {
            if (index >= trials.size) {
                val rows = mutableListOf("MODE | JEDA | BERSIH/5 | TOTAL")
                for (mode in listOf("A", "B")) for (delay in listOf(0, 50, 100, 150, 300)) { val key = mode + "-" + delay; rows.add(mode + " | " + delay + "ms | " + (clean[key] ?: 0) + "/5 | " + (total[key] ?: 0) + "ms") }
                rows.add("C | tanpa jeda | " + (clean["C-0"] ?: 0) + "/5 | " + (total["C-0"] ?: 0) + "ms")
                val chosen = if ((clean["C-0"] ?: 0) == 5) "C" else if ((0..4).any { (clean["B-" + it] ?: 0) == 5 }) "B" else if ((0..4).any { (clean["A-" + it] ?: 0) == 5 }) "A" else "Tidak ada mode lolos 5/5"
                rows.add("Pilihan berdasarkan aturan: " + chosen)
                comparisonTextView?.text = rows.joinToString("\n")
                comparisonRunning = false
                return
            }
            val trial = trials[index++]
            val key = if (trial.mode == "C") "C-0" else trial.mode + "-" + trial.delay
            val start = System.currentTimeMillis()
            val params = view.layoutParams as? WindowManager.LayoutParams
            val oldAlpha = view.alpha; val oldEnabled = view.isEnabled; val oldFlags = params?.flags
            var removed = false
            when (trial.mode) {
                "A" -> if (params != null) try { wm.removeView(view); removed = true } catch (_: Exception) {}
                "B" -> if (params != null) { view.alpha = 0f; view.isEnabled = false; params.flags = params.flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE; try { wm.updateViewLayout(view, params) } catch (_: Exception) {} }
            }
            handler.postDelayed({
                service.captureDisplay { bitmap, failure ->
                    val passed = bitmap != null && !bitmap.isRecycled && !containsPanelHeaderPixels(bitmap)
                    if (passed) clean[key] = (clean[key] ?: 0) + 1
                    when (trial.mode) {
                        "A" -> if (removed && params != null) try { wm.addView(view, params) } catch (_: Exception) {}
                        "B" -> if (params != null) { view.alpha = oldAlpha; view.isEnabled = oldEnabled; params.flags = oldFlags ?: params.flags; try { wm.updateViewLayout(view, params) } catch (_: Exception) {} }
                    }
                    total[key] = (total[key] ?: 0L) + (System.currentTimeMillis() - start)
                    if (trial.attempt == 1 && bitmap != null && !bitmap.isRecycled && comparisonThumbnail?.drawable == null) { val h = (160f * bitmap.height / bitmap.width).toInt().coerceAtLeast(1); comparisonThumbnail?.setImageBitmap(Bitmap.createScaledBitmap(bitmap, 160, h, true)); comparisonThumbnail?.visibility = View.VISIBLE }
                    if (failure != null) Log.w("BotStockityCaptureTest", key + " : " + failure)
                    bitmap?.recycle()
                    handler.postDelayed({ next() }, 1100L)
                }
            }, trial.delay.toLong())
        }
        next()
    }
    private fun containsPanelHeaderPixels(bitmap: Bitmap): Boolean {
        val right = (bitmap.width * 0.48f).toInt().coerceAtLeast(1); val top = (bitmap.height * 0.025f).toInt(); val bottom = (bitmap.height * 0.16f).toInt().coerceAtLeast(top + 1)
        var count = 0; val sx = (right / 160).coerceAtLeast(1); val sy = ((bottom - top) / 80).coerceAtLeast(1); var y = top
        while (y < bottom) { var x = 0; while (x < right) { val p = bitmap.getPixel(x, y); if (Color.green(p) > 145 && Color.blue(p) > 145 && Color.green(p) > Color.red(p) * 1.25) count++; x += sx }; y += sy }
        return count >= 3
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
        timingTextView?.text = "$buyTime / $expiryTime"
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
        parent.addView(view, LinearLayout.LayoutParams(-1, 0, weight).apply {
            bottomMargin = dp(5)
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
        layoutParams = LinearLayout.LayoutParams(-1, 0, 1f).apply {
            bottomMargin = dp(5)
        }
    }

    private fun addFactor(parent: LinearLayout, name: String, value: String) {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(text(name, 12, Color.WHITE), LinearLayout.LayoutParams(0, -2, 1f))
            addView(text(value, 11, MUTED).apply { gravity = Gravity.END })
        }
        parent.addView(row)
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
