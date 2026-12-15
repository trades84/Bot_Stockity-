package com.trades84.botstockity

import android.accessibilityservice.AccessibilityService
import android.graphics.Bitmap
import android.hardware.HardwareBuffer
import android.view.Display
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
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

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        android.util.Log.i("BotStockityInternalCapture", "Internal screenshot service connected")
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}
    override fun onInterrupt() {}

    override fun onDestroy() {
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
                val expectedPackage = targetPackage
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

    private fun recycleNode(node: AccessibilityNodeInfo?) {
        try { node?.recycle() } catch (_: Throwable) {}
    }

    companion object {
        @Volatile var instance: InternalScreenshotAccessibilityService? = null
            private set
    }
}
