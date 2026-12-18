package io.github.oldmatex.taletally

import android.app.Activity
import android.appwidget.AppWidgetManager
import android.content.Intent
import android.os.Bundle
import android.widget.Button
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import io.github.oldmatex.taletally.data.Settings
import io.github.oldmatex.taletally.widget.ClockDraw

/** Asked when a clock widget is added. */
class ClockConfigActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val id = intent?.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
            ?: AppWidgetManager.INVALID_APPWIDGET_ID
        setResult(RESULT_CANCELED, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id))
        if (id == AppWidgetManager.INVALID_APPWIDGET_ID) { finish(); return }
        val settings = Settings(applicationContext)
        val cur = settings.clockOptions(id)
        val d = resources.displayMetrics.density
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding((16 * d).toInt(), (16 * d).toInt(), (16 * d).toInt(), (16 * d).toInt()) }
        val h24 = CheckBox(this).apply { text = "24-hour clock (off = am/pm)"; isChecked = cur.hour24 }
        val date = CheckBox(this).apply { text = "Show the date underneath"; isChecked = cur.date }
        val status = CheckBox(this).apply { text = "Show Wi-Fi, Bluetooth, charging and battery %"; isChecked = cur.status }
        col.addView(h24); col.addView(date); col.addView(status)
        val group = RadioGroup(this).apply { orientation = RadioGroup.VERTICAL }
        val names = listOf("Align left", "Align centre", "Align right")
        val buttons = names.mapIndexed { i, n -> RadioButton(this).apply { text = n; this.id = 9000 + i; isChecked = cur.align == i } }
        buttons.forEach { group.addView(it) }
        col.addView(group)
        col.addView(Button(this).apply {
            text = "OK"
            setOnClickListener {
                settings.setClockOptions(id, Settings.ClockOptions(h24.isChecked, date.isChecked, status.isChecked, buttons.indexOfFirst { it.isChecked }.let { if (it < 0) 1 else it }))
                val app = applicationContext
                Thread { ClockDraw.update(app, intArrayOf(id)) }.start()
                setResult(RESULT_OK, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id))
                finish()
            }
        })
        setContentView(col)
    }
}
