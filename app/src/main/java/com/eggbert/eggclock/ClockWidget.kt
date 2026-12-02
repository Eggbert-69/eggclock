package com.eggbert.eggclock

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
import android.os.Bundle

class ClockWidget : AppWidgetProvider() {

    override fun onUpdate(c: Context, mgr: AppWidgetManager, ids: IntArray) {
        Render.updateAll(c)
        Jobs.scheduleAll(c)
        Jobs.refreshNow(c)
    }

    override fun onAppWidgetOptionsChanged(c: Context, mgr: AppWidgetManager, id: Int, opts: Bundle) {
        Render.updateAll(c)
    }

    override fun onEnabled(c: Context) { Jobs.scheduleAll(c); Jobs.refreshNow(c) }

    override fun onDisabled(c: Context) { Jobs.cancelAll(c) }

    override fun onReceive(c: Context, intent: Intent) {
        if (intent.action == ACTION_REFRESH) {
            val pending = goAsync()
            Thread {
                try { Refresher.run(c) } finally { pending.finish() }
            }.start()
            return
        }
        super.onReceive(c, intent)
    }

    companion object { const val ACTION_REFRESH = "com.eggbert.eggclock.REFRESH" }
}

class BootReceiver : android.content.BroadcastReceiver() {
    override fun onReceive(c: Context, intent: Intent) {
        Jobs.scheduleAll(c)
        Jobs.refreshNow(c)
    }
}
