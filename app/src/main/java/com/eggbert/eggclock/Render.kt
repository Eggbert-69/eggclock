package com.eggbert.eggclock

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.provider.AlarmClock
import android.util.SizeF
import android.view.View
import android.widget.RemoteViews
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

object Render {

    fun updateAll(c: Context) {
        val mgr = AppWidgetManager.getInstance(c)
        val ids = mgr.getAppWidgetIds(ComponentName(c, ClockWidget::class.java))
        if (ids.isEmpty()) return
        val views = try { build(c) } catch (e: Throwable) {
            App.record(c, e)
            try { simple(c) } catch (e2: Throwable) { App.record(c, e2); return }
        }
        ids.forEach { id ->
            try { mgr.updateAppWidget(id, views) } catch (e: Throwable) { App.record(c, e) }
        }
    }

    fun build(c: Context): RemoteViews {
        val store = Store(c)
        val now = System.currentTimeMillis()
        val work = store.work.filter { it.end > now }
        val movies = Movies.load(c, now)
        return RemoteViews(mapOf(
            SizeF(100f, 50f) to compact(c, work, movies, now),
            SizeF(180f, 140f) to full(c, store, work, movies, now),
        ))
    }

    /** Bare-bones fallback if something in the full build fails. */
    private fun simple(c: Context) = RemoteViews(c.packageName, R.layout.widget_compact).also {
        it.setTextViewText(R.id.next_line, "Something went wrong · open Eggclock")
        it.setOnClickPendingIntent(R.id.next_line, settingsIntent(c))
    }

    // ---------- shared bits ----------

    private val zone get() = ZoneId.systemDefault()

    private fun dayLabel(ms: Long): String {
        val day = Instant.ofEpochMilli(ms).atZone(zone).toLocalDate()
        val today = LocalDate.now(zone)
        return when (day) {
            today -> "Today"
            today.plusDays(1) -> "Tomorrow"
            else -> day.format(DateTimeFormatter.ofPattern("EEE MMM d", Locale.US))
        }
    }

    private fun shortDate(ms: Long) =
        Instant.ofEpochMilli(ms).atZone(zone).format(DateTimeFormatter.ofPattern("MMM d", Locale.US))

    /** 10a, 10:30a, 6p */
    fun time(ms: Long): String {
        val t = Instant.ofEpochMilli(ms).atZone(zone)
        val h = if (t.hour % 12 == 0) 12 else t.hour % 12
        val ap = if (t.hour < 12) "a" else "p"
        return if (t.minute == 0) "$h$ap" else "$h:%02d$ap".format(t.minute)
    }

    private fun shiftLine(e: Entry, now: Long): Pair<String, String> {
        val title = if (e.start <= now) "Now" else dayLabel(e.start)
        val hours = if (e.start <= now) "until ${time(e.end)}"
        else if (e.allDay) "all day"
        else "${time(e.start)}–${time(e.end)}"
        val name = if (e.title.trim().equals("work", true) || e.title.trim().equals("shift", true)) "" else e.title
        val detail = listOf(hours, name, e.place).filter { it.isNotBlank() }.joinToString(" · ")
        return title to detail
    }

    private fun movieLine(e: Entry): Pair<String, String> {
        val day = dayLabel(e.start).let { if (it == "Today" || it == "Tomorrow") it else shortDate(e.start) }
        val title = e.title
        val detail = listOf("$day ${time(e.start)}", e.place, if (e.seats.isNotBlank()) "Seats ${e.seats}" else "")
            .filter { it.isNotBlank() }.joinToString(" · ")
        return title to detail
    }

