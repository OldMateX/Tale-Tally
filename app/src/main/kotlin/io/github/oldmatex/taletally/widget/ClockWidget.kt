package io.github.oldmatex.taletally.widget

import android.app.AlarmManager
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.bluetooth.BluetoothAdapter
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.Path
import android.graphics.RectF
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.BatteryManager
import android.os.Bundle
import android.os.SystemClock
import android.util.TypedValue
import android.view.View
import android.widget.RemoteViews
import io.github.oldmatex.taletally.R
import io.github.oldmatex.taletally.data.Settings
import io.github.oldmatex.taletally.logic.ClockFit

/** The clock widget. The time ticks by itself; the status row is refreshed about every 15 minutes and on plug/unplug. */
class ClockWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        ClockDraw.schedule(context.applicationContext)
        ClockDraw.update(context.applicationContext, appWidgetIds)
    }

    override fun onAppWidgetOptionsChanged(context: Context, appWidgetManager: AppWidgetManager, appWidgetId: Int, newOptions: Bundle?) {
        ClockDraw.update(context.applicationContext, intArrayOf(appWidgetId))
    }

    override fun onEnabled(context: Context) = ClockDraw.schedule(context.applicationContext)

    override fun onDisabled(context: Context) = ClockDraw.cancel(context.applicationContext)

    override fun onDeleted(context: Context, appWidgetIds: IntArray) {
        val s = Settings(context.applicationContext)
        appWidgetIds.forEach { s.forgetWidget(it) }
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        when (intent.action) {
            ClockDraw.ACTION_TICK, Intent.ACTION_POWER_CONNECTED, Intent.ACTION_POWER_DISCONNECTED ->
                ClockDraw.updateAll(context.applicationContext)
        }
    }
}

object ClockDraw {
    const val ACTION_TICK = "io.github.oldmatex.taletally.action.CLOCK_TICK"
    private const val EVERY_MS = 15 * 60 * 1000L

