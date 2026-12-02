package com.eggbert.eggclock

import android.app.Application
import android.content.Context

/** Records any crash so the settings screen can show it. */
class App : Application() {
    override fun onCreate() {
        super.onCreate()
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            record(this, e)
            previous?.uncaughtException(t, e)
        }
    }

    companion object {
        fun record(c: Context, e: Throwable) {
            try {
                c.getSharedPreferences("eggclock", Context.MODE_PRIVATE).edit()
                    .putString("last_error", android.util.Log.getStackTraceString(e).take(4000))
                    .putLong("last_error_at", System.currentTimeMillis())
                    .commit()
            } catch (_: Throwable) { }
        }
    }
}
