package io.github.oldmatex.taletally

import android.app.Activity
import android.appwidget.AppWidgetManager
import android.content.Intent
import android.os.Bundle
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import io.github.oldmatex.taletally.data.Settings
import io.github.oldmatex.taletally.logic.Stats
import io.github.oldmatex.taletally.widget.StatsDraw

/** Asked when a reading stats widget is added: week, fortnight or month. */
class StatsConfigActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val id = intent?.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
            ?: AppWidgetManager.INVALID_APPWIDGET_ID
        setResult(RESULT_CANCELED, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id))
        if (id == AppWidgetManager.INVALID_APPWIDGET_ID) { finish(); return }
        val d = resources.displayMetrics.density
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding((16 * d).toInt(), (16 * d).toInt(), (16 * d).toInt(), (16 * d).toInt()) }
        col.addView(TextView(this).apply { text = "Show:"; textSize = 18f })
        for ((range, name) in listOf(
            Stats.RANGE_WEEK to "A week (7 days)",
            Stats.RANGE_FORTNIGHT to "A fortnight (2 x 7)",
            Stats.RANGE_MONTH to "A month",
        )) {
            col.addView(Button(this).apply {
                text = name
                setOnClickListener {
                    Settings(applicationContext).setWidgetRange(id, range)
                    val app = applicationContext
                    Thread { StatsDraw.update(app, intArrayOf(id), true) }.start()
                    setResult(RESULT_OK, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id))
                    finish()
                }
            })
        }
        setContentView(col)
    }
}