    private fun tickIntent(ctx: Context): PendingIntent =
        PendingIntent.getBroadcast(
            ctx, 0, Intent(ACTION_TICK).setComponent(ComponentName(ctx, ClockWidget::class.java)),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

    fun schedule(ctx: Context) {
        val am = ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        am.setInexactRepeating(AlarmManager.ELAPSED_REALTIME, SystemClock.elapsedRealtime() + EVERY_MS, EVERY_MS, tickIntent(ctx))
    }

    fun cancel(ctx: Context) {
        (ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager).cancel(tickIntent(ctx))
    }

    fun updateAll(ctx: Context) {
        val ids = AppWidgetManager.getInstance(ctx).getAppWidgetIds(ComponentName(ctx, ClockWidget::class.java))
        update(ctx, ids)
    }

    private class Status(val wifi: Boolean, val bluetooth: Boolean, val charging: Boolean, val percent: Int)

    private fun status(ctx: Context): Status {
        var wifi = false
        try {
            val cm = ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
            val caps = cm.getNetworkCapabilities(cm.activeNetwork)
            wifi = caps?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true
        } catch (e: RuntimeException) {
        }
        var bt = false
        try {
            @Suppress("DEPRECATION")
            bt = BluetoothAdapter.getDefaultAdapter()?.isEnabled == true
        } catch (e: RuntimeException) {
        }
        val b = ctx.registerReceiver(null as BroadcastReceiver?, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val level = b?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = b?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
        val st = b?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        val charging = st == BatteryManager.BATTERY_STATUS_CHARGING || st == BatteryManager.BATTERY_STATUS_FULL
        val pct = if (level >= 0 && scale > 0) level * 100 / scale else -1
        return Status(wifi, bt, charging, pct)
    }

    /** Width of [text] in multiples of its text size, in the device's own font. */
    private fun measure(text: String, bold: Boolean): Float {
        val p = Paint()
        p.typeface = if (bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
        p.textSize = 100f
        return p.measureText(text) / 100f
    }

    private fun metrics(twelveHour: Boolean): ClockFit.Metrics {
        val time = if (twelveHour) maxOf(measure("00:00 AM", true), measure("00:00 PM", true)) else measure("00:00", true)
        return ClockFit.Metrics(time, measure("Wed 30 May", false), measure("100%", false))
    }

    fun update(ctx: Context, ids: IntArray) {
        if (ids.isEmpty()) return
        val mgr = AppWidgetManager.getInstance(ctx)
        val settings = Settings(ctx)
        val st = status(ctx)
        val density = ctx.resources.displayMetrics.density
        for (id in ids) {
            val o = settings.clockOptions(id)
            val opts = mgr.getAppWidgetOptions(id)
            val land = ctx.resources.configuration.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE
            val w = opts.getInt(if (land) AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH else AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 0).let { if (it > 0) it else 160 }
            // The smaller of the two reported heights: if a launcher is vague, too small is better than overflowing.
            val hMin = opts.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 0)
            val hMax = opts.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, 0)
            val h = listOf(hMin, hMax).filter { it > 0 }.minOrNull() ?: 80
            val plan = ClockFit.plan(w.toFloat(), h.toFloat(), o.date, o.status, metrics(!o.hour24))
            val v = RemoteViews(ctx.packageName, R.layout.widget_clock)
            val gravity = android.view.Gravity.CENTER_VERTICAL or when (o.align) {
                0 -> android.view.Gravity.START
                2 -> android.view.Gravity.END
                else -> android.view.Gravity.CENTER_HORIZONTAL
            }
            v.setInt(R.id.widget_root, "setGravity", gravity)
            val timeFormat: CharSequence = if (o.hour24) "HH:mm" else "h:mm a"
            // Both formats are set so the choice here wins over the system's 12/24-hour setting.
            v.setCharSequence(R.id.clock_time, "setFormat12Hour", timeFormat)
            v.setCharSequence(R.id.clock_time, "setFormat24Hour", timeFormat)
            v.setTextViewTextSize(R.id.clock_time, TypedValue.COMPLEX_UNIT_DIP, plan.timeSp)
            val dateId = if (plan.inline) R.id.clock_date_inline else R.id.clock_date
            v.setViewVisibility(R.id.clock_date, if (o.date && !plan.inline) View.VISIBLE else View.GONE)
            v.setViewVisibility(R.id.clock_date_inline, if (o.date && plan.inline) View.VISIBLE else View.GONE)
            if (o.date) {
                v.setCharSequence(dateId, "setFormat12Hour", "EEE d MMM")
                v.setCharSequence(dateId, "setFormat24Hour", "EEE d MMM")
                v.setTextViewTextSize(dateId, TypedValue.COMPLEX_UNIT_DIP, plan.dateSp)
            }
            v.setViewVisibility(R.id.clock_status, if (o.status) View.VISIBLE else View.GONE)
            if (o.status) {
                val sp = plan.statusSp * density // one sp in pixels
                val px = (sp * 1.1f).toInt().coerceAtLeast(8)
                // Left padding before each item: none for the first, a little between the charge icon and the %,
                // two spaces between the two connection icons, a wider gap between the different groups.
                var any = false
                fun gap(width: Float): Int = if (any) (width * sp).toInt() else 0
                fun icon(viewId: Int, on: Boolean, before: Float, draw: (Int) -> Bitmap) {
                    v.setViewVisibility(viewId, if (on) View.VISIBLE else View.GONE)
                    if (on) {
                        v.setImageViewBitmap(viewId, draw(px))
                        v.setViewPadding(viewId, gap(before), 0, 0, 0)
                        any = true
                    }
                }
                icon(R.id.clock_bolt, st.charging, 0f, ::boltIcon)
                val pctOn = st.percent >= 0
                v.setViewVisibility(R.id.clock_pct, if (pctOn) View.VISIBLE else View.GONE)
                if (pctOn) {
                    v.setTextViewText(R.id.clock_pct, "${st.percent}%")
                    v.setTextViewTextSize(R.id.clock_pct, TypedValue.COMPLEX_UNIT_DIP, plan.statusSp)
                    v.setViewPadding(R.id.clock_pct, gap(0.2f), 0, 0, 0)
                    any = true
                }
                val groupGap = 1.0f
                icon(R.id.clock_wifi, st.wifi, groupGap, ::wifiIcon)
                icon(R.id.clock_bt, st.bluetooth, if (st.wifi) 0.6f else groupGap, ::bluetoothIcon)
                if (plan.inline) v.setViewPadding(R.id.clock_date_inline, gap(groupGap), 0, 0, 0)
            }
            mgr.updateAppWidget(id, v)
        }
    }

    // ---- icons: black shapes on a transparent square, with a little room round them

    private fun canvasFor(px: Int): Pair<Bitmap, Canvas> {
        val b = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888)
        return b to Canvas(b)
    }

    private fun stroke(px: Int): Paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.BLACK; style = Paint.Style.STROKE; strokeWidth = px * 0.1f; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
    }

    fun wifiIcon(px: Int): Bitmap {
        val (b, c) = canvasFor(px)
        val p = stroke(px)
        val cx = px / 2f
        val cy = px * 0.82f
        for (r in listOf(0.30f, 0.50f, 0.70f)) {
            val rr = px * r * 0.95f
            c.drawArc(RectF(cx - rr, cy - rr, cx + rr, cy + rr), 225f, 90f, false, p)
        }
        val dot = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.BLACK }
        c.drawCircle(cx, cy, px * 0.07f, dot)
        return b
    }

    fun bluetoothIcon(px: Int): Bitmap {
        val (b, c) = canvasFor(px)
        val p = stroke(px)
        fun pt(x: Float, y: Float) = floatArrayOf(x * px, y * px)
        val path = Path()
        val pts = listOf(pt(.26f, .3f), pt(.74f, .72f), pt(.5f, .94f), pt(.5f, .06f), pt(.74f, .28f), pt(.26f, .7f))
        path.moveTo(pts[0][0], pts[0][1])
        for (i in 1 until pts.size) path.lineTo(pts[i][0], pts[i][1])
        c.drawPath(path, p)
        return b
    }

    fun boltIcon(px: Int): Bitmap {
        val (b, c) = canvasFor(px)
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.BLACK; style = Paint.Style.FILL }
        val path = Path()
        val pts = listOf(.58f to .02f, .2f to .56f, .47f to .56f, .4f to .98f, .82f to .4f, .55f to .4f)
        path.moveTo(pts[0].first * px, pts[0].second * px)
        for (i in 1 until pts.size) path.lineTo(pts[i].first * px, pts[i].second * px)
        path.close()
        c.drawPath(path, p)
        return b
    }
}
