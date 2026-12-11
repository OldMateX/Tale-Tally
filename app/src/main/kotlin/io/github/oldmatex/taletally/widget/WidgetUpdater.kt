package io.github.oldmatex.taletally.widget

import android.appwidget.AppWidgetManager
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.app.PendingIntent
import android.widget.RemoteViews
import io.github.oldmatex.taletally.LaunchActivity
import io.github.oldmatex.taletally.R
import io.github.oldmatex.taletally.data.Importer
import io.github.oldmatex.taletally.data.Store
import io.github.oldmatex.taletally.logic.Item
import io.github.oldmatex.taletally.logic.Rules

/** Brings the data up to date and redraws the widgets. Runs on a background thread. */
object WidgetUpdater {

    private val lock = Any()
    private const val MAX_PIXELS = 2_500_000

    /** Test builds draw a small "drawn for ..." line along the bottom so we can see what each launcher reports. */
    private const val SHOW_SIZE_INFO = true

    /** Redraw the given widgets of one kind. [withImport] re-reads KOReader and Fabularium first. */
    fun updateAsync(ctx: Context, ids: IntArray, kind: String, withImport: Boolean, pending: BroadcastReceiver.PendingResult?) {
        Thread {
            try {
                update(ctx, ids, kind, withImport)
            } finally {
                pending?.finish()
            }
        }.start()
    }

    /** Redraw every Tale Tally widget on the home screen. */
    fun updateAllAsync(ctx: Context, withImport: Boolean, pending: BroadcastReceiver.PendingResult?) {
        Thread {
            try {
                updateAll(ctx, withImport)
            } finally {
                pending?.finish()
            }
        }.start()
    }

    fun updateAll(ctx: Context, withImport: Boolean) {
        val mgr = AppWidgetManager.getInstance(ctx)
        val books = mgr.getAppWidgetIds(ComponentName(ctx, FrontBookWidget::class.java))
        val games = mgr.getAppWidgetIds(ComponentName(ctx, FrontGameWidget::class.java))
        if (books.isNotEmpty()) update(ctx, books, Item.KIND_BOOK, withImport)
        if (games.isNotEmpty()) update(ctx, games, Item.KIND_GAME, false)
    }

    fun update(ctx: Context, ids: IntArray, kind: String, withImport: Boolean) {
        if (ids.isEmpty()) return
        val mgr = AppWidgetManager.getInstance(ctx)
        var item: Item? = null
        var message: String? = null
        synchronized(lock) {
            val store = Store.open(ctx)
            if (store == null) {
                message = "Tale Tally: open the app and allow file access."
            } else {
                store.use { s ->
                    if (withImport) {
                        try {
                            Importer(ctx).run(s)
                        } catch (e: RuntimeException) {
                            message = "Tale Tally: could not read your data (${e.message})."
                        }
                    }
                    val items = s.allItems()
                    item = if (kind == Item.KIND_BOOK) Rules.frontBook(items) else Rules.frontGame(items)
                    if (item == null && message == null) {
                        message = if (kind == Item.KIND_BOOK) "No book yet. Open Tale Tally and tap Refresh." else "No game yet. Open Tale Tally and tap Refresh."
                    }
                }
            }
        }
        for (id in ids) {
            val (w, h) = sizeFor(ctx, mgr, id)
            val bitmap = WidgetRenderer.render(ctx, item, w, h, message)
            if (SHOW_SIZE_INFO) drawSizeInfo(ctx, bitmap, mgr.getAppWidgetOptions(id))
            val views = RemoteViews(ctx.packageName, R.layout.widget_image)
            views.setImageViewBitmap(R.id.widget_image, bitmap)
            views.setContentDescription(R.id.widget_image, item?.let { Rules.describe(it) } ?: message ?: "Tale Tally")
            val open = Intent(ctx, LaunchActivity::class.java)
                .putExtra(LaunchActivity.EXTRA_ID, item?.id)
                .putExtra(LaunchActivity.EXTRA_KIND, kind)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)
            val pi = PendingIntent.getActivity(ctx, id, open, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            views.setOnClickPendingIntent(R.id.widget_root, pi)
            mgr.updateAppWidget(id, views)
        }
    }

    /** The widget's size in pixels right now (it changes with orientation and when it is resized). */
    private fun sizeFor(ctx: Context, mgr: AppWidgetManager, id: Int): Pair<Int, Int> {
        val o = mgr.getAppWidgetOptions(id)
        val landscape = ctx.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        var wDp = if (landscape) o.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH, 0) else o.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 0)
        var hDp = if (landscape) o.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 0) else o.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, 0)
        if (wDp <= 0) wDp = 250
        if (hDp <= 0) hDp = 250
        val density = ctx.resources.displayMetrics.density
        var w = (wDp * density).toInt().coerceAtLeast(100)
        var h = (hDp * density).toInt().coerceAtLeast(100)
        val pixels = w.toLong() * h
        if (pixels > MAX_PIXELS) {
            val scale = Math.sqrt(MAX_PIXELS.toDouble() / pixels)
            w = (w * scale).toInt()
            h = (h * scale).toInt()
        }
        return Pair(w, h)
    }

    /** Writes the drawn size and the raw sizes the launcher reported (dp) over the bottom edge of the image. */
    private fun drawSizeInfo(ctx: Context, bmp: Bitmap, o: android.os.Bundle) {
        val dm = ctx.resources.displayMetrics
        val text = "drawn ${bmp.width}x${bmp.height}px  minW ${o.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, -1)}" +
            " maxW ${o.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH, -1)}" +
            " minH ${o.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, -1)}" +
            " maxH ${o.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, -1)}dp  d=${dm.density}"
        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.BLACK
            textSize = 11f * dm.scaledDensity
        }
        val fill = Paint().apply { color = Color.WHITE }
        val bar = textPaint.fontSpacing + 4f * dm.density
        val canvas = Canvas(bmp)
        canvas.drawRect(0f, bmp.height - bar, bmp.width.toFloat(), bmp.height.toFloat(), fill)
        canvas.drawText(text, 4f * dm.density, bmp.height - 3f * dm.density - textPaint.descent(), textPaint)
    }
}
