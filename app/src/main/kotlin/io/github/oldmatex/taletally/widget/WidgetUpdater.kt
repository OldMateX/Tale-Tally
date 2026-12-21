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
import io.github.oldmatex.taletally.data.Settings
import io.github.oldmatex.taletally.data.Access
import io.github.oldmatex.taletally.data.Covers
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
        val all = mgr.getAppWidgetIds(ComponentName(ctx, FrontAllWidget::class.java))
        // Read the sources once, by whichever kind comes first, so any mix of widgets on the home screen gets fresh data.
        var import = withImport
        for ((ids, kind) in listOf(books to Item.KIND_BOOK, games to Item.KIND_GAME, all to Item.KIND_ALL)) {
            if (ids.isEmpty()) continue
            update(ctx, ids, kind, import)
            import = false
        }
        StatsDraw.updateAll(ctx, import)
        ClockDraw.updateAll(ctx)
        updateCurrentBook(ctx)
    }

    /** Keeps the "current book" screensaver file in step with the book read last (when that is switched on). */
    private fun updateCurrentBook(ctx: Context) {
        val settings = Settings(ctx)
        if (!settings.currentBookOn || !Access.hasAllFiles(ctx)) return
        try {
            val item = synchronized(lock) { Store.open(ctx)?.use { Rules.frontBook(it.allItems()) } }
            val (w, h) = Covers.screenPixels(ctx)
            Covers.makeCurrentBook(ctx, item, w, h)
        } catch (e: RuntimeException) {
            // optional extra: a failure here must not break the widgets
        }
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
                    item = when (kind) {
                        Item.KIND_BOOK -> Rules.frontBook(items)
                        Item.KIND_GAME -> Rules.frontGame(items)
                        else -> Rules.frontAll(items)
                    }
                    if (item == null && message == null) {
                        message = when (kind) {
                            Item.KIND_BOOK -> "No book yet. Open Tale Tally and tap Refresh."
                            Item.KIND_GAME -> "No game yet. Open Tale Tally and tap Refresh."
                            else -> "No book or game yet. Open Tale Tally and tap Refresh."
                        }
                    }
                }
            }
        }
        for (id in ids) {
            val views = buildViews(ctx, item, message, sizeDp(ctx, mgr, id), optionsText(mgr, id))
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

    /**
     * The widget's size (dp) in the orientation the screen is in now. Launchers report two sizes: MIN_WIDTH x MAX_HEIGHT
     * is the widget in portrait, MAX_WIDTH x MIN_HEIGHT in landscape. Taking the smaller of both (as before) made the
     * widget look much shorter than it is, so text was shrunk and the time row dropped while the widget had plenty of
     * room. Falls back to whatever the launcher gives, then to the provider's default size.
     */
    private fun sizeDp(ctx: Context, mgr: AppWidgetManager, id: Int): Pair<Float, Float> {
        val o = mgr.getAppWidgetOptions(id)
        val minW = o.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 0)
        val maxW = o.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH, 0)
        val minH = o.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 0)
        val maxH = o.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, 0)
        val portrait = ctx.resources.configuration.orientation == android.content.res.Configuration.ORIENTATION_PORTRAIT
        val w = (if (portrait) minW else maxW).takeIf { it > 0 } ?: maxOf(minW, maxW).takeIf { it > 0 } ?: 250
        val h = (if (portrait) maxH else minH).takeIf { it > 0 } ?: maxOf(minH, maxH).takeIf { it > 0 } ?: 180
        return Pair(w.toFloat(), h.toFloat())
    }

    /** Test aid: draws a small line on each widget with the size the launcher reported and the k that was chosen. */
    private const val SHOW_DEBUG = false
    private const val DEBUG_HEIGHT_DP = 24f

    /** The raw sizes the launcher reports (dp): min/max width and height. Shown on the debug line. */
    private fun optionsText(mgr: AppWidgetManager, id: Int): String {
        val o = mgr.getAppWidgetOptions(id)
        fun g(key: String) = o.getInt(key, -1)
        return "min ${g(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH)}x${g(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT)}" +
            " max ${g(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH)}x${g(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT)}"
    }

    private fun size(views: RemoteViews, id: Int, sp: Float) = views.setTextViewTextSize(id, TypedValue.COMPLEX_UNIT_SP, sp)

    /** Ordinary views filled with text; the sizes are chosen here from the widget's size, the launcher lays them out. */
    private fun buildViews(ctx: Context, item: Item?, message: String?, sizeDp: Pair<Float, Float>, optionsText: String): RemoteViews {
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
        // The cover's real shape decides how wide it is, so how much room the text gets.
        val coverAspect = if (cover != null) cover.width.toFloat() / cover.height else 2f / 3f
        val coverWidthDp = Fit.coverWidth(sizeDp.first, sizeDp.second, coverAspect)
        v.setInt(R.id.cover_image, "setMaxWidth", (coverWidthDp * density).toInt())
        if (cover != null) {
            v.setImageViewBitmap(R.id.cover_image, cover)
            v.setViewVisibility(R.id.cover_image, View.VISIBLE)
            v.setViewVisibility(R.id.cover_missing, View.GONE)
            v.setViewPadding(R.id.cover_box, 0, 0, 0, 0)
        } else {
            v.setViewVisibility(R.id.cover_image, View.GONE)
            v.setViewVisibility(R.id.cover_missing, View.VISIBLE)
            // Keep the space a cover would take, so the text does not jump left.
            v.setViewPadding(R.id.cover_box, 0, 0, (coverWidthDp * density).toInt(), 0)
        }
        v.setViewPadding(R.id.text_column, (Fit.COVER_TEXT_GAP_DP * density).toInt(), 0, 0, 0)

        val headline = item.headlineText
        val author = item.author?.trim()?.takeIf { it.isNotEmpty() }
        val (rankText, scoreText) = Rules.rankScore(item.rank, item.score, item.maxScore)
        val timeRead = if (item.totalSeconds > 0) Rules.duration(item.totalSeconds) else null
        val timeLeft = if (timeRead != null) Rules.timeLeft(item) else null
        val progress = item.progress

        val (colW, colH0) = Fit.textColumn(sizeDp.first, sizeDp.second, coverAspect)
        // The debug line takes a little height, so leave room for it while testing.
        val colH = if (SHOW_DEBUG) colH0 - DEBUG_HEIGHT_DP else colH0
        val plan = Fit.plan(
            FitInput(item.displayTitle, headline, author, timeRead, timeLeft, rankText != null, progress != null),
            colW, colH, AndroidMeasurer(ctx),
        )

        if (SHOW_DEBUG) {
            v.setTextViewText(R.id.debug, "k=${"%.2f".format(plan.k)} used ${sizeDp.first.toInt()}x${sizeDp.second.toInt()}dp col ${colW.toInt()}x${colH0.toInt()} fits=${plan.fits}\n$optionsText")
            v.setTextViewTextSize(R.id.debug, TypedValue.COMPLEX_UNIT_SP, 9f)
            v.setViewVisibility(R.id.debug, View.VISIBLE)
        } else {
            v.setViewVisibility(R.id.debug, View.GONE)
        }
        v.setTextViewText(R.id.title, item.displayTitle)
        size(v, R.id.title, plan.titleSp)
        show(v, R.id.headline, if (plan.showHeadline) headline else null)
        size(v, R.id.headline, plan.headlineSp)
        v.setInt(R.id.headline, "setMaxLines", plan.headlineLines)
        show(v, R.id.author, author)
        // The gaps between the rows come from Fit.kt (change them there): padding above each row.
        v.setViewPadding(R.id.headline, 0, (Fit.TITLE_TO_HEADLINE_DP * density).toInt(), 0, 0)
        v.setViewPadding(R.id.author, 0, (Fit.TO_AUTHOR_DP * density).toInt(), 0, 0)
        v.setViewPadding(R.id.time_label_row, 0, (Fit.TIME_VALUE_TO_LABEL_DP * density).toInt(), 0, 0)
        size(v, R.id.author, plan.authorSp)

        // Time row: read on the left, left on the right (only the left column when there is no time left).
        val showTime = plan.showTime && timeRead != null
        v.setViewVisibility(R.id.time_row, if (showTime) View.VISIBLE else View.GONE)
        if (showTime) {
            v.setTextViewText(R.id.time_read_value, timeRead)
            v.setTextViewText(R.id.time_read_label, if (plan.shortLabels) "Read" else "Time read")
            show(v, R.id.time_left_value, timeLeft)
            show(v, R.id.time_left_label, if (timeLeft != null) (if (plan.shortLabels) "Left" else "Time left") else null)
            for (id in intArrayOf(R.id.time_read_value, R.id.time_left_value)) size(v, id, plan.timeValueSp)
            for (id in intArrayOf(R.id.time_read_label, R.id.time_left_label)) size(v, id, plan.timeLabelSp)
        }

        // The rank/score row is hidden when there is nothing to show or when Fit dropped it for lack of height.
        val rankShown = rankText != null && plan.showRankScore
        show(v, R.id.rank, if (rankShown) rankText else null)
        show(v, R.id.score, if (rankShown) scoreText else null)
        size(v, R.id.rank, plan.bodySp)
        size(v, R.id.score, plan.bodySp)
        v.setViewVisibility(R.id.rank_row, if (rankShown) View.VISIBLE else View.GONE)
        // 8dp between the time row and whatever comes next, only when the time row is shown.
        val rankTop = if (showTime) Fit.TIME_TO_NEXT_DP else 0f
        v.setViewPadding(R.id.rank_row, 0, (rankTop * density).toInt(), 0, 0)

        if (progress != null) {
            val p = progress.coerceIn(0.0, 1.0)
            v.setProgressBar(R.id.progress, 1000, Math.round(p * 1000).toInt(), false)
            v.setViewVisibility(R.id.progress_row, View.VISIBLE)
            // Midway in the empty space (equal space above and below) while the space below the line stays
            // under BAR_TO_BOTTOM_MAX_DP; beyond that the line stays that far above the bottom block and the
            // extra space goes above it.
            val gUp = (plan.bottomGapDp * density).toInt()
            val half = plan.spareDp / 2f
            val held = plan.bottomGapDp + half > Fit.BAR_TO_BOTTOM_MAX_DP
            val gDown = ((if (held) Fit.BAR_TO_BOTTOM_MAX_DP else plan.bottomGapDp) * density).toInt()
            v.setViewPadding(R.id.progress_row, 0, gUp, 0, gDown)
            v.setViewVisibility(R.id.space_below, if (held) View.GONE else View.VISIBLE)
        } else {
            v.setViewVisibility(R.id.space_below, View.VISIBLE)
            v.setViewVisibility(R.id.progress_row, View.GONE)
        }
        // The gap above the whole bottom block: 12dp, or 6dp when space is tight.
        // With a progress line the gap above the bottom block is the line's own bottom padding.
        v.setViewPadding(R.id.bottom_group, 0, if (progress != null) 0 else (plan.bottomGapDp * density).toInt(), 0, 0)
        return v
    }
}
