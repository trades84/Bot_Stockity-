package com.trades84.botstockity

import android.app.Activity
import android.app.DownloadManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.Settings
import android.widget.Toast
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors

class UpdateManager(private val activity: Activity) {
    private val executor = Executors.newSingleThreadExecutor()
    private val prefs = activity.getSharedPreferences("app_updates", Context.MODE_PRIVATE)
    private var receiverRegistered = false

    private val downloadReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action != DownloadManager.ACTION_DOWNLOAD_COMPLETE) return
            val id = intent.getLongExtra(DownloadManager.EXTRA_DOWNLOAD_ID, -1L)
            if (id == prefs.getLong(KEY_DOWNLOAD_ID, -2L)) installDownloadedApk()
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

                // Jangan bergantung pada /releases/latest: urutan publikasi release
                // dapat membuat versi bernomor lebih rendah ditandai Latest.
                var release: JSONObject? = null
                var latestVersion = ""
                for (i in 0 until releases.length()) {
                    val candidate = releases.optJSONObject(i) ?: continue
                    if (candidate.optBoolean("draft", false) || candidate.optBoolean("prerelease", false)) continue
                    val candidateTag = candidate.optString("tag_name")
                    val candidateVersion = candidateTag.removePrefix("v").substringBefore("-")
                    if (candidateVersion.isBlank()) continue
                    if (release == null || compareVersions(candidateVersion, latestVersion) > 0) {
                        release = candidate
                        latestVersion = candidateVersion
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
                        android.app.AlertDialog.Builder(activity)
                            .setTitle("Pembaruan tersedia")
                            .setMessage("Versi $tag tersedia. Unduh dan pasang sekarang?")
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
            val request = DownloadManager.Request(Uri.parse(url))
                .setTitle("Pembaruan Bot Stockity")
                .setDescription("Mengunduh versi terbaru")
                .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                .setDestinationInExternalFilesDir(activity, Environment.DIRECTORY_DOWNLOADS, fileName)
                .setMimeType("application/vnd.android.package-archive")
            val manager = activity.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
            val id = manager.enqueue(request)
            prefs.edit().putLong(KEY_DOWNLOAD_ID, id).apply()
            Toast.makeText(activity, "Unduhan pembaruan dimulai", Toast.LENGTH_LONG).show()
        } catch (e: Exception) {
            Toast.makeText(activity, "Gagal mengunduh: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    fun installDownloadedApk() {
        val id = prefs.getLong(KEY_DOWNLOAD_ID, -1L)
        if (id < 0) return
        val manager = activity.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
        manager.query(DownloadManager.Query().setFilterById(id)).use { cursor ->
            if (!cursor.moveToFirst()) return
            val index = cursor.getColumnIndex(DownloadManager.COLUMN_STATUS)
            if (index < 0 || cursor.getInt(index) != DownloadManager.STATUS_SUCCESSFUL) return
            val apkUri = manager.getUriForDownloadedFile(id) ?: return
            if (Build.VERSION.SDK_INT >= 26 && !activity.packageManager.canRequestPackageInstalls()) {
                Toast.makeText(activity, "Izinkan Bot Stockity memasang pembaruan, lalu buka aplikasi lagi", Toast.LENGTH_LONG).show()
                activity.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + activity.packageName)))
                return
            }
            val installIntent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(apkUri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            activity.startActivity(installIntent)
            prefs.edit().remove(KEY_DOWNLOAD_ID).apply()
        }
    }

    companion object {
        private const val RELEASES_URL = "https://api.github.com/repos/trades84/Bot_Stockity-/releases?per_page=20"
        private const val KEY_DOWNLOAD_ID = "download_id"
    }
}