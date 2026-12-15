package com.trades84.botstockity

import android.accessibilityservice.AccessibilityService
import android.graphics.Bitmap
import android.hardware.HardwareBuffer
import android.view.Display
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import android.content.Intent
import java.util.ArrayDeque
import android.accessibilityservice.AccessibilityService.TakeScreenshotCallback
import android.accessibilityservice.AccessibilityService.ScreenshotResult
import android.os.Handler
import android.os.Looper

/**
 * Dedicated screenshot channel for the internal WebView panel.
 * Kept separate from the external Stockity market reader service.
 */
class InternalScreenshotAccessibilityService : AccessibilityService() {
    private val handler = Handler(Looper.getMainLooper())
    @Volatile private var lastMarketPackage: String? = null
    @Volatile private var lastMarketWindowId: Int? = null
    @Volatile private var lastReadAt = 0L
    @Volatile private var reading = false
    private val pollReader = object : Runnable {
        override fun run() {
            if (instance !== this@InternalScreenshotAccessibilityService) return
            readExternalMarket()
            handler.postDelayed(this, 1200L)
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        android.util.Log.i("BotStockityInternalCapture", "Internal screenshot service connected")
        handler.removeCallbacks(pollReader)
        handler.post(pollReader)
        publishStatus("Menunggu pembacaan Stockity")
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val now = android.os.SystemClock.elapsedRealtime()
        if (now - lastReadAt < 250L) return
        lastReadAt = now
        handler.removeCallbacks(pollReader)
        handler.post(pollReader)
    }

    override fun onInterrupt() {
        publishStatus("Layanan screenshot internal terhenti")
    }

    private fun readExternalMarket() {
        if (reading) return
        reading = true
        try {
            var found = false
            val activeWindows = windows.filter { it.type == AccessibilityWindowInfo.TYPE_APPLICATION && (it.isFocused || it.isActive) }
                .sortedByDescending { it.isFocused }
            for (window in activeWindows) {
                var root: AccessibilityNodeInfo? = null
                try {
                    root = window.root
                    val pkg = root?.packageName?.toString()
                    if (pkg.isNullOrBlank()) continue
                    val lines = collectText(root)
                    val parsed = MarketParser.parse(lines) ?: continue
                    val buy = extractClock(lines, "Waktu untuk membeli")
                    val expiry = extractClock(lines, "Hingga kedaluwarsa")
                    lastMarketPackage = pkg
                    lastMarketWindowId = window.id
                    found = true
                    val now = android.os.SystemClock.elapsedRealtime()
                    sendBroadcast(Intent(InternalMarketActions.ACTION_MARKET)
                        .setPackage(packageName)
                        .putExtra("market", parsed.market)
                        .putExtra("payout", parsed.payout)
                        .putExtra("buy_time", buy)
                        .putExtra("expiry_time", expiry)
                        .putExtra("price_text", "")
                        .putExtra("price_reason", "harga sumbu kanan belum tersedia dari teks aksesibilitas")
                        .putExtra("price_read_at", 0L)
                        .putExtra("read_at", now)
                        .putExtra("chart_top_screen", -1)
                        .putExtra("chart_bottom_screen", -1)
                        .putExtra("screen_width", resources.displayMetrics.widthPixels)
                        .putExtra("screen_height", resources.displayMetrics.heightPixels)
                        .putExtra("source", "internal_accessibility"))
                    publishStatus("Market terbaca")
                    break
                } catch (e: Exception) {
                    android.util.Log.w("BotStockityInternalCapture", "Gagal membaca jendela aplikasi", e)
                } finally {
                    recycleNode(root)
                }
            }
            if (!found) {
                if (lastMarketPackage != null) publishStatus("Market/payout belum ditemukan pada layar Stockity")
                else publishStatus("Menunggu pembacaan Stockity")
            }
        } catch (e: Exception) {
            android.util.Log.e("BotStockityInternalCapture", "Pembacaan market internal gagal", e)
            publishStatus("Pembaca internal gagal: ${e.javaClass.simpleName}")
        } finally {
            reading = false
        }
    }

    private fun collectText(root: AccessibilityNodeInfo): List<String> {
        val result = mutableListOf<String>()
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.add(AccessibilityNodeInfo.obtain(root))
        var visited = 0
        while (queue.isNotEmpty() && visited < 2500) {
            val node = queue.removeFirst()
            visited++
            try {
                if (node.isVisibleToUser) {
                    node.text?.toString()?.trim()?.takeIf { it.isNotBlank() }?.let(result::add)
                    node.contentDescription?.toString()?.trim()?.takeIf { it.isNotBlank() }?.let(result::add)
                }
                for (i in 0 until node.childCount.coerceIn(0, 2500)) {
                    try { node.getChild(i)?.let(queue::addLast) } catch (_: Throwable) {}
                }
            } finally {
                recycleNode(node)
            }
        }
        while (queue.isNotEmpty()) recycleNode(queue.removeFirst())
        return result
    }

    private fun extractClock(lines: List<String>, label: String): String {
        val index = lines.indexOfFirst { it.contains(label, ignoreCase = true) }
        if (index < 0) return "tidak terbaca"
        val clock = Regex("\\b\\d{1,2}:\\d{2}\\b")
        return (index..minOf(index + 2, lines.lastIndex))
            .firstNotNullOfOrNull { i -> clock.find(lines[i])?.value } ?: "tidak terbaca"
    }

    private fun publishStatus(message: String) {
        sendBroadcast(Intent(InternalMarketActions.ACTION_STATUS)
            .setPackage(packageName).putExtra("status", message))
    }

    override fun onDestroy() {
        handler.removeCallbacks(pollReader)
        if (instance === this) instance = null
        super.onDestroy()
    }

    fun captureDisplay(targetPackage: String, onScreenshotReady: (Long) -> Unit, callback: (Bitmap?, String?, Long) -> Unit) {
        val invocationAt = android.os.SystemClock.elapsedRealtime()
        if (android.os.Build.VERSION.SDK_INT < 30) {
            callback(null, "API screenshot tidak didukung (perlu Android 11+)", android.os.SystemClock.elapsedRealtime() - invocationAt)
            return
        }

        val screenshotCallback = object : TakeScreenshotCallback {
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
                } catch (e: Exception) {
                    callback(null, "Gagal mengolah bitmap tangkapan: ${e.message ?: e.javaClass.simpleName}", android.os.SystemClock.elapsedRealtime() - invocationAt)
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
                    ERROR_TAKE_SCREENSHOT_SECURE_WINDOW -> "kode $errorCode: jendela Stockity berisi konten aman dan tidak dapat ditangkap"
                    else -> "kode $errorCode: screenshot gagal (kode tidak dikenal)"
                }
                callback(null, reason, android.os.SystemClock.elapsedRealtime() - invocationAt)
            }
        }

