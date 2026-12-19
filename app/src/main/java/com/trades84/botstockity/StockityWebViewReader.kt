package com.trades84.botstockity

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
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
    private var consecutiveFailures = 0
    private var lastSuccessfulSource = "menunggu"
    private var lastSuccessfulAt = 0L
    private var lastDomDiagnosis = "DOM belum diperiksa"
    private var lastChartLeft = -1f
    private var lastChartTop = -1f
    private var lastChartRight = -1f
    private var lastChartBottom = -1f
    private var lastReadWallTime = 0L
    private var lastDomRawChip = "—"
    private var lastOcrRawText = "—"
    private var lastDomCandidates = "0 kandidat"
    private var lastParserBefore = "—"
    private var lastParserAfter = "—"
    private var lastParserReason = "Belum ada hasil parser"
    private var lastStatusReason = "Halaman belum diperiksa"
    private var lastPageAlive = false

    fun read(webView: WebView) {
        if (readInFlight) return
        // Status halaman ditentukan dari WebView yang benar-benar memuat Stockity,
        // bukan dari keberhasilan parser chip market.
        val currentUrl = webView.url.orEmpty()
        // URL Stockity yang sedang dimuat sudah cukup membuktikan host aktif.
        // Jangan jadikan progress >= 80 syarat, karena pergantian market/chart
        // dapat menurunkan progress sementara walau halaman tetap terbuka.
        lastPageAlive = currentUrl.contains("stockity", ignoreCase = true)
        if (lastPageAlive) lastStatusReason = "WebView Stockity selesai/nyaris selesai dimuat"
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
                lastDomDiagnosis = "bodyEmpty=" + payload.optBoolean("bodyEmpty", bodyText.isBlank()) + ", iframe=" + payload.optInt("iframeCount", 0) + ", canvas=" + payload.optInt("canvasCount", 0)
                val chart = payload.optJSONObject("chart")
                if (chart != null) {
                    lastChartLeft = chart.optDouble("left", -1.0).toFloat()
                    lastChartTop = chart.optDouble("top", -1.0).toFloat()
                    lastChartRight = chart.optDouble("right", -1.0).toFloat()
                    lastChartBottom = chart.optDouble("bottom", -1.0).toFloat()
                }

                lastPageAlive = lastPageAlive || payload.optBoolean("pageAlive", false)
                lastDomRawChip = payload.optString("rawChip", "").take(120).ifBlank { "Tidak ditemukan" }
                lastDomCandidates = payload.optString("candidateSummary", "0 kandidat").take(420)
                val parsed = MarketParser.parseChip(lastDomRawChip)
                if (parsed != null) {
                    publishMarket(parsed.market, parsed.payout, "DOM", lastDomRawChip,
                        lastDomRawChip, parsed.market + " " + parsed.payout,
                        lastDomRawChip, parsed.market + " • " + parsed.payout,
                        "DITERIMA: nama dan payout berasal dari chip DOM yang sama")
                } else {
                    lastParserBefore = lastDomRawChip
                    lastParserAfter = "Market tidak terbaca"
                    lastParserReason = "DITOLAK: nama + payout tidak ditemukan pada elemen chip yang sama"
                    startOcrFallback("Market tidak terbaca dari DOM", lastDomRawChip)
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
            publishStatus("DOM gagal • OCR menunggu jeda", "DOM", domPreview.ifBlank { reason }.take(120))
            return
        }
        lastOcrAttemptAt = now
        lastOcrRawText = "Sedang membaca OCR"
        ocrInFlight = true
        val ocrStartedAt = now

        InternalWebViewCapture.request { frame, failure ->
            if (frame == null) {
                ocrInFlight = false
                lastStatusReason = "OCR capture gagal: ${failure ?: reason}"
                publishStatus(if (lastPageAlive) "Market tidak terbaca" else "Stockity tidak aktif",
                    "DOM/OCR", domPreview.take(120), lastDomRawChip, lastParserAfter, lastPageAlive)
                return@request
            }

            val source = frame.bitmap
            val cropLeft = (source.width * CHIP_CROP_LEFT_RATIO).toInt().coerceIn(0, source.width - 1)
            val cropTop = (frame.webViewHeight * CHIP_CROP_TOP_RATIO).toInt().coerceIn(0, source.height - 1)
            val cropRight = (source.width * CHIP_CROP_RIGHT_RATIO).toInt().coerceIn(cropLeft + 1, source.width)
            val cropBottom = (frame.webViewHeight * CHIP_CROP_BOTTOM_RATIO).toInt().coerceIn(cropTop + 1, minOf(source.height, frame.webViewHeight))
            val cropWidth = cropRight - cropLeft
            val cropHeight = cropBottom - cropTop
            if (cropWidth < 40 || cropHeight < 30) {
                source.recycle()
                ocrInFlight = false
                lastStatusReason = "Area chip market terlalu kecil untuk OCR"
                publishStatus(if (lastPageAlive) "Market tidak terbaca" else "Stockity tidak aktif",
                    "OCR", domPreview.take(120), lastDomRawChip, lastParserAfter, lastPageAlive)
                return@request
            }

            val chipBitmap = BitmapCrop.crop(source, cropLeft, cropTop, cropWidth, cropHeight)?.let { enhanceForOcr(it) }
            source.recycle()
            if (chipBitmap == null) {
                ocrInFlight = false
                lastStatusReason = "Crop chip market gagal"
                publishStatus(if (lastPageAlive) "Market tidak terbaca" else "Stockity tidak aktif",
                    "OCR", domPreview.take(120), lastDomRawChip, lastParserAfter, lastPageAlive)
                return@request
            }

            try {
                recognizer.process(InputImage.fromBitmap(chipBitmap, 0))
                    .addOnSuccessListener { result ->
                        if (lastSuccessfulAt > ocrStartedAt) {
                            Log.i("StockityWebViewReader", "OCR diabaikan karena DOM lebih baru")
                            return@addOnSuccessListener
                        }
                        val ocrText = result.text.take(160)
                        lastOcrRawText = ocrText.ifBlank { "Tidak ditemukan" }
                        val cleaned = cleanOcrText(ocrText)
                        val parsed = MarketParser.parseChip(cleaned)
                        if (parsed != null) {
                            publishMarket(parsed.market, parsed.payout, "OCR", ocrText, ocrText,
                                parsed.market + " " + parsed.payout, cleaned,
                                parsed.market + " • " + parsed.payout,
                                "DITERIMA: nama dan payout berasal dari hasil OCR chip yang sama")
                        } else {
                            lastParserBefore = cleaned.take(120)
                            lastParserAfter = "Market tidak terbaca"
                            lastParserReason = "DITOLAK: OCR tidak menemukan nama + payout pada teks chip yang sama"
                            lastStatusReason = if (lastPageAlive) "Chart hidup; chip market tidak terbaca" else "Halaman/chart tidak terdeteksi hidup"
                            publishStatus(if (lastPageAlive) "Market tidak terbaca" else "Stockity tidak aktif",
                                "OCR", ocrText, ocrText, cleaned, lastPageAlive)
                        }
                    }
                    .addOnFailureListener { error ->
                        publishStatus(
                            "OCR gagal: ${error.message ?: error.javaClass.simpleName}",
                            "OCR",
                            domPreview.take(120),
                            pageAlive = lastPageAlive
                        )
                    }
                    .addOnCompleteListener {
                        chipBitmap.recycle()
                        ocrInFlight = false
                    }
            } catch (error: Exception) {
                chipBitmap.recycle()
                ocrInFlight = false
                lastStatusReason = "OCR gagal: ${error.message ?: error.javaClass.simpleName}"
                publishStatus(if (lastPageAlive) "Market tidak terbaca" else "Stockity tidak aktif",
                    "OCR", domPreview.take(120), lastDomRawChip, lastParserAfter, lastPageAlive)
            }
        }
    }

    private fun publishMarket(
        market: String,
        payout: String,
        source: String,
        preview: String,
        rawText: String = preview,
        cleanText: String = market + " " + payout,
        parserBefore: String = rawText,
        parserAfter: String = market + " • " + payout,
        parserReason: String = "DITERIMA"
    ) {
        val now = SystemClock.elapsedRealtime()
        consecutiveFailures = 0
        lastSuccessfulSource = source
        lastSuccessfulAt = now
        lastReadWallTime = System.currentTimeMillis()
        lastParserBefore = parserBefore.take(120)
        lastParserAfter = parserAfter.take(120)
        lastParserReason = parserReason.take(180)
        lastStatusReason = "Halaman hidup; chip market berhasil dibaca"
        lastPageAlive = true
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
                .putExtra("reader_raw", rawText.take(100))
                .putExtra("reader_clean", cleanText.take(100))
                .putExtra("reader_failures", consecutiveFailures)
                .putExtra("reader_last_success_source", lastSuccessfulSource)
                .putExtra("reader_last_success_at", lastSuccessfulAt)
                .putExtra("reader_dom_diagnosis", lastDomDiagnosis)
                .putExtra("reader_read_at_wall", lastReadWallTime)
                .putExtra("reader_dom_raw", lastDomRawChip.take(120))
                .putExtra("reader_ocr_raw", lastOcrRawText.take(120))
                .putExtra("reader_candidates", lastDomCandidates.take(420))
                .putExtra("reader_parser_before", lastParserBefore.take(120))
                .putExtra("reader_parser_after", lastParserAfter.take(120))
                .putExtra("reader_parser_reason", lastParserReason.take(180))
                .putExtra("reader_status_reason", lastStatusReason.take(180))
                .putExtra("reader_page_alive", lastPageAlive)
                .putExtra("chart_left_ratio", lastChartLeft)
                .putExtra("chart_top_ratio", lastChartTop)
                .putExtra("chart_right_ratio", lastChartRight)
                .putExtra("chart_bottom_ratio", lastChartBottom)
        )
    }

    private fun publishStatus(message: String, source: String, preview: String, rawText: String = preview, cleanText: String = "", pageAlive: Boolean = lastPageAlive) {
        // Callback OCR/DOM yang terlambat tidak boleh menghapus hasil market
        // yang baru saja berhasil dipublikasikan. Biarkan freshness timeout
        // panel menentukan kapan hasil tersebut benar-benar kedaluwarsa.
        val now = SystemClock.elapsedRealtime()
        if (lastSuccessfulAt > 0L && now - lastSuccessfulAt <= MARKET_SUCCESS_GRACE_MS) {
            Log.i("StockityWebViewReader", "Status gagal diabaikan; hasil market masih segar (" + source + ")")
            return
        }
        if (message.contains("tidak terbaca", true) || message.contains("tidak aktif", true) || message.startsWith("OCR gagal", true)) consecutiveFailures++
        lastReadWallTime = System.currentTimeMillis()
        if (source.equals("OCR", true)) lastOcrRawText = rawText.take(120)
        lastPageAlive = pageAlive
        if (pageAlive && message.contains("tidak terbaca", true)) {
            lastStatusReason = "Halaman/chart hidup; chip market tidak berhasil dibaca"
        } else if (!pageAlive) {
            lastStatusReason = "Dokumen tidak siap atau chart tidak terdeteksi pada WebView"
        } else {
            lastStatusReason = message.take(180)
        }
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
                .putExtra("reader_raw", rawText.take(100))
                .putExtra("reader_clean", cleanText.take(100))
                .putExtra("reader_failures", consecutiveFailures)
                .putExtra("reader_last_success_source", lastSuccessfulSource)
                .putExtra("reader_last_success_at", lastSuccessfulAt)
                .putExtra("reader_dom_diagnosis", lastDomDiagnosis)
                .putExtra("reader_read_at_wall", lastReadWallTime)
                .putExtra("reader_dom_raw", lastDomRawChip.take(120))
                .putExtra("reader_ocr_raw", lastOcrRawText.take(120))
                .putExtra("reader_candidates", lastDomCandidates.take(420))
                .putExtra("reader_parser_before", lastParserBefore.take(120))
                .putExtra("reader_parser_after", lastParserAfter.take(120))
                .putExtra("reader_parser_reason", lastParserReason.take(180))
                .putExtra("reader_status_reason", lastStatusReason.take(180))
                .putExtra("reader_page_alive", lastPageAlive)
        )
    }

    private fun normalizePayout(raw: String): String? {
        val value = raw.trim().replace("%", "").replace(",", ".").toDoubleOrNull() ?: return null
        return value.takeIf { it in 50.0..100.0 }?.let {
            if (it % 1.0 == 0.0) "${it.toInt()}%" else "${it}%"
        }
    }

    private fun cleanOcrText(rawText: String): String =
        rawText.replace(Regex("(?i)^\\s*P\\s*%\\s*"), " ")
            .replace(Regex("[^A-Za-z0-9%/()._:+ -]"), " ")
            .replace(Regex("(?i)\\b(akun demo|demo account|saldo)\\b"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()

    private fun parsePair(rawText: String): Pair<String, String>? {
        val parsed = MarketParser.parseChip(cleanOcrText(rawText)) ?: return null
        return parsed.market to parsed.payout
    }

    private fun enhanceForOcr(crop: Bitmap): Bitmap {
        val enlarged = Bitmap.createScaledBitmap(crop, crop.width * 3, crop.height * 3, true)
        if (enlarged !== crop) crop.recycle()
        val gray = Bitmap.createBitmap(enlarged.width, enlarged.height, Bitmap.Config.ARGB_8888)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            val matrix = ColorMatrix().apply {
                setSaturation(0f)
                postConcat(ColorMatrix(floatArrayOf(
                    1.25f, 0f, 0f, 0f, -20f,
                    0f, 1.25f, 0f, 0f, -20f,
                    0f, 0f, 1.25f, 0f, -20f,
                    0f, 0f, 0f, 1f, 0f
                )))
            }
            colorFilter = ColorMatrixColorFilter(matrix)
        }
        Canvas(gray).drawBitmap(enlarged, 0f, 0f, paint)
        enlarged.recycle()
        return gray
    }

    fun close() {
        try { recognizer.close() } catch (_: Exception) {}
    }

    private object BitmapCrop {
        fun crop(source: android.graphics.Bitmap, left: Int, top: Int, width: Int, height: Int): android.graphics.Bitmap? =
            try { android.graphics.Bitmap.createBitmap(source, left, top, width, height) } catch (_: Exception) { null }
    }

    private companion object {
        const val MARKET_SUCCESS_GRACE_MS = 8000L
        const val OCR_RETRY_INTERVAL_MS = 4000L
        const val CHIP_CROP_LEFT_RATIO = 0.015f
        const val CHIP_CROP_RIGHT_RATIO = 0.70f
        // Area chip diperlebar agar nama panjang (Ethereum/CHF-JPY OTC)
        // dan variasi posisi header tetap masuk; parser tetap mensyaratkan payout %.
        const val CHIP_CROP_TOP_RATIO = 0.045f
        const val CHIP_CROP_BOTTOM_RATIO = 0.20f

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
                      allText.push(body);
                    }
                  }
                  const nodes = root.querySelectorAll ? root.querySelectorAll("*") : [];
                  nodes.forEach(function(el) {
                    try {
                      const rect = el.getBoundingClientRect ? el.getBoundingClientRect() : null;
                      const visible = !!rect && rect.width > 0 && rect.height > 0 &&
                        rect.top >= 0 && rect.top <= (window.innerHeight || 1) * 0.28 &&
                        rect.left >= 0 && rect.left <= (window.innerWidth || 1) * 0.68 &&
                        rect.bottom <= (window.innerHeight || 1) * 0.32;
                      const text = visible
                        ? String(el.innerText || el.textContent || "").replace(/\s+/g, " ").trim()
                        : "";
                      if (text.length >= 3 && text.length <= 120) candidates.push({
                        text: text,
                        x: Math.round(rect.left), y: Math.round(rect.top),
                        w: Math.round(rect.width), h: Math.round(rect.height)
                      });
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
                const text = String(raw || "").replace(/\s+/g, " ").trim();
                const match = text.match(/^(.+?)\s+(\d{1,3}(?:[.,]\d+)?)\s*%$/);
                if (!match) return null;
                const market = match[1].replace(/\s+/g, " ").trim();
                const payout = Number(String(match[2]).replace(",", "."));
                const words = market.toLowerCase().split(/\s+/);
                const blocked = ["payout", "return", "profit", "bonus", "yield", "rate", "percentage", "market", "asset"];
                if (market.length < 2 || market.length > 60 || words.some(function(w) { return blocked.includes(w); }) || payout < 50 || payout > 100) return null;
                return { market: market, payout: String(match[2]).replace(",", ".") + "%", matchedText: text };
              }

              candidates.sort(function(a, b) { return a.text.length - b.text.length; });
              let found = null;
              let rawChip = "";
              for (const candidate of candidates) {
                found = parsePair(candidate.text);
                if (found) { rawChip = candidate.text; break; }
              }
              if (!rawChip && candidates.length) rawChip = candidates[0].text;
              const candidateSummary = candidates.slice(0, 8).map(function(c) {
                return c.text.slice(0, 48) + " @x" + c.x + ",y" + c.y + " " + c.w + "x" + c.h;
              }).join(" | ");

              const bodyText = allText.join(" ").replace(/\s+/g, " ").trim();
              const iframeCount = document.querySelectorAll("iframe").length;
              const canvasCount = document.querySelectorAll("canvas").length;
              const bodyEmpty = !document.body || !String(document.body.innerText || "").trim();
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

              return JSON.stringify({
                market: found ? found.market : null,
                payout: found ? found.payout : null,
                rawChip: rawChip.slice(0, 120),
                candidateSummary: candidates.length + " kandidat: " + candidateSummary,
                pageAlive: document.readyState !== "loading" && (canvasCount > 0 || bodyText.length > 80),
                preview: (found ? found.matchedText : bodyText).slice(0, 120),
                bodyText: bodyText.slice(0, 120),
                bodyEmpty: bodyEmpty,
                iframeCount: iframeCount,
                canvasCount: canvasCount,
                chart: chart
              });
            })();
        """.trimIndent()
    }
}
