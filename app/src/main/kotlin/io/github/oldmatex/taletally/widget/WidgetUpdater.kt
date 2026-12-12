package io.github.oldmatex.taletally.widget

import android.appwidget.AppWidgetManager
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.view.View
import android.app.PendingIntent
import android.widget.RemoteViews
import io.github.oldmatex.taletally.LaunchActivity
import io.github.oldmatex.taletally.R
import io.github.oldmatex.taletally.cover.CoverProvider
import io.github.oldmatex.taletally.data.Importer
import io.github.oldmatex.taletally.data.Store
import io.github.oldmatex.taletally.logic.Item
import io.github.oldmatex.taletally.logic.Rules

/** Brings the data up to date and redraws the widgets. Runs on a background thread. */
object WidgetUpdater {

    private val lock = Any()
    /** The cover is made once at this box size; the launcher scales it to the widget. */
    private const val COVER_W = 480
    private const val COVER_H = 720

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
        // Read the sources once, by whichever kind comes first, so a game-only home screen still gets fresh data.
        if (books.isNotEmpty()) update(ctx, books, Item.KIND_BOOK, withImport)
        if (games.isNotEmpty()) update(ctx, games, Item.KIND_GAME, withImport && books.isEmpty())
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
            val views = buildViews(ctx, item, message)
            val open = Intent(ctx, LaunchActivity::class.java)
                .putExtra(LaunchActivity.EXTRA_ID, item?.id)
                .putExtra(LaunchActivity.EXTRA_KIND, kind)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)
            val pi = PendingIntent.getActivity(ctx, id, open, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            views.setOnClickPendingIntent(R.id.widget_root, pi)
            mgr.updateAppWidget(id, views)
        }
    }

    private fun show(views: RemoteViews, id: Int, text: String?) {
        if (text == null) {
            views.setViewVisibility(id, View.GONE)
        } else {
            views.setTextViewText(id, text)
            views.setViewVisibility(id, View.VISIBLE)
        }
    }

    /** Ordinary views filled with text; the launcher sizes them, so there is no guessing the widget's size. */
    private fun buildViews(ctx: Context, item: Item?, message: String?): RemoteViews {
        if (item == null) {
            val v = RemoteViews(ctx.packageName, R.layout.widget_message)
            val text = message ?: "Tale Tally"
            v.setTextViewText(R.id.message, text)
            v.setContentDescription(R.id.widget_root, text)
            return v
        }
        val v = RemoteViews(ctx.packageName, R.layout.widget_front)
        v.setContentDescription(R.id.widget_root, Rules.describe(item))

        val cover = CoverProvider.get(ctx, item, COVER_W, COVER_H)
        if (cover != null) {
            v.setImageViewBitmap(R.id.cover_image, cover)
            v.setViewVisibility(R.id.cover_image, View.VISIBLE)
            v.setViewVisibility(R.id.cover_missing, View.GONE)
        } else {
            v.setViewVisibility(R.id.cover_image, View.GONE)
            v.setViewVisibility(R.id.cover_missing, View.VISIBLE)
        }

        v.setTextViewText(R.id.title, item.displayTitle)
        show(v, R.id.headline, item.headlineText)
        show(v, R.id.author, item.author?.trim()?.takeIf { it.isNotEmpty() })
        show(v, R.id.rank, item.rank?.trim()?.takeIf { it.isNotEmpty() })
        show(v, R.id.score, item.score?.let { if (item.maxScore != null) "Score: $it/${item.maxScore}" else "Score: $it" })

        val done = if (item.totalSeconds > 0) (if (item.isBook) "Read " else "Played ") + Rules.duration(item.totalSeconds) else null
        val left = item.leftSeconds?.let { "Left " + Rules.duration(it) }
        show(v, R.id.time, listOfNotNull(done, left).joinToString("  \u00B7  ").takeIf { it.isNotEmpty() })

        val progress = item.progress
        if (progress != null) {
            val p = progress.coerceIn(0.0, 1.0)
            v.setProgressBar(R.id.progress, 1000, Math.round(p * 1000).toInt(), false)
            v.setTextViewText(R.id.progress_pct, "${Math.round(p * 100)}%")
            v.setViewVisibility(R.id.progress_row, View.VISIBLE)
        } else {
            v.setViewVisibility(R.id.progress_row, View.GONE)
        }
        return v
    }
}