    private fun refreshIntent(c: Context): PendingIntent =
        PendingIntent.getBroadcast(c, 1,
            Intent(c, ClockWidget::class.java).setAction(ClockWidget.ACTION_REFRESH),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    private fun settingsIntent(c: Context): PendingIntent =
        PendingIntent.getActivity(c, 2,
            Intent(c, SettingsActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE)

    private fun alarmsIntent(c: Context): PendingIntent =
        PendingIntent.getActivity(c, 3,
            Intent(AlarmClock.ACTION_SHOW_ALARMS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE)

    private fun eventIntent(c: Context, e: Entry, slot: Int): PendingIntent =
        PendingIntent.getActivity(c, 100 + slot, Movies.openIntent(e.eventId, e.start, e.end),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    // ---------- unfolded layout ----------

    private fun full(c: Context, store: Store, work: List<Entry>, movies: List<Entry>, now: Long): RemoteViews {
        val v = RemoteViews(c.packageName, R.layout.widget_full)
        v.setOnClickPendingIntent(R.id.clock, alarmsIntent(c))
        v.setOnClickPendingIntent(R.id.date_row, refreshIntent(c))
        v.setOnClickPendingIntent(R.id.updated, refreshIntent(c))
        v.setTextViewText(R.id.weather, store.weatherText)

        // Work
        val workRows = listOf(R.id.work_1, R.id.work_2)
        val workTitles = listOf(R.id.work_1_title, R.id.work_2_title)
        val workDetails = listOf(R.id.work_1_detail, R.id.work_2_detail)
        workRows.forEachIndexed { i, row ->
            val e = work.getOrNull(i)
            v.setViewVisibility(row, if (e == null) View.GONE else View.VISIBLE)
            if (e != null) {
                val (t, d) = shiftLine(e, now)
                v.setTextViewText(workTitles[i], t); v.setTextViewText(workDetails[i], d)
                v.setViewVisibility(workDetails[i], if (d.isBlank()) View.GONE else View.VISIBLE)
                v.setOnClickPendingIntent(row, refreshIntent(c))
            }
        }
        val workMsg = when {
            store.icsUrl.isBlank() -> "Tap to add your work calendar link"
            work.isEmpty() && store.workError.isNotBlank() -> "Couldn't sync · tap to retry"
            work.isEmpty() -> "No upcoming shifts"
            else -> null
        }
        v.setViewVisibility(R.id.work_empty, if (workMsg == null) View.GONE else View.VISIBLE)
        if (workMsg != null) {
            v.setTextViewText(R.id.work_empty, workMsg)
            v.setOnClickPendingIntent(R.id.work_empty,
                if (store.icsUrl.isBlank()) settingsIntent(c) else refreshIntent(c))
        }

        // Movies
        val movieRows = listOf(R.id.movie_1, R.id.movie_2, R.id.movie_3)
        val movieTitles = listOf(R.id.movie_1_title, R.id.movie_2_title, R.id.movie_3_title)
        val movieDetails = listOf(R.id.movie_1_detail, R.id.movie_2_detail, R.id.movie_3_detail)
        movieRows.forEachIndexed { i, row ->
            val e = movies.getOrNull(i)
            v.setViewVisibility(row, if (e == null) View.GONE else View.VISIBLE)
            if (e != null) {
                val (t, d) = movieLine(e)
                v.setTextViewText(movieTitles[i], t); v.setTextViewText(movieDetails[i], d)
                v.setOnClickPendingIntent(row, eventIntent(c, e, i))
            }
        }
        val movieMsg = when {
            !Movies.hasPermission(c) -> "Tap to allow calendar access"
            movies.isEmpty() -> "No reservations yet"
            else -> null
        }
        v.setViewVisibility(R.id.movie_empty, if (movieMsg == null) View.GONE else View.VISIBLE)
        if (movieMsg != null) {
            v.setTextViewText(R.id.movie_empty, movieMsg)
            v.setOnClickPendingIntent(R.id.movie_empty, settingsIntent(c))
        }

        val synced = store.workSyncedAt
        val update = try { Updater.available(c) } catch (_: Throwable) { null }
        if (update != null) {
            v.setTextViewText(R.id.updated, "⬆ update ready · tap")
            v.setOnClickPendingIntent(R.id.updated, settingsIntent(c))
        } else {
            v.setTextViewText(R.id.updated, if (synced > 0) "synced ${time(synced)}  ↻" else "↻")
        }
        return v
    }

    // ---------- cover screen / small layout ----------

    private fun compact(c: Context, work: List<Entry>, movies: List<Entry>, now: Long): RemoteViews {
        val v = RemoteViews(c.packageName, R.layout.widget_compact)
        v.setOnClickPendingIntent(R.id.clock, alarmsIntent(c))
        val shift = work.firstOrNull()
        val movie = movies.firstOrNull()
        val next = listOfNotNull(shift, movie).minByOrNull { it.start }
        val text = when {
            next == null -> ""
            next === shift -> shiftLine(next, now).let { "Work · ${it.first} · ${it.second}" }
            else -> {
                val day = dayLabel(next.start).let { if (it == "Today" || it == "Tomorrow") it else shortDate(next.start) }
                "$day ${time(next.start)} · ${next.title}"
            }
        }
        v.setTextViewText(R.id.next_line, text)
        if (next != null && next !== shift) v.setOnClickPendingIntent(R.id.next_line, eventIntent(c, next, 9))
        else v.setOnClickPendingIntent(R.id.next_line, refreshIntent(c))
        return v
    }
}
