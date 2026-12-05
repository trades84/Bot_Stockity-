package com.trades84.botstockity

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo

class StockityAccessibilityService : AccessibilityService() {
    private val handler = Handler(Looper.getMainLooper())
    private var lastStatus: String? = null
    private var lastMarket: String? = null
    private var lastMarketPackage: String? = null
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
        val root = rootInActiveWindow
        if (root == null) { status("Jendela aktif tidak menyediakan node teks"); return }
        val pkg = root.packageName?.toString().orEmpty()
        // Abaikan jendela aplikasi sendiri agar teks overlay tidak dianggap sebagai market.
        if (pkg == packageName) { root.recycle(); return }

        // Setelah market pernah terbaca, perubahan ke aplikasi lain berarti Stockity
        // tidak sedang berada di depan. Jangan biarkan data market lama tampak aktif.
        val knownMarketPackage = lastMarketPackage
        if (knownMarketPackage != null && pkg != knownMarketPackage) {
            root.recycle()
            status("Stockity tidak aktif — sedang membuka aplikasi lain")
            return
        }
        val lines = mutableListOf<String>()
        collect(root, lines)
        root.recycle()
        if (lines.isEmpty()) {
            status("Menunggu teks market pada aplikasi aktif")
            return
        }
        val parsed = MarketParser.parse(lines)
        if (parsed == null) {
            status("Memindai teks market...")
            return
        }
        lastMarketPackage = pkg
        status("Market terbaca")
        val fingerprint = parsed.market + "|" + parsed.payout
        if (fingerprint != lastMarket) {
            lastMarket = fingerprint
            sendBroadcast(Intent(ACTION_MARKET).setPackage(packageName)
                .putExtra("market", parsed.market).putExtra("payout", parsed.payout))
        }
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
