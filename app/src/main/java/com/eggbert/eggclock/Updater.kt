package com.eggbert.eggclock

import android.app.DownloadManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Environment
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/** Checks GitHub releases for a newer Eggclock build and installs it. */
object Updater {
    private const val API = "https://api.github.com/repos/Eggbert-69/eggclock/releases/latest"
    private const val PREFS = "eggclock_update"

    data class Release(val build: Long, val name: String, val apkUrl: String, val notes: String)

    fun installedBuild(c: Context): Long =
        c.packageManager.getPackageInfo(c.packageName, 0).longVersionCode

    /** Hits GitHub at most every [minGapMs]; returns the newer release if there is one. */
    fun check(c: Context, minGapMs: Long = 6 * 3_600_000L): Release? {
        val p = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val now = System.currentTimeMillis()
        if (now - p.getLong("checked_at", 0) >= minGapMs) {
            try {
                val conn = URL(API).openConnection() as HttpURLConnection
                conn.connectTimeout = 10000; conn.readTimeout = 10000
                conn.setRequestProperty("Accept", "application/vnd.github+json")
                conn.setRequestProperty("User-Agent", "Eggclock")
                if (conn.responseCode == 200) {
                    val o = JSONObject(conn.inputStream.bufferedReader().use { it.readText() })
                    val tag = o.optString("tag_name")
                    val build = Regex("""build(\d+)""").find(tag)?.groupValues?.get(1)?.toLongOrNull() ?: 0L
                    val assets = o.optJSONArray("assets")
                    var apk = ""
                    if (assets != null) for (i in 0 until assets.length()) {
                        val a = assets.getJSONObject(i)
                        if (a.optString("name").endsWith(".apk")) { apk = a.optString("browser_download_url"); break }
                    }
                    p.edit().putLong("checked_at", now).putLong("build", build)
                        .putString("name", o.optString("name", tag)).putString("apk", apk)
                        .putString("notes", o.optString("body", "")).apply()
                }
            } catch (_: Throwable) { }
        }
        return available(c)
    }

    /** Cached result, no network. */
    fun available(c: Context): Release? {
        val p = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val build = p.getLong("build", 0)
        val apk = p.getString("apk", "") ?: ""
        if (build <= installedBuild(c) || apk.isBlank()) return null
        return Release(build, p.getString("name", "") ?: "", apk, p.getString("notes", "") ?: "")
    }

    fun canInstall(c: Context) = c.packageManager.canRequestPackageInstalls()

    fun installPermissionIntent(c: Context) =
        Intent(android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + c.packageName))

    /** Starts the download; returns the DownloadManager id. */
    fun download(c: Context, r: Release): Long {
        val dir = c.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)
        File(dir, "Eggclock-update.apk").delete()
        val req = DownloadManager.Request(Uri.parse(r.apkUrl))
            .setTitle("Eggclock update")
            .setDescription(r.name)
            .setMimeType("application/vnd.android.package-archive")
            .setDestinationInExternalFilesDir(c, Environment.DIRECTORY_DOWNLOADS, "Eggclock-update.apk")
            .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE)
        return c.getSystemService(DownloadManager::class.java).enqueue(req)
    }

    /** Opens the system installer for a finished download. */
    fun install(c: Context, downloadId: Long): Boolean {
        val dm = c.getSystemService(DownloadManager::class.java)
        val uri = dm.getUriForDownloadedFile(downloadId) ?: return false
        c.startActivity(Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri, "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK))
        return true
    }
}
