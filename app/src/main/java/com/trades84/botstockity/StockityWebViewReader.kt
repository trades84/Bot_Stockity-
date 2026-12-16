package com.trades84.botstockity

import android.content.Context
import android.content.Intent
import android.webkit.JavascriptInterface
import android.webkit.WebView
import org.json.JSONObject

/**
 * Separate DOM reader for the in-app Stockity WebView.
 * It forwards only verified market metadata through the existing market broadcast.
 * The external AccessibilityService reader is intentionally untouched.
 */
object InternalMarketActions {
    const val ACTION_MARKET = "com.trades84.botstockity.INTERNAL_MARKET"
    const val ACTION_STATUS = "com.trades84.botstockity.INTERNAL_STATUS"
}

class StockityWebViewReader(private val context: Context) {
    private val bridge = Bridge()

    fun attach(webView: WebView) {
        webView.addJavascriptInterface(bridge, "BotStockityMarketBridge")
    }

    fun read(webView: WebView) {
        val script = """
            (function() {
              try {
                // Hide only the referral notice shown on Stockity's registration page.
                // The page's registration controls and underlying referral/account data remain untouched.
                var referralPhrase = 'Anda mendaftar melalui tautan rujukan';
                var learnMorePhrase = 'Pelajari lebih lanjut';
                if (document.body && document.body.innerText &&
                    document.body.innerText.indexOf(referralPhrase) !== -1) {
                  var nodes = document.querySelectorAll('body *');
                  for (var i = 0; i < nodes.length; i++) {
                    var node = nodes[i];
                    var nodeText = (node.innerText || '').trim();
                    if (!nodeText || nodeText.length > 320 ||
                        nodeText.indexOf(referralPhrase) === -1) continue;

                    var target = node;
                    for (var depth = 0; depth < 6 && target && target !== document.body; depth++) {
                      var targetText = (target.innerText || '').trim();
                      if (targetText.indexOf(referralPhrase) !== -1 &&
                          targetText.indexOf(learnMorePhrase) !== -1 &&
                          targetText.length <= 320) {
                        target.style.setProperty('display', 'none', 'important');
                        target.setAttribute('aria-hidden', 'true');
                        target.setAttribute('data-botstockity-referral-hidden', 'true');
                        break;
                      }
                      target = target.parentElement;
                    }
                  }
                }

                var text = (document.body && document.body.innerText) ? document.body.innerText : '';
                if (!text) return;
                var lines = text.replace(/\\r/g, '').split(/\\n+/).map(function(x){return x.trim();}).filter(Boolean);
                var payload = {
                  lines: lines,
                  url: String(location.href || ''),
                  title: String(document.title || '')
                };
                window.BotStockityMarketBridge.onMarketText(JSON.stringify(payload));
              } catch (e) {}
            })();
        """.trimIndent()
        webView.evaluateJavascript(script, null)
    }

    private inner class Bridge {
        @JavascriptInterface
        fun onMarketText(raw: String?) {
            if (raw.isNullOrBlank()) return
            try {
                val payload = JSONObject(raw)
                val array = payload.optJSONArray("lines") ?: return
                val lines = (0 until array.length()).mapNotNull { i ->
                    array.optString(i).takeIf { it.isNotBlank() }
                }
                val parsed = MarketParser.parse(lines) ?: return
                val buyTime = extractClock(lines, "Waktu untuk membeli")
                val expiryTime = extractClock(lines, "Hingga kedaluwarsa")
                val intent = Intent(InternalMarketActions.ACTION_MARKET)
                    .setPackage(context.packageName)
                    .putExtra("market", parsed.market)
                    .putExtra("payout", parsed.payout)
                    .putExtra("buy_time", buyTime)
                    .putExtra("expiry_time", expiryTime)
                    .putExtra("price_text", "")
                    .putExtra("price_reason", "harga chart WebView belum tersedia dari teks halaman")
                    .putExtra("price_read_at", android.os.SystemClock.elapsedRealtime())
                    .putExtra("read_at", android.os.SystemClock.elapsedRealtime())
                    .putExtra("chart_top_screen", -1)
                    .putExtra("chart_bottom_screen", -1)
                    .putExtra("screen_width", 0)
                    .putExtra("screen_height", 0)
                    .putExtra("source", "internal_webview")
                context.sendBroadcast(intent)
            } catch (_: Exception) {
                // Invalid or incomplete DOM snapshots are ignored; no stale/guessed data is sent.
            }
        }
    }

    private fun extractClock(lines: List<String>, label: String): String {
        val index = lines.indexOfFirst { it.contains(label, ignoreCase = true) }
        if (index < 0) return "tidak terbaca"
        val candidates = listOfNotNull(lines.getOrNull(index), lines.getOrNull(index + 1))
        val regex = Regex("\\b\\d{1,2}:\\d{2}\\b")
        return candidates.firstNotNullOfOrNull { regex.find(it)?.value } ?: "tidak terbaca"
    }
}
