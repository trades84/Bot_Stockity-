package com.trades84.botstockity

import android.content.Context
import android.content.Intent
import android.os.SystemClock
import android.util.Log
import android.webkit.WebView
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import org.json.JSONArray
import org.json.JSONObject

object InternalMarketActions {
    const val ACTION_MARKET = "com.trades84.botstockity.INTERNAL_MARKET"
    const val ACTION_STATUS = "com.trades84.botstockity.INTERNAL_STATUS"
}

/**
 * Pembaca khusus WebView internal. Tidak memakai JavascriptInterface:
 * evaluateJavascript mengembalikan JSON, lalu Kotlin memvalidasi market/payout.
 */
class StockityWebViewReader(context: Context) {
    private val appContext = context.applicationContext
    private val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)

    private var readInFlight = false
    private var ocrInFlight = false
    private var lastOcrAttemptAt = 0L
    private var lastLoggedSummary = ""
    private var lastChartLeft = -1f
    private var lastChartTop = -1f
    private var lastChartRight = -1f
    private var lastChartBottom = -1f

    fun read(webView: WebView) {
        if (readInFlight) return
        readInFlight = true
        webView.evaluateJavascript(DOM_READER_SCRIPT) { value ->
            readInFlight = false
            try {
                val decoded = JSONArray("[$value]").optString(0, "")
                if (decoded.isBlank() || decoded == "null") {
                    startOcrFallback("DOM tidak mengembalikan data teks", "")
                    return@evaluateJavascript
                }

                val payload = JSONObject(decoded)
                val preview = payload.optString("preview", "").take(200)
                val bodyText = payload.optString("bodyText", "")
                val chart = payload.optJSONObject("chart")
                if (chart != null) {
                    lastChartLeft = chart.optDouble("left", -1.0).toFloat()
                    lastChartTop = chart.optDouble("top", -1.0).toFloat()
                    lastChartRight = chart.optDouble("right", -1.0).toFloat()
                    lastChartBottom = chart.optDouble("bottom", -1.0).toFloat()
                }

                val market = payload.optString("market", "").trim()
                val payout = normalizePayout(payload.optString("payout", ""))
                if (market.isNotBlank() && payout != null) {
                    publishMarket(
                        market = market,
                        payout = payout,
                        buyTime = payload.optString("buyTime", "tidak terbaca"),
                        expiryTime = payload.optString("expiryTime", "tidak terbaca"),
                        source = "DOM",
                        preview = preview.ifBlank { "$market $payout" }
                    )
                } else {
                    startOcrFallback("DOM tidak menemukan pasangan market dan payout valid", preview.ifBlank { bodyText.take(200) })
                }
            } catch (error: Exception) {
                readInFlight = false
                startOcrFallback("Hasil DOM gagal diparse", error.message.orEmpty().take(200))
            }
        }
    }

    private fun startOcrFallback(reason: String, domPreview: String) {
        val now = SystemClock.elapsedRealtime()
        if (ocrInFlight || now - lastOcrAttemptAt < OCR_RETRY_INTERVAL_MS) {
            publishStatus("DOM gagal • OCR menunggu jeda", "gagal", domPreview.ifBlank { reason }.take(200))
            return
        }
        lastOcrAttemptAt = now
        ocrInFlight = true

        InternalWebViewCapture.request { frame, failure ->
            if (frame == null) {
                ocrInFlight = false
                publishStatus("DOM/OCR gagal: ${failure ?: reason}", "gagal", domPreview.take(200))
                return@request
            }

            val source = frame.bitmap
            val cropWidth = (source.width * CHIP_CROP_WIDTH_RATIO)
                .toInt().coerceIn(1, source.width)
            val cropHeight = (frame.webViewHeight * CHIP_CROP_HEIGHT_RATIO)
                .toInt().coerceIn(1, minOf(source.height, frame.webViewHeight))
            if (cropWidth < 40 || cropHeight < 30) {
                source.recycle()
                ocrInFlight = false
                publishStatus("Area chip market terlalu kecil untuk OCR", "gagal", domPreview.take(200))
                return@request
            }

            val chipBitmap = BitmapCrop.crop(source, cropWidth, cropHeight)
            source.recycle()
            if (chipBitmap == null) {
                ocrInFlight = false
                publishStatus("Crop chip market gagal", "gagal", domPreview.take(200))
                return@request
            }

            try {
                recognizer.process(InputImage.fromBitmap(chipBitmap, 0))
                    .addOnSuccessListener { result ->
                        val ocrText = result.text
                        val pair = parsePair(ocrText)
                        if (pair != null) {
                            publishMarket(
                                market = pair.first,
                                payout = pair.second,
                                buyTime = "tidak terbaca",
                                expiryTime = "tidak terbaca",
                                source = "OCR",
                                preview = ocrText.take(200)
                            )
                        } else {
                            publishStatus(
                                "Market/payout tidak ditemukan melalui DOM maupun OCR",
                                "gagal",
                                (ocrText.ifBlank { domPreview }).take(200)
                            )
                        }
                    }
                    .addOnFailureListener { error ->
                        publishStatus(
                            "OCR gagal: ${error.message ?: error.javaClass.simpleName}",
                            "gagal",
                            domPreview.take(200)
                        )
                    }
                    .addOnCompleteListener {
                        chipBitmap.recycle()
                        ocrInFlight = false
                    }
            } catch (error: Exception) {
                chipBitmap.recycle()
                ocrInFlight = false
                publishStatus("OCR gagal: ${error.message ?: error.javaClass.simpleName}", "gagal", domPreview.take(200))
            }
        }
    }

    private fun publishMarket(
        market: String,
        payout: String,
        buyTime: String,
        expiryTime: String,
        source: String,
        preview: String
    ) {
        val now = SystemClock.elapsedRealtime()
        val summary = "$source • $market • $payout • ${preview.take(200)}"
        if (summary != lastLoggedSummary) {
            Log.i("StockityWebViewReader", summary)
            lastLoggedSummary = summary
        }

        appContext.sendBroadcast(
            Intent(InternalMarketActions.ACTION_MARKET)
                .setPackage(appContext.packageName)
                .putExtra("market", market)
                .putExtra("payout", payout)
                .putExtra("buy_time", buyTime)
                .putExtra("expiry_time", expiryTime)
                .putExtra("price_text", "")
                .putExtra("price_reason", "harga chart WebView belum dibaca")
                .putExtra("price_read_at", 0L)
                .putExtra("read_at", now)
                .putExtra("chart_top_screen", -1)
                .putExtra("chart_bottom_screen", -1)
                .putExtra("screen_width", 0)
                .putExtra("screen_height", 0)
                .putExtra("reader_source", source)
                .putExtra("reader_preview", preview.take(200))
                .putExtra("chart_left_ratio", lastChartLeft)
                .putExtra("chart_top_ratio", lastChartTop)
                .putExtra("chart_right_ratio", lastChartRight)
                .putExtra("chart_bottom_ratio", lastChartBottom)
        )
    }

    private fun publishStatus(message: String, source: String, preview: String) {
        val summary = "$source • $message • ${preview.take(200)}"
        if (summary != lastLoggedSummary) {
            Log.i("StockityWebViewReader", summary)
            lastLoggedSummary = summary
        }
        appContext.sendBroadcast(
            Intent(InternalMarketActions.ACTION_STATUS)
                .setPackage(appContext.packageName)
                .putExtra("status", message)
                .putExtra("reader_source", source)
                .putExtra("reader_preview", preview.take(200))
        )
    }

    private fun normalizePayout(raw: String): String? {
        val value = raw.trim().replace("%", "").replace(",", ".").toDoubleOrNull() ?: return null
        return value.takeIf { it in 50.0..100.0 }?.let {
            if (it % 1.0 == 0.0) "${it.toInt()}%" else "${it}%"
        }
    }

    private fun parsePair(rawText: String): Pair<String, String>? {
        val normalized = rawText.replace(Regex("\\s+"), " ").trim()
        val regex = Regex(
            """(?i)([A-Za-z][A-Za-z0-9]*(?:[ ._/-]+[A-Za-z0-9]+){0,5}(?:\\s*\\(OTC\\))?)\\s+(\\d{1,3}(?:[.,]\\d+)?)\\s*%"""
        )
        val blocked = setOf("payout", "return", "profit", "bonus", "yield", "rate", "percentage", "market", "asset")
        for (match in regex.findAll(normalized)) {
            val market = match.groupValues[1]
                .replace(Regex("(?i)^(market|asset|instrument)\\s*[:\\-]?\\s*"), "")
                .trim()
            val payout = normalizePayout(match.groupValues[2]) ?: continue
            if (market.length !in 3..60 || market.lowercase() in blocked) continue
            return market to payout
        }
        return null
    }

    fun close() {
        try { recognizer.close() } catch (_: Exception) {}
    }

    private object BitmapCrop {
        fun crop(source: android.graphics.Bitmap, width: Int, height: Int): android.graphics.Bitmap? =
            try { android.graphics.Bitmap.createBitmap(source, 0, 0, width, height) } catch (_: Exception) { null }
    }

    private companion object {
        const val OCR_RETRY_INTERVAL_MS = 4000L
        const val CHIP_CROP_WIDTH_RATIO = 0.78f
        const val CHIP_CROP_HEIGHT_RATIO = 0.22f

        val DOM_READER_SCRIPT = """
            (function() {
              const candidates = [];
              const allText = [];
              const visitedRoots = new Set();

              function scan(root) {
                if (!root || visitedRoots.has(root)) return;
                visitedRoots.add(root);
                try {
                  if (root.body && root.body.innerText) {
                    const body = root.body.innerText.trim();
                    if (body) {
                      candidates.push(body);
                      allText.push(body);
                    }
                  }
                  const nodes = root.querySelectorAll ? root.querySelectorAll("*") : [];
                  nodes.forEach(function(el) {
                    try {
                      const visible = !el.getClientRects || el.getClientRects().length > 0;
                      const text = visible
                        ? String(el.innerText || el.textContent || "").replace(/\\s+/g, " ").trim()
                        : "";
                      if (text.length >= 3 && text.length <= 180) candidates.push(text);
                      if (text) allText.push(text);
                      if (el.shadowRoot) scan(el.shadowRoot);
                      if (el.tagName === "IFRAME") {
                        try {
                          if (el.contentDocument) scan(el.contentDocument);
                        } catch (e) {
                          // Cross-origin iframe dibatasi same-origin policy.
                        }
                      }
                    } catch (e) {}
                  });
                } catch (e) {}
              }

              scan(document);

              function parsePair(raw) {
                const text = String(raw || "").replace(/\\s+/g, " ").trim();
                const regex = /([A-Za-z][A-Za-z0-9]*(?:[ ._\\/-]+[A-Za-z0-9]+){0,5}(?:\\s*\\(OTC\\))?)\\s+(\\d{1,3}(?:[.,]\\d+)?)\\s*%/ig;
                let match;
                while ((match = regex.exec(text)) !== null) {
                  const market = match[1].replace(/^(market|asset|instrument)\\s*[:\\-]?\\s*/i, "").trim();
                  const payout = Number(String(match[2]).replace(",", "."));
                  const blocked = ["payout", "return", "profit", "bonus", "yield", "rate", "percentage", "market", "asset"];
                  if (market.length >= 3 && market.length <= 60 && !blocked.includes(market.toLowerCase()) && payout >= 50 && payout <= 100) {
                    return { market: market, payout: String(match[2]).replace(",", ".") + "%", matchedText: text };
                  }
                }
                return null;
              }

              candidates.sort(function(a, b) { return a.length - b.length; });
              let found = null;
              for (const candidate of candidates) {
                found = parsePair(candidate);
                if (found) break;
              }

              const bodyText = allText.join(" ").replace(/\\s+/g, " ").trim();
              const viewportWidth = Math.max(1, window.innerWidth || document.documentElement.clientWidth || 1);
              const viewportHeight = Math.max(1, window.innerHeight || document.documentElement.clientHeight || 1);
              let chart = null;
              try {
                const canvases = Array.from(document.querySelectorAll("canvas"))
                  .map(function(el) {
                    const r = el.getBoundingClientRect();
                    return { rect: r, area: r.width * r.height };
                  })
                  .filter(function(item) {
                    const r = item.rect;
                    return r.width > viewportWidth * 0.45 &&
                      r.height > viewportHeight * 0.22 &&
                      r.top >= 0 && r.top < viewportHeight * 0.75 &&
                      r.bottom <= viewportHeight * 1.05;
                  })
                  .sort(function(a, b) { return b.area - a.area; });
                if (canvases.length) {
                  const r = canvases[0].rect;
                  chart = {
                    left: r.left / viewportWidth,
                    top: r.top / viewportHeight,
                    right: r.right / viewportWidth,
                    bottom: r.bottom / viewportHeight
                  };
                }
              } catch (e) {}

              const buy = bodyText.match(/Waktu untuk membeli[\\s\\S]{0,80}?(\\d{1,2}:\\d{2})/i);
              const expiry = bodyText.match(/Hingga kedaluwarsa[\\s\\S]{0,80}?(\\d{1,2}:\\d{2})/i);
              return JSON.stringify({
                market: found ? found.market : null,
                payout: found ? found.payout : null,
                preview: (found ? found.matchedText : bodyText).slice(0, 200),
                bodyText: bodyText.slice(0, 200),
                buyTime: buy ? buy[1] : "tidak terbaca",
                expiryTime: expiry ? expiry[1] : "tidak terbaca",
                chart: chart
              });
            })();
        """.trimIndent()
    }
}
