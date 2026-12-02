package com.eggbert.eggclock

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.location.LocationManager
import android.provider.CalendarContract
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

object Movies {

    fun hasPermission(c: Context) =
        c.checkSelfPermission(Manifest.permission.READ_CALENDAR) == PackageManager.PERMISSION_GRANTED

    private val amc = Regex("""\bAMC\b""", RegexOption.IGNORE_CASE)
    private val seatRx = Regex("""Seats?\s*(?:#|:)?\s*([A-Z]{1,2}\s?-?\d{1,3}(?:\s*(?:,|&|and|-|–)\s*[A-Z]{0,2}\s?\d{1,3})*)""", RegexOption.IGNORE_CASE)

    /** Upcoming AMC reservations from the calendars on this phone. */
    fun load(c: Context, now: Long = System.currentTimeMillis()): List<Entry> {
        if (!hasPermission(c)) return emptyList()
        val uri = CalendarContract.Instances.CONTENT_URI.buildUpon().also {
            ContentUris.appendId(it, now - 4 * 3_600_000L)
            ContentUris.appendId(it, now + 120L * 86_400_000L)
        }.build()
        val proj = arrayOf(
            CalendarContract.Instances.EVENT_ID, CalendarContract.Instances.TITLE,
            CalendarContract.Instances.BEGIN, CalendarContract.Instances.END,
            CalendarContract.Instances.EVENT_LOCATION, CalendarContract.Instances.DESCRIPTION,
        )
        val out = ArrayList<Entry>()
        try {
            c.contentResolver.query(uri, proj, null, null, CalendarContract.Instances.BEGIN + " ASC")?.use { cur ->
                while (cur.moveToNext()) {
                    val title = cur.getString(1) ?: ""
                    val begin = cur.getLong(2); val end = cur.getLong(3)
                    val loc = cur.getString(4) ?: ""
                    val desc = cur.getString(5) ?: ""
                    if (!(amc.containsMatchIn(loc) || amc.containsMatchIn(title) || amc.containsMatchIn(desc))) continue
                    // Keep showing a movie until it ends (or 3h after start if no end)
                    val realEnd = if (end > begin) end else begin + 3 * 3_600_000L
                    if (realEnd < now) continue
                    out.add(Entry(cleanTitle(title), begin, realEnd, false, theater(loc, title, desc), seats(desc + "\n" + title), cur.getLong(0)))
                }
            }
        } catch (e: Throwable) { /* calendar unavailable */ }
        return out.distinctBy { it.title + it.start }
    }

    private fun cleanTitle(t: String): String {
        var s = t.trim()
        s = s.replace(Regex("""^(Movie|Showtime|Tickets?)\s*[:\-–]\s*""", RegexOption.IGNORE_CASE), "")
        s = s.replace(Regex("""\s+(at|@|[-–|])\s+AMC\b.*$""", RegexOption.IGNORE_CASE), "")
        return s.ifBlank { t }
    }

    private fun theater(loc: String, title: String, desc: String): String {
        val src = listOf(loc, title, desc).firstOrNull { amc.containsMatchIn(it) } ?: return ""
        val m = Regex("""AMC[^,\n|]*""", RegexOption.IGNORE_CASE).find(src) ?: return ""
        return m.value.trim().replace(Regex("""\s+"""), " ").take(28)
    }

    private fun seats(text: String): String {
        val m = seatRx.find(text) ?: return ""
        return m.groupValues[1].replace(Regex("""\s+"""), " ").trim().uppercase().replace(" AND ", ", ")
    }

    fun openIntent(id: Long, begin: Long, end: Long) =
        android.content.Intent(android.content.Intent.ACTION_VIEW)
            .setData(ContentUris.withAppendedId(CalendarContract.Events.CONTENT_URI, id))
            .putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, begin)
            .putExtra(CalendarContract.EXTRA_EVENT_END_TIME, end)
            .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
}

object Weather {

    fun refresh(c: Context, store: Store) {
        updateLocation(c, store)
        val url = URL("https://api.open-meteo.com/v1/forecast?latitude=%.3f&longitude=%.3f&current=temperature_2m,weather_code,is_day&temperature_unit=fahrenheit"
            .format(java.util.Locale.US, store.lat, store.lon))
        val conn = url.openConnection() as HttpURLConnection
        conn.connectTimeout = 10000; conn.readTimeout = 10000
        val body = conn.inputStream.bufferedReader().use { it.readText() }
        val cur = JSONObject(body).getJSONObject("current")
        val temp = Math.round(cur.getDouble("temperature_2m"))
        val icon = glyph(cur.getInt("weather_code"), cur.optInt("is_day", 1) == 1)
        store.weatherText = "$icon $temp°F"
        store.weatherAt = System.currentTimeMillis()
    }

    private fun updateLocation(c: Context, store: Store) {
        if (c.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) != PackageManager.PERMISSION_GRANTED) return
        try {
            val lm = c.getSystemService(LocationManager::class.java)
            val loc = listOf(LocationManager.NETWORK_PROVIDER, LocationManager.PASSIVE_PROVIDER, LocationManager.FUSED_PROVIDER)
                .mapNotNull { runCatching { lm.getLastKnownLocation(it) }.getOrNull() }
                .maxByOrNull { it.time }
            if (loc != null) { store.lat = loc.latitude; store.lon = loc.longitude }
        } catch (e: SecurityException) { }
    }

    // Text-style glyphs (︎ keeps them from turning into colour emoji)
    private fun glyph(code: Int, day: Boolean): String {
        val t = "︎"
        return when (code) {
            0 -> if (day) "☀$t" else "☾"
            1, 2 -> if (day) "☀$t" else "☾"
            3 -> "☁$t"
            45, 48 -> "≋"
            in 51..67, in 80..82 -> "☂$t"
            in 71..77, 85, 86 -> "❄$t"
            in 95..99 -> "ϟ"
            else -> "☁$t"
        }
    }
}
