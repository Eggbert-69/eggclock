package com.eggbert.eggclock

import android.Manifest
import android.app.Activity
import android.appwidget.AppWidgetManager
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

class SettingsActivity : Activity() {

    private lateinit var store: Store
    private lateinit var status: TextView
    private lateinit var linkField: EditText
    private lateinit var calBtn: Button
    private lateinit var locBtn: Button
    private lateinit var errorBox: TextView
    private lateinit var copyBtn: Button
    private lateinit var clearBtn: Button
    private var widgetId = AppWidgetManager.INVALID_APPWIDGET_ID

    private val mono = Typeface.MONOSPACE
    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        store = Store(this)
        widgetId = intent?.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
            ?: AppWidgetManager.INVALID_APPWIDGET_ID
        if (widgetId != AppWidgetManager.INVALID_APPWIDGET_ID) {
            setResult(RESULT_OK, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId))
        }

        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(24), dp(48), dp(24), dp(32))
        }
        col.addView(text("Eggclock", 30f, bold = true))
        col.addView(text("Clock, work shifts and AMC movies for your home screen.", 14f, soft = true).also { it.setPadding(0, dp(4), 0, dp(24)) })

        col.addView(text("WORK CALENDAR LINK", 12f, bold = true, soft = true))
        col.addView(text("On your iPhone: Calendar › Calendars › ⓘ next to your work calendar › turn on Public Calendar › Share Link. Paste it here.", 13f, soft = true).also { it.setPadding(0, dp(4), 0, dp(8)) })
        linkField = EditText(this).apply {
            hint = "webcal://p00-caldav.icloud.com/…"
            setText(store.icsUrl)
            typeface = mono; textSize = 14f
            inputType = InputType.TYPE_TEXT_VARIATION_URI or InputType.TYPE_CLASS_TEXT
            setSingleLine(true)
        }
        col.addView(linkField, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        col.addView(button("Save link & sync") {
            val raw = linkField.text.toString()
            val link = Regex("""(webcal|https?)://\S+""", RegexOption.IGNORE_CASE).find(raw)?.value ?: raw.trim()
            store.icsUrl = link
            linkField.setText(link)
            android.widget.Toast.makeText(this, if (link.isBlank()) "Link cleared" else "Link saved", android.widget.Toast.LENGTH_SHORT).show()
            sync()
        })

        col.addView(text("PERMISSIONS", 12f, bold = true, soft = true).also { it.setPadding(0, dp(28), 0, dp(4)) })
        calBtn = button("Allow calendar (for AMC movies)") {
            requestPermissions(arrayOf(Manifest.permission.READ_CALENDAR), 1)
        }
        col.addView(calBtn)
        locBtn = button("Allow approximate location (for weather)") {
            requestPermissions(arrayOf(Manifest.permission.ACCESS_COARSE_LOCATION), 2)
        }
        col.addView(locBtn)

        col.addView(text("STATUS", 12f, bold = true, soft = true).also { it.setPadding(0, dp(28), 0, dp(4)) })
        status = text("", 13f)
        col.addView(status)
        col.addView(button("Refresh now") { sync() })

        errorBox = text("", 11f, soft = true).also { it.setPadding(0, dp(20), 0, dp(4)); it.setTextIsSelectable(true) }
        col.addView(errorBox)
        copyBtn = button("Copy error for Claude") {
            val cm = getSystemService(android.content.ClipboardManager::class.java)
            cm.setPrimaryClip(android.content.ClipData.newPlainText("Eggclock error", store.lastError))
            android.widget.Toast.makeText(this, "Copied", android.widget.Toast.LENGTH_SHORT).show()
        }
        col.addView(copyBtn)
        clearBtn = button("Clear error") { store.clearError(); updateStatus() }
        col.addView(clearBtn)

        col.addView(text("Tip: long-press your home screen › Widgets › Eggclock. Tap the date or ↻ on the widget to refresh, tap a movie to open it.", 12f, soft = true).also { it.setPadding(0, dp(28), 0, 0) })

        setContentView(ScrollView(this).apply {
            setBackgroundColor(Color.parseColor("#111111"))
            addView(col)
        })
    }

    override fun onResume() {
        super.onResume()
        safe(this) { updateStatus() }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        safe(this) { Jobs.scheduleAll(this) }
        sync()
    }

    private fun sync() {
        status.text = "Syncing…"
        Thread {
            Refresher.run(this)
            runOnUiThread { safe(this) { updateStatus() } }
        }.start()
        safe(this) { Jobs.scheduleAll(this) }
    }

    private fun updateStatus() {
        val cal = checkSelfPermission(Manifest.permission.READ_CALENDAR) == PackageManager.PERMISSION_GRANTED
        val loc = checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
        calBtn.text = if (cal) "✓ Calendar allowed" else "Allow calendar (for AMC movies)"
        calBtn.isEnabled = !cal
        locBtn.text = if (loc) "✓ Location allowed" else "Allow approximate location (for weather)"
        locBtn.isEnabled = !loc

        val fmt = DateTimeFormatter.ofPattern("MMM d, h:mm a", Locale.US)
        val lines = mutableListOf<String>()
        lines += when {
            store.icsUrl.isBlank() -> "Work: no link yet"
            store.workError.isNotBlank() -> "Work: couldn't sync — ${store.workError}"
            store.workSyncedAt > 0 -> "Work: ${store.work.size} upcoming · synced " +
                Instant.ofEpochMilli(store.workSyncedAt).atZone(ZoneId.systemDefault()).format(fmt)
            else -> "Work: not synced yet"
        }
        lines += if (cal) "Movies: ${Movies.load(this).size} upcoming AMC reservations" else "Movies: calendar not allowed"
        lines += if (store.weatherText.isNotBlank()) "Weather: ${store.weatherText}" else "Weather: waiting"
        status.text = lines.joinToString("\n")

        val err = store.lastError
        val hasErr = err.isNotBlank()
        errorBox.text = if (hasErr) "LAST ERROR\n" + err.lineSequence().take(8).joinToString("\n") else ""
        errorBox.visibility = if (hasErr) android.view.View.VISIBLE else android.view.View.GONE
        copyBtn.visibility = errorBox.visibility
        clearBtn.visibility = errorBox.visibility
    }

    private fun text(s: String, size: Float, bold: Boolean = false, soft: Boolean = false) = TextView(this).apply {
        text = s; textSize = size; typeface = if (bold) Typeface.create(mono, Typeface.BOLD) else mono
        setTextColor(if (soft) Color.parseColor("#C9BDAE") else Color.WHITE)
        setLineSpacing(0f, 1.15f)
    }

    private fun button(label: String, onClick: () -> Unit) = Button(this).apply {
        text = label; isAllCaps = false; typeface = mono; textSize = 14f
        setTextColor(Color.WHITE); gravity = Gravity.CENTER
        background = GradientDrawable().apply {
            cornerRadius = dp(22).toFloat(); setColor(Color.parseColor("#33E9DECF")); setStroke(dp(1), Color.parseColor("#44FFFFFF"))
        }
        layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, dp(48)).apply { topMargin = dp(10) }
        setOnClickListener { onClick() }
    }
}
