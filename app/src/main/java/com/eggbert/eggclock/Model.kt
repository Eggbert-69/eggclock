package com.eggbert.eggclock

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

data class Entry(
    val title: String,
    val start: Long,
    val end: Long,
    val allDay: Boolean = false,
    val place: String = "",
    val seats: String = "",
    val eventId: Long = -1,
) {
    fun toJson(): JSONObject = JSONObject()
        .put("t", title).put("s", start).put("e", end).put("a", allDay)
        .put("p", place).put("st", seats).put("id", eventId)

    companion object {
        fun fromJson(o: JSONObject) = Entry(
            o.optString("t"), o.optLong("s"), o.optLong("e"), o.optBoolean("a"),
            o.optString("p"), o.optString("st"), o.optLong("id", -1),
        )
    }
}

/** Small wrapper around SharedPreferences for settings and cached data. */
class Store(context: Context) {
    private val p = context.applicationContext.getSharedPreferences("eggclock", Context.MODE_PRIVATE)

    var icsUrl: String
        get() = p.getString("ics_url", "") ?: ""
        set(v) { p.edit().putString("ics_url", v.trim()).commit() }

    var work: List<Entry>
        get() = readList("work")
        set(v) = writeList("work", v)

    var workSyncedAt: Long
        get() = p.getLong("work_synced", 0)
        set(v) = p.edit().putLong("work_synced", v).apply()

    var workError: String
        get() = p.getString("work_error", "") ?: ""
        set(v) = p.edit().putString("work_error", v).apply()

    var weatherText: String
        get() = p.getString("weather", "") ?: ""
        set(v) = p.edit().putString("weather", v).apply()

    var weatherAt: Long
        get() = p.getLong("weather_at", 0)
        set(v) = p.edit().putLong("weather_at", v).apply()

    var lat: Double
        get() = p.getFloat("lat", 34.7541f).toDouble()   // Jacksonville, NC fallback
        set(v) = p.edit().putFloat("lat", v.toFloat()).apply()

    var lon: Double
        get() = p.getFloat("lon", -77.4302f).toDouble()
        set(v) = p.edit().putFloat("lon", v.toFloat()).apply()

    val lastError: String get() = p.getString("last_error", "") ?: ""
    fun clearError() { p.edit().remove("last_error").commit() }

    private fun readList(key: String): List<Entry> = try {
        val arr = JSONArray(p.getString(key, "[]"))
        (0 until arr.length()).map { Entry.fromJson(arr.getJSONObject(it)) }
    } catch (e: Exception) { emptyList() }

    private fun writeList(key: String, list: List<Entry>) {
        val arr = JSONArray(); list.forEach { arr.put(it.toJson()) }
        p.edit().putString(key, arr.toString()).apply()
    }
}
