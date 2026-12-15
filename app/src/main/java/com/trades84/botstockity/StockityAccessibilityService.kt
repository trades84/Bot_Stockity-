package com.trades84.botstockity

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Rect
import android.hardware.HardwareBuffer
import android.view.Display
import android.os.Handler
import android.os.Looper
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import java.util.ArrayDeque

class StockityAccessibilityService : AccessibilityService() {
    private val handler = Handler(Looper.getMainLooper())
    @Volatile private var lastSuccessfulReadAt = 0L
    @Volatile private var reading = false
    private var lastEventReadAt = 0L
    private var lastStatus: String? = null
    private var lastMarket: String? = null
    private var lastMarketPackage: String? = null
    private var lastBuyTime = "tidak terbaca"
    private var lastExpiryTime = "tidak terbaca"
    private var lastPriceText = ""
    private var lastPriceReason = "harga sumbu kanan belum terbaca"
    private var lastChartBounds: IntArray? = null

    private val recheckReceiver = object : android.content.BroadcastReceiver() {
        override fun onReceive(context: android.content.Context?, intent: Intent?) {
            if (intent?.action != ACTION_RECHECK) return
            android.util.Log.i("BotStockityAccessibility", "Recheck requested by dashboard")
            restartPolling()
        }
    }

    private var recheckReceiverRegistered = false

    private val poll = object : Runnable {
        override fun run() {
            if (instance !== this@StockityAccessibilityService) return
            readWindow()
            handler.postDelayed(this, POLL_INTERVAL_MS)
        }
    }

