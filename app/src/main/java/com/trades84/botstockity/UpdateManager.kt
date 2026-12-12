package com.trades84.botstockity

import android.app.Activity
import android.app.AlertDialog
import android.app.DownloadManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors

class UpdateManager(private val activity: Activity) {
    private val executor = Executors.newSingleThreadExecutor()
    private val prefs = activity.getSharedPreferences("app_updates", Context.MODE_PRIVATE)
    private val handler = Handler(Looper.getMainLooper())
    private var receiverRegistered = false
    private var progressDialog: AlertDialog? = null
    private var progressBar: ProgressBar? = null
    private var progressText: TextView? = null
    private var progressRunnable: Runnable? = null
    private var completedDialogShown = false

    private val downloadReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action != DownloadManager.ACTION_DOWNLOAD_COMPLETE) return
            val id = intent.getLongExtra(DownloadManager.EXTRA_DOWNLOAD_ID, -1L)
            if (id == prefs.getLong(KEY_DOWNLOAD_ID, -2L)) handleDownloadComplete(id)
        }
    }

    fun register() {
        if (receiverRegistered) return
        val filter = IntentFilter(DownloadManager.ACTION_DOWNLOAD_COMPLETE)
        if (Build.VERSION.SDK_INT >= 33) activity.registerReceiver(downloadReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
        else {
            @Suppress("DEPRECATION")
            activity.registerReceiver(downloadReceiver, filter)
        }
        receiverRegistered = true
    }

    fun unregister() {
        if (!receiverRegistered) return
        try { activity.unregisterReceiver(downloadReceiver) } catch (_: Exception) {}
        receiverRegistered = false
        stopProgressPolling()
        progressDialog?.dismiss()
        progressDialog = null
    }

    fun checkAutomatically() = checkForUpdate(false)
    fun checkManually() = checkForUpdate(true)

    private fun checkForUpdate(showResult: Boolean) {
        executor.execute {
            try {
                val connection = URL(RELEASES_URL).openConnection() as HttpURLConnection
                connection.requestMethod = "GET"
                connection.connectTimeout = 12000
                connection.readTimeout = 12000
                connection.setRequestProperty("Accept", "application/vnd.github+json")
                connection.setRequestProperty("User-Agent", "Bot-Stockity-Android")
                val releases = JSONArray(connection.inputStream.bufferedReader().use { it.readText() })
                connection.disconnect()

                var release: JSONObject? = null
                var highestVersion = ""
                for (i in 0 until releases.length()) {
                    val candidate = releases.optJSONObject(i) ?: continue
                    if (candidate.optBoolean("draft", false) || candidate.optBoolean("prerelease", false)) continue
                    val candidateVersion = candidate.optString("tag_name").removePrefix("v").substringBefore("-")
                    if (candidateVersion.isBlank()) continue
                    if (release == null || compareVersions(candidateVersion, highestVersion) > 0) {
                        release = candidate
                        highestVersion = candidateVersion
                    }
                }
                val selectedRelease = release ?: throw IllegalStateException("Belum ada release stabil")
                val tag = selectedRelease.optString("tag_name")
                val assets = selectedRelease.optJSONArray("assets") ?: throw IllegalStateException("Release belum memiliki APK")
                var apkUrl: String? = null
                var apkName = "Bot-Stockity-update.apk"
                for (i in 0 until assets.length()) {
                    val asset = assets.getJSONObject(i)
                    val name = asset.optString("name")
                    if (name.endsWith(".apk", true)) {
                        apkName = name
                        apkUrl = asset.optString("browser_download_url")
                        break
                    }
                }
                if (apkUrl.isNullOrBlank()) throw IllegalStateException("APK belum tersedia pada GitHub Release")

                val latestVersion = tag.removePrefix("v").substringBefore("-")
                val currentVersion = activity.packageManager.getPackageInfo(activity.packageName, 0).versionName ?: "0.0"
                val comparison = compareVersions(latestVersion, currentVersion)
                activity.runOnUiThread {
                    if (comparison > 0) {
                        AlertDialog.Builder(activity)
                            .setTitle("Pembaruan tersedia")
                            .setMessage("Versi $tag tersedia. Unduh sekarang?")
                            .setNegativeButton("Nanti", null)
                            .setPositiveButton("Unduh") { _, _ -> download(apkUrl!!, apkName) }
                            .show()
                    } else if (showResult) {
                        Toast.makeText(activity, "Aplikasi sudah versi terbaru", Toast.LENGTH_LONG).show()
                    }
                }
            } catch (e: Exception) {
                if (showResult) activity.runOnUiThread {
                    Toast.makeText(activity, "Cek pembaruan gagal: ${e.message}", Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    private fun compareVersions(a: String, b: String): Int {
        val left = a.split(".").map { it.toIntOrNull() ?: 0 }
        val right = b.split(".").map { it.toIntOrNull() ?: 0 }
        for (i in 0 until maxOf(left.size, right.size)) {
            val x = left.getOrElse(i) { 0 }
            val y = right.getOrElse(i) { 0 }
            if (x != y) return x.compareTo(y)
        }
        return 0
    }

    private fun download(url: String, fileName: String) {
        try {
            val manager = activity.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
            val oldId = prefs.getLong(KEY_DOWNLOAD_ID, -1L)
            if (oldId >= 0) try { manager.remove(oldId) } catch (_: Exception) {}
            completedDialogShown = false
            val request = DownloadManager.Request(Uri.parse(url))
                .setTitle("Pembaruan Bot Stockity")
                .setDescription("Mengunduh $fileName")
                .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE)
                .setDestinationInExternalFilesDir(activity, Environment.DIRECTORY_DOWNLOADS, fileName)
                .setMimeType("application/vnd.android.package-archive")
            val id = manager.enqueue(request)
            prefs.edit().putLong(KEY_DOWNLOAD_ID, id).putString(KEY_DOWNLOAD_NAME, fileName).apply()
            showProgressDialog()
            startProgressPolling()
        } catch (e: Exception) {
            Toast.makeText(activity, "Gagal memulai unduhan: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    private fun showProgressDialog() {
        val layout = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 24, 48, 12)
        }
        progressText = TextView(activity).apply {
            text = "Menyiapkan unduhan... 0%"
            textSize = 15f
        }
        progressBar = ProgressBar(activity, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            progress = 0
        }
        layout.addView(progressText)
        layout.addView(progressBar, LinearLayout.LayoutParams(-1, 24).apply { topMargin = 18 })
        progressDialog = AlertDialog.Builder(activity)
            .setTitle("Mengunduh pembaruan")
            .setView(layout)
            .setNegativeButton("JALAN DI LATAR", null)
            .create()
        progressDialog?.setOnDismissListener { stopProgressPolling() }
        progressDialog?.show()
        progressDialog?.getButton(AlertDialog.BUTTON_NEGATIVE)?.setOnClickListener {
            progressDialog?.dismiss()
            progressDialog = null
        }
    }

    private fun startProgressPolling() {
        stopProgressPolling()
        val task = object : Runnable {
            override fun run() {
                val id = prefs.getLong(KEY_DOWNLOAD_ID, -1L)
                if (id < 0) return
                val manager = activity.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
                manager.query(DownloadManager.Query().setFilterById(id)).use { cursor ->
                    if (!cursor.moveToFirst()) return
                    val status = cursor.getInt(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS))
                    val downloaded = cursor.getLong(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR))
                    val total = cursor.getLong(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_TOTAL_SIZE_BYTES))
                    if (status == DownloadManager.STATUS_SUCCESSFUL || status == DownloadManager.STATUS_FAILED) {
                        handleDownloadComplete(id)
                        return
                    }
                    val percent = if (total > 0L) ((downloaded * 100L) / total).toInt().coerceIn(0, 99) else 0
                    progressBar?.progress = percent
                    progressText?.text = if (total > 0L) {
                        "Mengunduh pembaruan... $percent%  (${formatBytes(downloaded)} / ${formatBytes(total)})"
                    } else {
                        "Mengunduh pembaruan... $percent%  (${formatBytes(downloaded)})"
                    }
                }
                handler.postDelayed(this, 500)
            }
        }
        progressRunnable = task
        handler.post(task)
    }

    private fun stopProgressPolling() {
        progressRunnable?.let { handler.removeCallbacks(it) }
        progressRunnable = null
    }

    private fun formatBytes(bytes: Long): String {
        if (bytes < 1024) return "$bytes B"
        val kb = bytes / 1024.0
        if (kb < 1024) return String.format(java.util.Locale.US, "%.1f KB", kb)
        return String.format(java.util.Locale.US, "%.1f MB", kb / 1024.0)
    }

    private fun handleDownloadComplete(id: Long) {
        val manager = activity.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
        manager.query(DownloadManager.Query().setFilterById(id)).use { cursor ->
            if (!cursor.moveToFirst()) return
            val status = cursor.getInt(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS))
            if (status == DownloadManager.STATUS_FAILED) {
                stopProgressPolling()
                progressDialog?.dismiss()
                progressDialog = null
                val reason = cursor.getInt(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_REASON))
                AlertDialog.Builder(activity)
                    .setTitle("Unduhan gagal")
                    .setMessage("Pembaruan tidak berhasil diunduh (kode $reason). Silakan coba lagi.")
                    .setPositiveButton("TUTUP", null)
                    .show()
                prefs.edit().remove(KEY_DOWNLOAD_ID).apply()
                return
            }
            if (status != DownloadManager.STATUS_SUCCESSFUL || completedDialogShown) return
            stopProgressPolling()
            progressBar?.progress = 100
            progressText?.text = "Unduhan selesai 100%. Memeriksa file APK..."
            val apkUri = manager.getUriForDownloadedFile(id) ?: run {
                showDownloadError("File APK tidak ditemukan.")
                return
            }
            // Validate the downloaded file through its app-specific destination.
            val file = java.io.File(activity.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS), prefs.getString(KEY_DOWNLOAD_NAME, "") ?: "")
            val archiveInfo = if (file.isFile && file.length() > 0L) activity.packageManager.getPackageArchiveInfo(file.absolutePath, 0) else null
            val installedInfo = activity.packageManager.getPackageInfo(activity.packageName, 0)
            if (archiveInfo == null) {
                showDownloadError("File APK tidak dapat dibaca atau rusak. Silakan unduh ulang.")
                return
            }
            if (archiveInfo.packageName != activity.packageName) {
                showDownloadError("APK berasal dari aplikasi yang berbeda dan tidak dapat dipasang.")
                return
            }
            if (archiveInfo.longVersionCode <= installedInfo.longVersionCode) {
                val downloadedVersion = archiveInfo.versionName ?: "tidak diketahui"
                val installedVersion = installedInfo.versionName ?: "tidak diketahui"
                showDownloadError(
                    "Versi APK yang diunduh (" + downloadedVersion + ", kode " + archiveInfo.longVersionCode +
                        ") tidak lebih baru dari versi terpasang (" + installedVersion + ", kode " +
                        installedInfo.longVersionCode + "). Unduh rilis terbaru."
                )
                return
            }
            completedDialogShown = true
            progressDialog?.dismiss()
            progressDialog = null
            AlertDialog.Builder(activity)
                .setTitle("Unduhan selesai")
                .setMessage("Bot Stockity v${archiveInfo.versionName} berhasil diunduh dan diverifikasi. Pasang pembaruan sekarang?")
                .setNegativeButton("NANTI", null)
                .setPositiveButton("PASANG PEMBARUAN") { _, _ -> launchInstaller(apkUri) }
                .setOnCancelListener { }
                .show()
        }
    }


    private fun showDownloadError(message: String) {
        stopProgressPolling()
        progressDialog?.dismiss()
        progressDialog = null
        AlertDialog.Builder(activity)
            .setTitle("Pemeriksaan APK gagal")
            .setMessage(message)
            .setPositiveButton("TUTUP", null)
            .show()
    }

    fun installDownloadedApk() {
        val id = prefs.getLong(KEY_DOWNLOAD_ID, -1L)
        if (id < 0) return
        handleDownloadComplete(id)
        if (!completedDialogShown) startProgressPolling()
    }

    private fun launchInstaller(apkUri: Uri) {
        if (Build.VERSION.SDK_INT >= 26 && !activity.packageManager.canRequestPackageInstalls()) {
            Toast.makeText(activity, "Izinkan Bot Stockity memasang pembaruan, lalu tekan Pasang Pembaruan lagi", Toast.LENGTH_LONG).show()
            activity.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + activity.packageName)))
            return
        }
        val installIntent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(apkUri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        activity.startActivity(installIntent)
        prefs.edit().remove(KEY_DOWNLOAD_ID).remove(KEY_DOWNLOAD_NAME).apply()
    }

    companion object {
        private const val RELEASES_URL = "https://api.github.com/repos/trades84/Bot_Stockity-/releases?per_page=20"
        private const val KEY_DOWNLOAD_ID = "download_id"
        private const val KEY_DOWNLOAD_NAME = "download_name"
    }
}
