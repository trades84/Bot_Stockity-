package com.trades84.botstockity

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.graphics.Bitmap
import android.hardware.HardwareBuffer
import android.view.Display
import android.os.Handler
import android.os.Looper
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo

class StockityAccessibilityService : AccessibilityService() {
    private val handler = Handler(Looper.getMainLooper())
    @Volatile private var lastSuccessfulReadAt = 0L
    private var lastStatus: String? = null
    private var lastMarket: String? = null
    private var lastMarketPackage: String? = null
    private var lastBuyTime = "tidak terbaca"
    private var lastExpiryTime = "tidak terbaca"
    private val poll = object : Runnable {
        override fun run() {
            readWindow()
            handler.postDelayed(this, 1500L)
        }
    }

    override fun onServiceConnected() {
        instance = this
        status("Layanan pembaca aktif")
        handler.post(poll)
    }
    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // Event membantu respons cepat; polling ringan 1,5 detik menjaga pembaruan market.
        readWindow()
    }
    override fun onInterrupt() { status("Layanan pembaca terhenti") }
    override fun onDestroy() {
        handler.removeCallbacks(poll)
        if (instance === this) instance = null
        super.onDestroy()
    }

    private fun readWindow() {
        try {
            readWindowSafely()
        } catch (e: Exception) {
            android.util.Log.e("BotStockityAccessibility", "Market reader failed; keeping service alive", e)
            status("Pembaca mengalami gangguan: ${e.javaClass.simpleName}")
        }
    }

    private fun readWindowSafely() {
        // Overlay aplikasi sendiri bisa menjadi active window. Cari jendela aplikasi
        // di belakangnya agar status foreground tidak salah dianggap aktif.
        var root: AccessibilityNodeInfo? = rootInActiveWindow
        if (root?.packageName?.toString() == packageName) {
            root?.recycle()
            root = windows.firstOrNull { window ->
                window.isActive && window.root?.packageName?.toString() != packageName
            }?.root
        }
        if (root == null) {
            if (lastMarketPackage != null) setInactive("Stockity tidak aktif")
            else status("Menunggu Stockity dibuka")
            return
        }

        val pkg = root.packageName?.toString().orEmpty()
        if (pkg == packageName) {
            root.recycle()
            if (lastMarketPackage != null) setInactive("Stockity tidak aktif")
            return
        }
        val knownMarketPackage = lastMarketPackage
        if (knownMarketPackage != null && pkg != knownMarketPackage) {
            root.recycle()
            setInactive("Stockity tidak aktif")
            return
        }

        val lines = mutableListOf<String>()
        collect(root, lines)
        root.recycle()
        if (lines.isEmpty()) {
            if (knownMarketPackage != null) setInactive("Stockity tidak aktif — teks layar tidak tersedia")
            else status("Jendela aktif tidak menyediakan teks")
            return
        }
        val parsed = MarketParser.parse(lines)
        if (parsed == null) {
            if (knownMarketPackage != null) setInactive("Market/payout tidak ditemukan pada layar Stockity")
            else status("Market/payout belum ditemukan pada layar aktif")
            return
        }

        lastMarketPackage = pkg
        lastBuyTime = extractClock(lines, "Waktu untuk membeli")
        lastExpiryTime = extractClock(lines, "Hingga kedaluwarsa")
        status("Market terbaca")
        lastSuccessfulReadAt = android.os.SystemClock.elapsedRealtime()
        val fingerprint = parsed.market + "|" + parsed.payout + "|" + lastBuyTime + "|" + lastExpiryTime
        lastMarket = fingerprint
        // Broadcast tiap pembacaan sukses agar UI dapat menghitung umur data secara akurat.
        sendBroadcast(Intent(ACTION_MARKET).setPackage(packageName)
            .putExtra("market", parsed.market)
            .putExtra("payout", parsed.payout)
            .putExtra("buy_time", lastBuyTime)
            .putExtra("expiry_time", lastExpiryTime)
            .putExtra("read_at", lastSuccessfulReadAt))
    }


    fun timingAtScan(): Pair<String, String> {
        readWindow()
        return lastBuyTime to lastExpiryTime
    }

    fun captureDisplay(onScreenshotReady: (Long) -> Unit, callback: (Bitmap?, String?, Long) -> Unit) {
        val invocationAt = android.os.SystemClock.elapsedRealtime()
        if (android.os.Build.VERSION.SDK_INT < 30) {
            callback(null, "API screenshot tidak didukung (perlu Android 11+)", android.os.SystemClock.elapsedRealtime() - invocationAt)
            return
        }
        try {
            takeScreenshot(Display.DEFAULT_DISPLAY, mainExecutor, object : TakeScreenshotCallback {
                override fun onSuccess(screenshot: ScreenshotResult) {
                    val screenshotCallMs = android.os.SystemClock.elapsedRealtime() - invocationAt
                    handler.post { onScreenshotReady(screenshotCallMs) }
                    var hardware: HardwareBuffer? = null
                    try {
                        hardware = screenshot.hardwareBuffer
                        val wrapped = Bitmap.wrapHardwareBuffer(hardware, screenshot.colorSpace)
                        if (wrapped == null) {
                            callback(null, "Bitmap kosong dari layanan screenshot", android.os.SystemClock.elapsedRealtime() - invocationAt)
                            return
                        }
                        // Salin bitmap di worker agar callback screenshot/main thread tidak tertahan proses piksel.
                        val bufferForCopy = hardware
                        hardware = null
                        Thread({
                            try {
                                val copy = wrapped.copy(Bitmap.Config.ARGB_8888, false)
                                handler.post { callback(copy, if (copy == null) "Gagal menyalin bitmap tangkapan" else null, android.os.SystemClock.elapsedRealtime() - invocationAt) }
                            } catch (e: Exception) {
                                handler.post { callback(null, "Gagal mengolah bitmap: ${e.message ?: e.javaClass.simpleName}", android.os.SystemClock.elapsedRealtime() - invocationAt) }
                            } finally {
                                bufferForCopy?.close()
                            }
                        }, "ScreenshotBitmapCopy").start()
                    } catch (_: Exception) {
                        callback(null, "Gagal mengolah bitmap tangkapan", android.os.SystemClock.elapsedRealtime() - invocationAt)
                    } finally {
                        hardware?.close()
                    }
                }
                override fun onFailure(errorCode: Int) {
                    val reason = when (errorCode) {
                        ERROR_TAKE_SCREENSHOT_INTERNAL_ERROR -> "kode $errorCode: layanan screenshot mengalami kesalahan internal"
                        ERROR_TAKE_SCREENSHOT_NO_ACCESSIBILITY_ACCESS -> "kode $errorCode: izin layanan aksesibilitas belum tersedia"
                        ERROR_TAKE_SCREENSHOT_INTERVAL_TIME_SHORT -> "kode $errorCode: jeda antar tangkapan terlalu singkat"
                        ERROR_TAKE_SCREENSHOT_INVALID_DISPLAY -> "kode $errorCode: layar perangkat tidak tersedia"
                        ERROR_TAKE_SCREENSHOT_SECURE_WINDOW -> "kode $errorCode: layar Stockity menolak tangkapan (secure window)"
                        else -> "kode $errorCode: screenshot gagal (kode tidak dikenal)"
                    }
                    callback(null, reason, android.os.SystemClock.elapsedRealtime() - invocationAt)
                }
            })
        } catch (_: SecurityException) {
            callback(null, "Izin layanan aksesibilitas belum diberikan", android.os.SystemClock.elapsedRealtime() - invocationAt)
        } catch (_: Exception) {
            callback(null, "API screenshot tidak tersedia pada perangkat ini", android.os.SystemClock.elapsedRealtime() - invocationAt)
        }
    }

    private fun extractClock(lines: List<String>, label: String): String {
        val clock = Regex("\\b\\d{2}:\\d{2}\\b")
        val index = lines.indexOfFirst { it.contains(label, ignoreCase = true) }
        if (index < 0) return "tidak terbaca"
        for (i in index..minOf(index + 2, lines.lastIndex)) {
            clock.find(lines[i])?.value?.let { return it }
        }
        return "tidak terbaca"
    }

    private fun setInactive(reason: String) {
        status(reason)
        sendBroadcast(Intent(ACTION_STATUS).setPackage(packageName)
            .putExtra("status", reason).putExtra("inactive", true))
    }

    private fun collect(node: AccessibilityNodeInfo, out: MutableList<String>) {
        node.text?.toString()?.trim()?.takeIf { it.isNotBlank() }?.let(out::add)
        node.contentDescription?.toString()?.trim()?.takeIf { it.isNotBlank() }?.let(out::add)
        for (i in 0 until node.childCount) {
            val child = node.getChild(i) ?: continue
            collect(child, out)
            child.recycle()
        }
    }

    private fun status(message: String) {
        if (message == lastStatus) return
        lastStatus = message
        sendBroadcast(Intent(ACTION_STATUS).setPackage(packageName).putExtra("status", message))
    }

    companion object {
        @Volatile var instance: StockityAccessibilityService? = null
            private set
        const val ACTION_MARKET = "com.trades84.botstockity.MARKET"
        const val ACTION_STATUS = "com.trades84.botstockity.STATUS"
    }
}
