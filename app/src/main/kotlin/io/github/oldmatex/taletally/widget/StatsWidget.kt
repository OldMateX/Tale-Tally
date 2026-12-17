package io.github.oldmatex.taletally.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.os.Bundle
import android.view.View
import android.widget.RemoteViews
import io.github.oldmatex.taletally.CalendarActivity
import io.github.oldmatex.taletally.R
import io.github.oldmatex.taletally.data.Importer
import io.github.oldmatex.taletally.data.Settings
import io.github.oldmatex.taletally.data.Store
import io.github.oldmatex.taletally.logic.Stats
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.ZoneId

/** The reading stats widget: a week, a fortnight or a month of squares. Tapping it opens the calendar. */
class StatsWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        val app = context.applicationContext
        val pending = goAsync()
        Thread {
            try { StatsDraw.update(app, appWidgetIds, true) } finally { pending.finish() }
        }.start()
    }

    override fun onAppWidgetOptionsChanged(context: Context, appWidgetManager: AppWidgetManager, appWidgetId: Int, newOptions: Bundle?) {
        val app = context.applicationContext
        val pending = goAsync()
        Thread {
            try { StatsDraw.update(app, intArrayOf(appWidgetId), false) } finally { pending.finish() }
        }.start()
    }

    override fun onDeleted(context: Context, appWidgetIds: IntArray) {
        val s = Settings(context.applicationContext)
        appWidgetIds.forEach { s.forgetWidget(it) }
    }
}

object StatsDraw {
    private val lock = Any()
    private val LIGHT = Color.rgb(0xBB, 0xBB, 0xBB)

    fun updateAll(ctx: Context, withImport: Boolean) {
        val ids = AppWidgetManager.getInstance(ctx).getAppWidgetIds(ComponentName(ctx, StatsWidget::class.java))
        update(ctx, ids, withImport)
    }

    fun update(ctx: Context, ids: IntArray, withImport: Boolean) {
        if (ids.isEmpty()) return
        val mgr = AppWidgetManager.getInstance(ctx)
        val settings = Settings(ctx)
        val first = DayOfWeek.of(settings.weekStart)
        val goal = settings.goalMinutes * 60L
        val zone = ZoneId.systemDefault()
        val today = LocalDate.now(zone)
        var totals: Map<String, Long> = emptyMap()
        var finished: Set<String> = emptySet()
        var message: String? = null
        synchronized(lock) {
            val store = Store.open(ctx)
            if (store == null) {
                message = "open Tale Tally"
            } else {
                store.use { s ->
                    if (withImport) {
                        try { Importer(ctx).run(s) } catch (e: RuntimeException) { message = "could not read data" }
                    }
                    totals = s.dayTotals(today.minusDays(70).toString(), today.toString())
                    finished = Stats.finishedDays(s.allItems(), zone)
                }
            }
        }
        val density = ctx.resources.displayMetrics.density
        for (id in ids) {
            val range = settings.widgetRange(id)
            val cells = Stats.grid(range, today, first, totals, finished)
            val rows = cells.size / 7
            val (wDp, hDp) = sizeDp(ctx, mgr, id)
            // Portrait and landscape report different widths, so each keeps its own starting width.
            val key = if (ctx.resources.configuration.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE) id + 1_000_000 else id
            var base = settings.widgetBase(key)
            if (base <= 0f) {
                base = wDp.toFloat()
                // Only remember a size the launcher really reported (the guess used before it reports is not a start width).
                if (reported(mgr, id)) settings.setWidgetBase(key, base)
            }
            val cellW = (((wDp - 8) / 7f - 2f) * density).toInt().coerceAtLeast(8)
            val cellH = (((hDp - 8 - Stats.letterSp(wDp.toFloat(), base) * 1.3f) / rows - 2f) * density).toInt().coerceAtLeast(8)
            val v = RemoteViews(ctx.packageName, R.layout.widget_stats)
            val letters = Stats.headings(first, wDp.toFloat(), base)
            val sp = Stats.letterSp(wDp.toFloat(), base)
            for (i in 0 until 7) {
                v.setTextViewText(res(ctx, "h", i), letters[i])
                v.setTextViewTextSize(res(ctx, "h", i), android.util.TypedValue.COMPLEX_UNIT_SP, sp)
            }
            for (r in 0 until 6) v.setViewVisibility(res(ctx, "r", r), if (r < rows) View.VISIBLE else View.GONE)
            for ((i, cell) in cells.withIndex()) {
                val cid = res(ctx, "c", i)
                if (!cell.shown) {
                    v.setViewVisibility(cid, View.INVISIBLE)
                } else {
                    v.setViewVisibility(cid, View.VISIBLE)
                    v.setImageViewBitmap(cid, square(cellW, cellH, Stats.fraction(cell.seconds, goal), cell.finished, density))
                }
            }
            val open = Intent(ctx, CalendarActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)
            v.setOnClickPendingIntent(
                R.id.widget_root,
                PendingIntent.getActivity(ctx, id, open, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE),
            )
            mgr.updateAppWidget(id, v)
        }
    }

    private fun res(ctx: Context, prefix: String, i: Int): Int = ctx.resources.getIdentifier("$prefix$i", "id", ctx.packageName)

    private fun reported(mgr: AppWidgetManager, id: Int): Boolean =
        mgr.getAppWidgetOptions(id).getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 0) > 0

    private fun sizeDp(ctx: Context, mgr: AppWidgetManager, id: Int): Pair<Int, Int> {
        val o = mgr.getAppWidgetOptions(id)
        val land = ctx.resources.configuration.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE
        val w = o.getInt(if (land) AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH else AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 0)
        val h = o.getInt(if (land) AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT else AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, 0)
        return Pair(if (w > 0) w else 250, if (h > 0) h else 80)
    }

    /** Light grey square; the goal part is black, filled from the bottom. A white cross marks a finished-book day.
     *  Drawn at twice the size and scaled down by the widget, so the cross has smooth edges. */
    fun square(w0: Int, h0: Int, fraction: Float, finished: Boolean, density: Float): Bitmap {
        val w = w0 * 2
        val h = h0 * 2
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val p = Paint()
        p.color = LIGHT
        c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), p)
        if (fraction > 0f) {
            p.color = Color.BLACK
            c.drawRect(0f, h * (1f - fraction), w.toFloat(), h.toFloat(), p)
        }
        if (finished) {
            val m = minOf(w, h) * 0.25f
            val x = Paint(Paint.ANTI_ALIAS_FLAG)
            x.style = Paint.Style.STROKE
            x.strokeCap = Paint.Cap.ROUND
            x.color = Color.WHITE
            x.strokeWidth = 2.2f * density * 2
            c.drawLine(m, m, w - m, h - m, x)
            c.drawLine(w - m, m, m, h - m, x)
        }
        return bmp
    }
}
