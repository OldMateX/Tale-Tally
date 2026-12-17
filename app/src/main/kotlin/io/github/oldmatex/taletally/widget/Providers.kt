package io.github.oldmatex.taletally.widget

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Bundle
import io.github.oldmatex.taletally.logic.Item

/** The "front book" widget: the book you are reading. */
class FrontBookWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        WidgetUpdater.updateAsync(context.applicationContext, appWidgetIds, Item.KIND_BOOK, true, goAsync())
    }

    override fun onAppWidgetOptionsChanged(context: Context, appWidgetManager: AppWidgetManager, appWidgetId: Int, newOptions: Bundle?) {
        WidgetUpdater.updateAsync(context.applicationContext, intArrayOf(appWidgetId), Item.KIND_BOOK, false, goAsync())
    }
}

/** The "front game" widget: the game you last played. */
class FrontGameWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        WidgetUpdater.updateAsync(context.applicationContext, appWidgetIds, Item.KIND_GAME, true, goAsync())
    }

    override fun onAppWidgetOptionsChanged(context: Context, appWidgetManager: AppWidgetManager, appWidgetId: Int, newOptions: Bundle?) {
        WidgetUpdater.updateAsync(context.applicationContext, intArrayOf(appWidgetId), Item.KIND_GAME, false, goAsync())
    }
}

/** The "front all" widget: the front book or the front game, whichever you used last. */
class FrontAllWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        WidgetUpdater.updateAsync(context.applicationContext, appWidgetIds, Item.KIND_ALL, true, goAsync())
    }

    override fun onAppWidgetOptionsChanged(context: Context, appWidgetManager: AppWidgetManager, appWidgetId: Int, newOptions: Bundle?) {
        WidgetUpdater.updateAsync(context.applicationContext, intArrayOf(appWidgetId), Item.KIND_ALL, false, goAsync())
    }
}

/**
 * Fabularium tells us when a play session ends. It must send this explicitly to this app's package
 * (Android does not deliver implicit broadcasts to apps that are not running).
 */
class StatsUpdatedReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != ACTION) return
        WidgetUpdater.updateAllAsync(context.applicationContext, true, goAsync())
    }

    companion object {
        const val ACTION = "io.github.oldmatex.fabularium.eink.action.STATS_UPDATED"
    }
}
