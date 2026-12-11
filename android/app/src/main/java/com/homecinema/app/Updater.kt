package com.homecinema.app

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.Log
import android.widget.Toast
import androidx.core.content.FileProvider
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/** Checks the latest GitHub release and installs a newer APK. */
class Updater(private val activity: Activity) {
    private val main = Handler(Looper.getMainLooper())
    private var pendingApk: File? = null

    fun checkInBackground() {
        Thread {
            try {
                val rel = fetchJson("https://api.github.com/repos/${BuildConfig.GH_REPO}/releases/latest") ?: return@Thread
                val tag = rel.optString("tag_name").removePrefix("v")
                if (tag.isEmpty() || compare(tag, BuildConfig.VERSION_NAME) <= 0) return@Thread
                val assets = rel.optJSONArray("assets") ?: return@Thread
                var apkUrl: String? = null
                for (i in 0 until assets.length()) {
                    val a = assets.getJSONObject(i)
                    if (a.optString("name").endsWith(".apk")) { apkUrl = a.optString("browser_download_url"); break }
                }
                val url = apkUrl ?: return@Thread
                main.post { askToUpdate(tag, url) }
            } catch (e: Exception) {
                Log.w("HomeCinema", "Update check failed: ${e.message}")
            }
        }.start()
    }

    private fun askToUpdate(version: String, url: String) {
        if (activity.isFinishing) return
        AlertDialog.Builder(activity)
            .setTitle("Update available")
            .setMessage("Home Cinema $version is available. Download and install it now?")
            .setPositiveButton("Update") { _, _ -> download(url) }
            .setNegativeButton("Later", null)
            .show()
    }

    private fun download(url: String) {
        val progress = AlertDialog.Builder(activity)
            .setTitle("Downloading update")
            .setMessage("Starting…")
            .setCancelable(false)
            .show()
        Thread {
            try {
                val dir = if (Build.VERSION.SDK_INT >= 24) File(activity.cacheDir, "updates")
                          else File(activity.getExternalFilesDir(null), "updates")
                dir.mkdirs()
                val out = File(dir, "HomeCinema-update.apk")
                val conn = open(url)
                val total = conn.contentLength
                conn.inputStream.use { input ->
                    out.outputStream().use { output ->
                        val buf = ByteArray(64 * 1024)
                        var done = 0L
                        var lastPct = -1
                        while (true) {
                            val n = input.read(buf)
                            if (n < 0) break
                            output.write(buf, 0, n)
                            done += n
                            if (total > 0) {
                                val pct = (done * 100 / total).toInt()
                                if (pct != lastPct) { lastPct = pct; main.post { progress.setMessage("$pct%") } }
                            }
                        }
                    }
                }
                conn.disconnect()
                if (Build.VERSION.SDK_INT < 24) out.setReadable(true, false)
                main.post { progress.dismiss(); install(out) }
            } catch (e: Exception) {
                Log.w("HomeCinema", "Update download failed", e)
                main.post {
                    progress.dismiss()
                    Toast.makeText(activity, "Update download failed", Toast.LENGTH_LONG).show()
                }
            }
        }.start()
    }

    /** Called from onResume: continue an install after the user allowed unknown apps. */
    fun resumePendingInstall() {
        val apk = pendingApk ?: return
        if (Build.VERSION.SDK_INT >= 26 && !activity.packageManager.canRequestPackageInstalls()) return
        pendingApk = null
        install(apk)
    }

    private fun install(apk: File) {
        if (Build.VERSION.SDK_INT >= 26 && !activity.packageManager.canRequestPackageInstalls()) {
            pendingApk = apk
            Toast.makeText(activity, "Allow Home Cinema to install apps, then go back", Toast.LENGTH_LONG).show()
            try {
                activity.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:${activity.packageName}")))
            } catch (e: Exception) {
                activity.startActivity(Intent(Settings.ACTION_SECURITY_SETTINGS))
            }
            return
        }
        val intent = Intent(Intent.ACTION_VIEW)
        if (Build.VERSION.SDK_INT >= 24) {
            val uri = FileProvider.getUriForFile(activity, "${activity.packageName}.updates", apk)
            intent.setDataAndType(uri, "application/vnd.android.package-archive")
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        } else {
            intent.setDataAndType(Uri.fromFile(apk), "application/vnd.android.package-archive")
        }
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            activity.startActivity(intent)
        } catch (e: Exception) {
            Toast.makeText(activity, "Couldn't open the installer", Toast.LENGTH_LONG).show()
        }
    }

    private fun open(url: String): HttpURLConnection {
        var current = url
        repeat(5) {
            val c = URL(current).openConnection() as HttpURLConnection
            c.instanceFollowRedirects = false
            c.connectTimeout = 15000
            c.readTimeout = 30000
            c.setRequestProperty("User-Agent", "HomeCinema-Android")
            c.setRequestProperty("Accept", "application/vnd.github+json, application/octet-stream")
            val code = c.responseCode
            if (code in 300..399) {
                val loc = c.getHeaderField("Location") ?: throw IllegalStateException("redirect without location")
                c.disconnect()
                current = URL(URL(current), loc).toString()
            } else if (code in 200..299) {
                return c
            } else {
                c.disconnect()
                throw IllegalStateException("HTTP $code")
            }
        }
        throw IllegalStateException("too many redirects")
    }

    private fun fetchJson(url: String): JSONObject? {
        val c = open(url)
        return try { JSONObject(c.inputStream.bufferedReader().use { it.readText() }) } finally { c.disconnect() }
    }

    private fun compare(a: String, b: String): Int {
        val pa = a.split("-")[0].split(".").map { it.toIntOrNull() ?: 0 }
        val pb = b.split("-")[0].split(".").map { it.toIntOrNull() ?: 0 }
        for (i in 0 until 3) {
            val x = pa.getOrElse(i) { 0 }; val y = pb.getOrElse(i) { 0 }
            if (x != y) return if (x > y) 1 else -1
        }
        return 0
    }
}