        try {
            if (android.os.Build.VERSION.SDK_INT >= 34) {
                val expectedPackage = lastMarketPackage
                val preferredWindowId = lastMarketWindowId
                if (expectedPackage.isNullOrBlank() || preferredWindowId == null) {
                    callback(null, "Jendela Stockity belum teridentifikasi; buka Stockity lalu tunggu MARKET terbaca", android.os.SystemClock.elapsedRealtime() - invocationAt)
                    return
                }
                var targetWindowId: Int? = null
                for (window in windows) {
                    if (window.type != android.view.accessibility.AccessibilityWindowInfo.TYPE_APPLICATION) continue
                    if (window.id != preferredWindowId) continue
                    var windowRoot: AccessibilityNodeInfo? = null
                    try {
                        windowRoot = window.root
                        if (windowRoot?.packageName?.toString() == expectedPackage) targetWindowId = window.id
                    } finally {
                        recycleNode(windowRoot)
                    }
                    break
                }
                val id = targetWindowId
                if (id == null) {
                    callback(null, "Jendela aplikasi Stockity tidak ditemukan; pastikan Stockity sedang tampil di layar", android.os.SystemClock.elapsedRealtime() - invocationAt)
                    return
                }
                // Android 14+: ambil jendela Stockity langsung. Overlay tetap tampil,
                // tetapi tidak ikut masuk ke bitmap hasil tangkapan.
                takeScreenshotOfWindow(id, mainExecutor, screenshotCallback)
            } else {
                // Android 11–13: gunakan tangkapan display; pemanggil perlu menyembunyikan overlay sesaat.
                takeScreenshot(Display.DEFAULT_DISPLAY, mainExecutor, screenshotCallback)
            }
        } catch (e: SecurityException) {
            callback(null, "Izin layanan aksesibilitas belum diberikan: ${e.message ?: "SecurityException"}", android.os.SystemClock.elapsedRealtime() - invocationAt)
        } catch (e: Exception) {
            callback(null, "API screenshot tidak tersedia: ${e.message ?: e.javaClass.simpleName}", android.os.SystemClock.elapsedRealtime() - invocationAt)
        }
    }

    private fun recycleNode(node: AccessibilityNodeInfo?) {
        try { node?.recycle() } catch (_: Throwable) {}
    }

    companion object {
        @Volatile var instance: InternalScreenshotAccessibilityService? = null
            private set
    }
}