    private fun restartPolling() {
        handler.removeCallbacks(poll)
        if (instance === this) {
            handler.post(poll)
        } else {
            android.util.Log.w("BotStockityAccessibility", "Recheck received before service connection")
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        android.util.Log.i("BotStockityAccessibility", "Accessibility service connected")
        status("Layanan pembaca aktif")
        if (!recheckReceiverRegistered) {
            val filter = android.content.IntentFilter(ACTION_RECHECK)
            if (android.os.Build.VERSION.SDK_INT >= 33) {
                registerReceiver(recheckReceiver, filter, RECEIVER_NOT_EXPORTED)
            } else {
                @Suppress("DEPRECATION")
                registerReceiver(recheckReceiver, filter)
            }
            recheckReceiverRegistered = true
        }
        restartPolling()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // Batasi event beruntun; polling tetap menjadi mekanisme pembaruan cadangan.
        val now = android.os.SystemClock.elapsedRealtime()
        if (now - lastEventReadAt < 250L) return
        lastEventReadAt = now
        readWindow()
    }

    override fun onInterrupt() {
        android.util.Log.w("BotStockityAccessibility", "Accessibility service interrupted; restarting reader polling")
        status("Layanan pembaca memulihkan koneksi")
        handler.postDelayed({ restartPolling() }, 500L)
    }

    override fun onDestroy() {
        android.util.Log.w("BotStockityAccessibility", "Accessibility service destroyed")
        handler.removeCallbacks(poll)
        if (recheckReceiverRegistered) {
            try { unregisterReceiver(recheckReceiver) } catch (_: Exception) {}
            recheckReceiverRegistered = false
        }
        if (instance === this) instance = null
        super.onDestroy()
    }

    private fun readWindow() {
        if (reading) return
        reading = true
        try {
            readWindowSafely()
        } catch (t: Throwable) {
            android.util.Log.e("BotStockityAccessibility", "Market reader caught fatal read error", t)
            status("Pembaca mengalami gangguan: ${t.javaClass.simpleName}")
        } finally {
            reading = false
        }
    }

    private fun readWindowSafely() {
        var root: AccessibilityNodeInfo? = rootInActiveWindow
        val expectedMarketPackage = lastMarketPackage
        val activePackage = root?.packageName?.toString()
        // Overlay/dialog Bot Stockity dapat menjadi rootInActiveWindow. Dalam kondisi itu,
        // cari jendela Stockity yang sudah dikenal di seluruh interactive windows,
        // bukan hanya window.isActive (jendela Stockity berada di belakang overlay).
        val mustFindMarketWindow = activePackage == packageName ||
            (expectedMarketPackage != null && activePackage != expectedMarketPackage)
        if (mustFindMarketWindow) {
            recycleNode(root)
            root = null
            try {
                for (window in windows) {
                    var candidate: AccessibilityNodeInfo? = null
                    try {
                        candidate = window.root
                        val candidatePackage = candidate?.packageName?.toString()
                        val matchesKnownMarket = expectedMarketPackage != null &&
                            candidatePackage == expectedMarketPackage
                        val firstExternalActiveWindow = expectedMarketPackage == null &&
                            window.isActive && candidatePackage != null &&
                            candidatePackage != packageName
                        if (candidate != null && (matchesKnownMarket || firstExternalActiveWindow)) {
                            root = candidate
                            candidate = null
                            break
                        }
                    } finally {
                        recycleNode(candidate)
                    }
                }
            } catch (t: Throwable) {
                android.util.Log.w("BotStockityAccessibility", "Unable to inspect Stockity window behind overlay", t)
            }
        }

        if (root == null) {
            if (lastMarketPackage != null) setInactive("Stockity tidak aktif")
            else status("Menunggu Stockity dibuka")
            return
        }

        try {
            val pkg = root.packageName?.toString().orEmpty()
            if (pkg == packageName) {
                if (lastMarketPackage != null) setInactive("Stockity tidak aktif")
                return
            }
            val knownMarketPackage = lastMarketPackage
            if (knownMarketPackage != null && pkg != knownMarketPackage) {
                setInactive("Stockity tidak aktif")
                return
            }

            lastChartBounds = findChartVerticalBounds(root)
            val priceReading = extractRightAxisPrice(root)
            val lines = collectSafely(root)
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
            lastPriceText = priceReading.first ?: ""
            lastPriceReason = priceReading.second
            status("Market terbaca")
            lastSuccessfulReadAt = android.os.SystemClock.elapsedRealtime()
            lastMarket = parsed.market + "|" + parsed.payout + "|" + lastBuyTime + "|" + lastExpiryTime
            sendBroadcast(Intent(ACTION_MARKET).setPackage(packageName)
                .putExtra("market", parsed.market)
                .putExtra("payout", parsed.payout)
                .putExtra("buy_time", lastBuyTime)
                .putExtra("expiry_time", lastExpiryTime)
                .putExtra("price_text", lastPriceText)
                .putExtra("price_reason", lastPriceReason)
                .putExtra("price_read_at", android.os.SystemClock.elapsedRealtime())
                .putExtra("read_at", lastSuccessfulReadAt)
                .putExtra("chart_top_screen", lastChartBounds?.get(0) ?: -1)
                .putExtra("chart_bottom_screen", lastChartBounds?.get(1) ?: -1)
                .putExtra("screen_width", resources.displayMetrics.widthPixels)
                .putExtra("screen_height", resources.displayMetrics.heightPixels))
        } finally {
            recycleNode(root)
        }
    }


    // Batas vertikal chart dibaca dari node timer di atas dan label waktu sumbu X di bawah.
    // Nilai dikirim dalam koordinat layar; OverlayService menskalakannya ke bitmap SCAN.
    private fun findChartVerticalBounds(root: AccessibilityNodeInfo): IntArray? {
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.add(AccessibilityNodeInfo.obtain(root))
        var timerBottom = -1
        val axisCandidates = mutableListOf<Int>()
        var visited = 0
        val axisPattern = Regex("\\d{1,2}[:.]\\d{2}")
        while (queue.isNotEmpty() && visited < 2500) {
            val node = queue.removeFirst()
            visited++
            try {
                val label = sequenceOf(node.text?.toString(), node.contentDescription?.toString())
                    .filterNotNull().joinToString(" ").trim()
                if (label.isNotEmpty()) {
                    val rect = Rect()
                    node.getBoundsInScreen(rect)
                    if (label.contains("Waktu untuk membeli", true) ||
                        label.contains("Hingga kedaluwarsa", true)) {
                        if (rect.bottom > 0) timerBottom = maxOf(timerBottom, rect.bottom)
                    }
                    if (axisPattern.matches(label) && rect.top > 0) axisCandidates.add(rect.top)
                }
                for (i in 0 until node.childCount.coerceIn(0, 2500)) {
                    try { node.getChild(i)?.let(queue::addLast) } catch (_: Throwable) {}
                }
            } finally { recycleNode(node) }
        }
        while (queue.isNotEmpty()) recycleNode(queue.removeFirst())
        val axisTop = axisCandidates.filter { it > timerBottom }.minOrNull() ?: Int.MAX_VALUE
        return if (timerBottom > 0 && axisTop != Int.MAX_VALUE)
            intArrayOf(timerBottom, axisTop) else null
    }

    // Iteratif dan dibatasi agar hierarki aksesibilitas yang sangat dalam/besar
    // tidak menyebabkan StackOverflowError atau membebani proses layanan.
    private fun collectSafely(root: AccessibilityNodeInfo): List<String> {
        val result = mutableListOf<String>()
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.add(root)
        var visited = 0
        while (queue.isNotEmpty() && visited < 2500) {
            val node = queue.removeFirst()
            visited++
            try {
                node.text?.toString()?.trim()?.takeIf { it.isNotBlank() }?.let(result::add)
                node.contentDescription?.toString()?.trim()?.takeIf { it.isNotBlank() }?.let(result::add)
                val count = node.childCount.coerceIn(0, 2500)
                for (i in 0 until count) {
                    try {
                        node.getChild(i)?.let(queue::addLast)
                    } catch (t: Throwable) {
                        android.util.Log.w("BotStockityAccessibility", "Skipping inaccessible child node", t)
                    }
                }
            } catch (t: Throwable) {
                android.util.Log.w("BotStockityAccessibility", "Skipping invalid accessibility node", t)
            } finally {
                recycleNode(node)
            }
        }
        while (queue.isNotEmpty()) recycleNode(queue.removeFirst())
        if (visited >= 2500) android.util.Log.w("BotStockityAccessibility", "Accessibility tree truncated at 2500 nodes")
        return result
    }

    private fun recycleNode(node: AccessibilityNodeInfo?) {
        try { node?.recycle() } catch (_: Throwable) {}
    }

    fun timingAtScan(): Pair<String, String> {
        readWindow()
        return lastBuyTime to lastExpiryTime
    }

    fun captureDisplay(targetPackage: String? = null, onScreenshotReady: (Long) -> Unit, callback: (Bitmap?, String?, Long) -> Unit) {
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
                val expectedPackage = targetPackage?.takeIf { it.isNotBlank() } ?: lastMarketPackage
                if (expectedPackage.isNullOrBlank()) {
                    callback(null, "Jendela Stockity belum teridentifikasi; buka Stockity lalu tunggu MARKET terbaca", android.os.SystemClock.elapsedRealtime() - invocationAt)
                    return
                }
                var targetWindowId: Int? = null
                for (window in windows) {
                    if (window.type != android.view.accessibility.AccessibilityWindowInfo.TYPE_APPLICATION) continue
                    var windowRoot: AccessibilityNodeInfo? = null
                    try {
                        windowRoot = window.root
                        if (windowRoot?.packageName?.toString() == expectedPackage) {
                            targetWindowId = window.id
                            break
                        }
                    } finally {
                        recycleNode(windowRoot)
                    }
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


    // Harga hanya diambil dari node teks pada sisi kanan chart. Jika ada beberapa
    // tick harga dan tidak ada node yang menandai harga saat ini, hasil dianggap ambigu.
    private fun extractRightAxisPrice(root: AccessibilityNodeInfo): Pair<String?, String> {
        val width = resources.displayMetrics.widthPixels
        if (width <= 0) return null to "lebar layar tidak tersedia"
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.add(AccessibilityNodeInfo.obtain(root))
        val candidates = mutableListOf<Pair<String, Boolean>>()
        val number = Regex("^[\\$€£]?\\s*-?\\d[\\d,.]*$")
        val labelled = Regex("(?i)(?:current\\s*price|harga\\s*saat\\s*ini|price|harga)\\s*[:=]?\\s*([0-9][0-9,.]*)")
        var visited = 0
        while (queue.isNotEmpty() && visited < 2500) {
            val node = queue.removeFirst()
            visited++
            try {
                val textValue = node.text?.toString()?.trim().orEmpty()
                val descValue = node.contentDescription?.toString()?.trim().orEmpty()
                val label = if (textValue.isNotBlank()) textValue else descValue
                val rect = Rect()
                node.getBoundsInScreen(rect)
                if (rect.left >= (width * 0.68f).toInt() && label.isNotBlank()) {
                    val marked = labelled.find(label)
                    val raw = marked?.groupValues?.getOrNull(1) ?: label
                    if (number.matches(raw.trim())) {
                        val viewId = node.viewIdResourceName.orEmpty()
                        candidates += raw.trim() to (marked != null || viewId.contains("price", true) || viewId.contains("harga", true))
                    }
                }
                for (i in 0 until node.childCount.coerceIn(0, 2500)) {
                    try { node.getChild(i)?.let(queue::addLast) } catch (_: Throwable) {}
                }
            } catch (_: Throwable) {
                // Node individual yang tidak dapat dibaca dilewati; tidak menebak nilai.
            } finally { recycleNode(node) }
        }
        while (queue.isNotEmpty()) recycleNode(queue.removeFirst())
        val marked = candidates.filter { it.second }.map { it.first }.distinct()
        if (marked.size == 1) return marked.first() to "node harga bertanda current price/price"
        if (marked.size > 1) return null to "lebih dari satu node harga bertanda ditemukan"
        val distinct = candidates.map { it.first }.distinct()
        return when (distinct.size) {
            0 -> null to "node angka harga pada sisi kanan chart tidak ditemukan"
            1 -> distinct.first() to "satu node angka ditemukan pada sisi kanan chart"
            else -> null to "harga sumbu kanan ambigu: \${distinct.size} label angka ditemukan tanpa penanda harga saat ini"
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
        const val ACTION_RECHECK = "com.trades84.botstockity.RECHECK_ACCESSIBILITY"
        private const val POLL_INTERVAL_MS = 2000L
    }
}
