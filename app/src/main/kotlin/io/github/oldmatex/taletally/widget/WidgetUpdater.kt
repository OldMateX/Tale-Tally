package io.github.oldmatex.taletally.widget

import android.appwidget.AppWidgetManager
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.util.TypedValue
import android.view.View
import android.app.PendingIntent
import android.widget.RemoteViews
import io.github.oldmatex.taletally.LaunchActivity
import io.github.oldmatex.taletally.R
import io.github.oldmatex.taletally.cover.CoverProvider
import io.github.oldmatex.taletally.data.Importer
import io.github.oldmatex.taletally.data.Store
import io.github.oldmatex.taletally.logic.Fit
import io.github.oldmatex.taletally.logic.FitInput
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
            val views = buildViews(ctx, item, message, sizeDp(mgr, id))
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

    /** The widget's size (dp) as the launcher reports it, the smaller of what it says; the provider's default when it says nothing. */
    private fun sizeDp(mgr: AppWidgetManager, id: Int): Pair<Float, Float> {
        val o = mgr.getAppWidgetOptions(id)
        val w = o.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 0).takeIf { it > 0 } ?: 250
        val h = o.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 0).takeIf { it > 0 } ?: 180
        return Pair(w.toFloat(), h.toFloat())
    }

    private fun size(views: RemoteViews, id: Int, sp: Float) = views.setTextViewTextSize(id, TypedValue.COMPLEX_UNIT_SP, sp)

    /** Ordinary views filled with text; the sizes are chosen here from the widget's size, the launcher lays them out. */
    private fun buildViews(ctx: Context, item: Item?, message: String?, sizeDp: Pair<Float, Float>): RemoteViews {
        if (item == null) {
            val v = RemoteViews(ctx.packageName, R.layout.widget_message)
            val text = message ?: "Tale Tally"
            v.setTextViewText(R.id.message, text)
            v.setContentDescription(R.id.widget_root, text)
            return v
        }
        val v = RemoteViews(ctx.packageName, R.layout.widget_front)
        v.setContentDescription(R.id.widget_root, Rules.describe(item))
        val density = ctx.resources.displayMetrics.density

        val cover = CoverProvider.get(ctx, item, COVER_W, COVER_H)
        if (cover != null) {
            v.setImageViewBitmap(R.id.cover_image, cover)
            v.setViewVisibility(R.id.cover_image, View.VISIBLE)
            v.setViewVisibility(R.id.cover_missing, View.GONE)
        } else {
            v.setViewVisibility(R.id.cover_image, View.GONE)
            v.setViewVisibility(R.id.cover_missing, View.VISIBLE)
        }

        val headline = item.headlineText
        val author = item.author?.trim()?.takeIf { it.isNotEmpty() }
        val (rankText, scoreText) = Rules.rankScore(item.rank, item.score, item.maxScore)
        val done = if (item.totalSeconds > 0) (if (item.isBook) "Read " else "Played ") + Rules.duration(item.totalSeconds) else null
        val left = item.leftSeconds?.let { "Left " + Rules.duration(it) }
        val timeText = listOfNotNull(done, left).joinToString("  \u00B7  ").takeIf { it.isNotEmpty() }
        val progress = item.progress

        val (colW, colH) = Fit.textColumn(sizeDp.first, sizeDp.second)
        val plan = Fit.plan(
            FitInput(item.displayTitle, headline, author, timeText, rankText != null, progress != null),
            colW, colH, AndroidMeasurer(ctx),
        )

        v.setTextViewText(R.id.title, item.displayTitle)
        size(v, R.id.title, plan.titleSp)
        show(v, R.id.headline, if (plan.showHeadline) headline else null)
        size(v, R.id.headline, plan.headlineSp)
        show(v, R.id.author, author)
        size(v, R.id.author, plan.authorSp)

        show(v, R.id.time, if (plan.showTime) timeText else null)
        size(v, R.id.time, plan.timeSp)

        show(v, R.id.rank, rankText)
        show(v, R.id.score, scoreText)
        size(v, R.id.rank, plan.bodySp)
        size(v, R.id.score, plan.bodySp)
        v.setViewVisibility(R.id.rank_row, if (rankText != null) View.VISIBLE else View.GONE)
        // 8dp between the time row and the rank/score line, only when the time row is shown.
        val rankTop = if (plan.showTime) Fit.TIME_TO_NEXT_DP else 0f
        v.setViewPadding(R.id.rank_row, 0, (rankTop * density).toInt(), 0, 0)

        if (progress != null) {
            val p = progress.coerceIn(0.0, 1.0)
            v.setProgressBar(R.id.progress, 1000, Math.round(p * 1000).toInt(), false)
            v.setTextViewText(R.id.progress_pct, "${Math.round(p * 100)}%")
            size(v, R.id.progress_pct, plan.bodySp)
            v.setViewVisibility(R.id.progress_row, View.VISIBLE)
        } else {
            v.setViewVisibility(R.id.progress_row, View.GONE)
        }
        // The gap above the whole bottom block: 12dp, or 6dp when space is tight.
        v.setViewPadding(R.id.bottom_group, 0, (plan.bottomGapDp * density).toInt(), 0, 0)
        return v
    }
}
