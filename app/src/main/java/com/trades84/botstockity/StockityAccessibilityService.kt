package com.trades84.botstockity

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo

class StockityAccessibilityService : AccessibilityService() {
    override fun onServiceConnected() {
        instance = this
        status("Layanan pembaca aktif")
    }
    override fun onAccessibilityEvent(event: AccessibilityEvent?) { readWindow() }
    override fun onInterrupt() { status("Layanan pembaca terhenti") }
    override fun onDestroy() {
        if (instance === this) instance = null
        super.onDestroy()
    }

    private fun readWindow() {
        val root = rootInActiveWindow
        if (root == null) { status("Jendela aktif tidak menyediakan node teks"); return }
        val pkg = root.packageName?.toString().orEmpty()
        val lines = mutableListOf<String>()
        collect(root, lines)
        root.recycle()
        val likelyStockity = pkg.contains("stockity", true) || lines.any { it.contains("Stockity", true) }
        if (!likelyStockity) {
            status("Jendela aktif bukan Stockity (package: " + pkg.ifBlank { "tidak diketahui" } + ")")
            return
        }
        if (lines.isEmpty()) { status("Jumlah text node 0 (package: " + pkg + ")"); return }
        val parsed = MarketParser.parse(lines)
        if (parsed == null) {
            status("Teks market tidak cocok pola. Terbaca: " + lines.take(5).joinToString(" | ").take(350))
            return
        }
        sendBroadcast(Intent(ACTION_MARKET).setPackage(packageName)
            .putExtra("market", parsed.market).putExtra("payout", parsed.payout))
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
        sendBroadcast(Intent(ACTION_STATUS).setPackage(packageName).putExtra("status", message))
    }

    companion object {
        @Volatile var instance: StockityAccessibilityService? = null
            private set
        const val ACTION_MARKET = "com.trades84.botstockity.MARKET"
        const val ACTION_STATUS = "com.trades84.botstockity.STATUS"
    }
}
