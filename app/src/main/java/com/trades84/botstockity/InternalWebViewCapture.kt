package com.trades84.botstockity

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Rect
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.PixelCopy
import android.view.View
import android.webkit.WebView
import java.lang.ref.WeakReference
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Menangkap frame dari Window Activity yang memuat WebView.
 * Window overlay bot adalah window terpisah sehingga tidak ikut menjadi sumber PixelCopy.
 * Jika navigasi bawah sedang menutupi WebView, bagian tertutup dikeluarkan dari sourceRect.
 */
data class InternalWebViewFrame(
    val bitmap: Bitmap,
    val webViewWidth: Int,
    val webViewHeight: Int,
    val capturedHeight: Int,
    val elapsedMs: Long
)

object InternalWebViewCapture {
    private data class Host(
        val activity: WeakReference<Activity>,
        val webView: WeakReference<WebView>,
        val bottomNavigation: WeakReference<View>?
    )

    private val mainHandler = Handler(Looper.getMainLooper())
    private val inFlight = AtomicBoolean(false)

    @Volatile
    private var host: Host? = null

    fun attach(activity: Activity, webView: WebView, bottomNavigation: View?) {
        host = Host(
            WeakReference(activity),
            WeakReference(webView),
            bottomNavigation?.let { WeakReference(it) }
        )
    }

    fun detach(activity: Activity) {
        val current = host ?: return
        if (current.activity.get() === activity) host = null
    }

    fun request(callback: (InternalWebViewFrame?, String?) -> Unit) {
        val current = host
        if (current == null) {
            callback(null, "WebView internal belum terhubung")
            return
        }

        val action = Runnable { captureOnMain(current, callback) }
        if (Looper.myLooper() == Looper.getMainLooper()) {
            action.run()
        } else {
            mainHandler.post(action)
        }
    }

    private fun captureOnMain(
        current: Host,
        callback: (InternalWebViewFrame?, String?) -> Unit
    ) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
            callback(null, "PixelCopy memerlukan Android 8.0 atau lebih baru")
            return
        }
        if (!inFlight.compareAndSet(false, true)) {
            callback(null, "Tangkapan WebView lain masih berjalan")
            return
        }

        val activity = current.activity.get()
        val webView = current.webView.get()
        val nav = current.bottomNavigation?.get()

        if (activity == null || webView == null || activity.isFinishing ||
            (Build.VERSION.SDK_INT >= 17 && activity.isDestroyed)) {
            inFlight.set(false)
            callback(null, "Activity/WebView internal tidak tersedia")
            return
        }

        webView.post {
            val startedAt = SystemClock.elapsedRealtime()
            try {
                if (!webView.isAttachedToWindow || !webView.isShown || webView.width <= 0 || webView.height <= 0) {
                    inFlight.set(false)
                    callback(null, "WebView internal tidak sedang tampil atau belum selesai layout")
                    return@post
                }

                val location = IntArray(2)
                webView.getLocationInWindow(location)
                val viewLeft = location[0]
                val viewTop = location[1]
                val viewWidth = webView.width
                val viewHeight = webView.height
                var visibleHeight = viewHeight

                // Bottom navigation adalah overlay sibling di atas WebView.
                // Jangan masukkan piksel menu ke bitmap analisis.
                if (nav != null && nav.visibility == View.VISIBLE &&
                    nav.isAttachedToWindow && nav.width > 0 && nav.height > 0) {
                    val navLocation = IntArray(2)
                    nav.getLocationInWindow(navLocation)
                    val navLeft = navLocation[0]
                    val navTop = navLocation[1]
                    val navRight = navLeft + nav.width
                    val navBottom = navTop + nav.height
                    val overlapsHorizontally = navLeft < viewLeft + viewWidth && navRight > viewLeft
                    val overlapsVertically = navTop < viewTop + viewHeight && navBottom > viewTop
                    val coversWebViewBottom = navBottom >= viewTop + viewHeight - 2
                    if (overlapsHorizontally && overlapsVertically && coversWebViewBottom) {
                        visibleHeight = (navTop - viewTop).coerceIn(1, viewHeight)
                    }
                }

                val decor = activity.window.decorView
                val decorLocation = IntArray(2)
                decor.getLocationInWindow(decorLocation)
                val leftInWindow = (viewLeft - decorLocation[0]).coerceAtLeast(0)
                val topInWindow = (viewTop - decorLocation[1]).coerceAtLeast(0)
                val rightInWindow = (leftInWindow + viewWidth).coerceAtMost(decor.width)
                val bottomInWindow = (topInWindow + visibleHeight).coerceAtMost(decor.height)
                val sourceRect = Rect(leftInWindow, topInWindow, rightInWindow, bottomInWindow)

                if (sourceRect.width() < 200 || sourceRect.height() < 200) {
                    inFlight.set(false)
                    callback(null, "Area WebView yang dapat ditangkap terlalu kecil")
                    return@post
                }

                val bitmap = Bitmap.createBitmap(
                    sourceRect.width(),
                    sourceRect.height(),
                    Bitmap.Config.ARGB_8888
                )

                PixelCopy.request(
                    activity.window,
                    sourceRect,
                    bitmap,
                    { result ->
                        inFlight.set(false)
                        val elapsed = SystemClock.elapsedRealtime() - startedAt
                        if (result == PixelCopy.SUCCESS) {
                            callback(
                                InternalWebViewFrame(
                                    bitmap = bitmap,
                                    webViewWidth = viewWidth,
                                    webViewHeight = viewHeight,
                                    capturedHeight = sourceRect.height(),
                                    elapsedMs = elapsed
                                ),
                                null
                            )
                        } else {
                            bitmap.recycle()
                            val reason = when (result) {
                                PixelCopy.ERROR_TIMEOUT -> "PixelCopy timeout"
                                PixelCopy.ERROR_SOURCE_NO_DATA -> "PixelCopy belum menerima frame WebView"
                                PixelCopy.ERROR_SOURCE_INVALID -> "Sumber Window PixelCopy tidak valid"
                                PixelCopy.ERROR_DESTINATION_INVALID -> "Bitmap tujuan PixelCopy tidak valid"
                                PixelCopy.ERROR_UNKNOWN -> "PixelCopy gagal (kode $result)"
                                else -> "PixelCopy gagal (kode $result)"
                            }
                            callback(null, reason)
                        }
                    },
                    mainHandler
                )
            } catch (error: Exception) {
                inFlight.set(false)
                callback(null, "PixelCopy gagal: ${error.message ?: error.javaClass.simpleName}")
            }
        }
    }
}
