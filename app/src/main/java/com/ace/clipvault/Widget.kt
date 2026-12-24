package com.ace.clipvault

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews

object WidgetUpdater {
    fun update(ctx: Context) {
        updateList(ctx)
        updateMini(ctx)
    }

    private fun updateMini(ctx: Context) {
        try {
            val mgr = AppWidgetManager.getInstance(ctx)
            val ids = mgr.getAppWidgetIds(ComponentName(ctx, ClipWidgetSmallProvider::class.java))
            if (ids == null || ids.isEmpty()) return
            val store = ClipStore.get(ctx)
            val top = store.clips.filter { !it.hidden }
                .sortedWith(compareByDescending<Clip> { it.pinned }.thenByDescending { it.createdAt })
                .firstOrNull()
            val line = when {
                top == null -> "No clips yet"
                top.imagePath != null -> "Image clip"
                else -> top.displayName()
            }
            val i = Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            val pi = PendingIntent.getActivity(ctx, 42, i, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            for (id in ids) {
                val rv = RemoteViews(ctx.packageName, R.layout.widget_clips_small)
                rv.setTextViewText(R.id.widget_title, "CLIP VAULT // SYSTEM")
                rv.setTextViewText(R.id.widget_small_line, line)
                rv.setOnClickPendingIntent(R.id.widget_small_line, pi)
                rv.setOnClickPendingIntent(R.id.widget_title, pi)
                mgr.updateAppWidget(id, rv)
            }
        } catch (_: Throwable) {
        }
    }

    private fun updateList(ctx: Context) {
        try {
            val mgr = AppWidgetManager.getInstance(ctx)
            val ids = mgr.getAppWidgetIds(ComponentName(ctx, ClipWidgetProvider::class.java))
            if (ids == null || ids.isEmpty()) return
            val store = ClipStore.get(ctx)
            val list = store.clips.filter { !it.hidden }
                .sortedWith(compareByDescending<Clip> { it.pinned }.thenByDescending { it.createdAt })
                .take(3)
            for (id in ids) {
                val rv = RemoteViews(ctx.packageName, R.layout.widget_clips)
                rv.setTextViewText(R.id.widget_title, "CLIP VAULT // SYSTEM")
                val lines = list.map { c ->
                    val tag = if (c.pinned) "\u25B2 " else ""
                    tag + (if (c.imagePath != null) "Image clip" else c.displayName())
                }
                rv.setTextViewText(R.id.widget_line1, lines.getOrElse(0) { "No clips yet" })
                rv.setTextViewText(R.id.widget_line2, lines.getOrElse(1) { "" })
                rv.setTextViewText(R.id.widget_line3, lines.getOrElse(2) { "" })
                val i = Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                val pi = PendingIntent.getActivity(ctx, 40, i, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
                rv.setOnClickPendingIntent(R.id.widget_line1, pi)
                rv.setOnClickPendingIntent(R.id.widget_title, pi)
                val pinned = store.clips.firstOrNull { it.pinned && !it.hidden && it.imagePath == null }
                if (pinned != null && store.notifyPinned) {
                    rv.setViewVisibility(R.id.widget_copy, android.view.View.VISIBLE)
                    val cp = PendingIntent.getBroadcast(
                        ctx, 41,
                        Intent(ctx, ClipActionReceiver::class.java).setAction(ACTION_COPY_PINNED),
                        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                    )
                    rv.setOnClickPendingIntent(R.id.widget_copy, cp)
                } else {
                    rv.setViewVisibility(R.id.widget_copy, android.view.View.GONE)
                }
                mgr.updateAppWidget(id, rv)
            }
        } catch (_: Throwable) {
        }
    }
}

class ClipWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray?) {
        WidgetUpdater.update(context)
    }

    override fun onEnabled(context: Context?) {
        if (context != null) WidgetUpdater.update(context)
    }
}

class ClipWidgetSmallProvider : AppWidgetProvider() {
    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray?) {
        WidgetUpdater.update(context)
    }

    override fun onEnabled(context: Context?) {
        if (context != null) WidgetUpdater.update(context)
    }
}
