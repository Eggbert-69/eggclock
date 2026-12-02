package com.eggbert.eggclock

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.provider.CalendarContract

/** Pulls the work calendar + weather, then redraws the widget. */
object Refresher {
    private val lock = Any()

    fun run(c: Context) {
        try { runInner(c) } catch (e: Throwable) { App.record(c, e) }
    }

    private fun runInner(c: Context) = synchronized(lock) {
        val store = Store(c)
        val url = store.icsUrl
        if (url.isNotBlank()) {
            try {
                store.work = Ics.parse(Ics.fetch(url))
                store.workSyncedAt = System.currentTimeMillis()
                store.workError = ""
            } catch (e: Throwable) {
                store.workError = e.message ?: e.javaClass.simpleName
            }
        } else {
            store.work = emptyList()
        }
        if (System.currentTimeMillis() - store.weatherAt > 10 * 60_000L) {
            try { Weather.refresh(c, store) } catch (e: Throwable) { }
        }
        try { Updater.check(c) } catch (_: Throwable) { }
        Render.updateAll(c)
    }
}

object Jobs {
    private const val PERIODIC = 1
    private const val CALENDAR_CHANGED = 2
    private const val NOW = 3

    private fun js(c: Context) = c.getSystemService(JobScheduler::class.java)
    private fun cn(c: Context) = ComponentName(c, RefreshJob::class.java)

    fun scheduleAll(c: Context) {
        val s = js(c)
        if (s.getPendingJob(PERIODIC) == null) {
            s.schedule(JobInfo.Builder(PERIODIC, cn(c))
                .setPeriodic(15 * 60_000L, 5 * 60_000L)
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                .setPersisted(true)
                .build())
        }
        scheduleCalendarWatch(c)
    }

    /** Fires as soon as anything in the phone's calendar changes (new AMC tickets show right away). */
    fun scheduleCalendarWatch(c: Context) {
        if (!Movies.hasPermission(c)) return
        js(c).schedule(JobInfo.Builder(CALENDAR_CHANGED, cn(c))
            .addTriggerContentUri(JobInfo.TriggerContentUri(CalendarContract.CONTENT_URI,
                JobInfo.TriggerContentUri.FLAG_NOTIFY_FOR_DESCENDANTS))
            .setTriggerContentUpdateDelay(2_000)
            .setTriggerContentMaxDelay(30_000)
            .build())
    }

    fun refreshNow(c: Context) {
        js(c).schedule(JobInfo.Builder(NOW, cn(c))
            .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
            .setOverrideDeadline(60_000)
            .build())
    }

    fun cancelAll(c: Context) = js(c).cancelAll()

    fun isCalendarJob(id: Int) = id == CALENDAR_CHANGED
}

class RefreshJob : JobService() {
    override fun onStartJob(params: JobParameters): Boolean {
        Thread {
            try {
                try { if (Jobs.isCalendarJob(params.jobId)) {
                    Render.updateAll(this)           // movies are local; no network needed
                    Jobs.scheduleCalendarWatch(this) // content jobs are one-shot; re-arm
                } else {
                    Refresher.run(this)
                } } catch (e: Throwable) { App.record(this, e) }
            } finally {
                jobFinished(params, false)
            }
        }.start()
        return true
    }

    override fun onStopJob(params: JobParameters) = true
}
