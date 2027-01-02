package com.jsquared.zaudio.widget

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.view.View
import android.widget.RemoteViews
import com.jsquared.zaudio.MainActivity
import com.jsquared.zaudio.R

/**
 * The home-screen widget: cover, title, play or pause, and back. It draws the last state that
 * the app stored, so it still works when the app process was killed.
 */
class BookWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, appWidgetIds: IntArray) {
        render(context, manager, appWidgetIds)
    }

    companion object {
        fun renderAll(context: Context) {
            val manager = AppWidgetManager.getInstance(context)
            val ids = manager.getAppWidgetIds(ComponentName(context, BookWidget::class.java))
            if (ids.isNotEmpty()) render(context, manager, ids)
        }

        private fun render(context: Context, manager: AppWidgetManager, ids: IntArray) {
            val state = WidgetStore(context).read()
            val cover = if (state.hasBook) WidgetCover(context.filesDir).bitmap() else null
            for (id in ids) {
                manager.updateAppWidget(id, views(context, state, cover))
            }
        }

        internal fun views(context: Context, state: WidgetState, cover: Bitmap?): RemoteViews {
            val views = RemoteViews(context.packageName, R.layout.widget_book)
            views.setOnClickPendingIntent(R.id.widget_root, openAppIntent(context))
            if (!state.hasBook) {
                views.setViewVisibility(R.id.widget_empty, View.VISIBLE)
                views.setViewVisibility(R.id.widget_book_info, View.GONE)
                views.setViewVisibility(R.id.widget_controls, View.GONE)
                views.setImageViewResource(R.id.widget_cover, R.drawable.ic_widget_placeholder)
                return views
            }
            views.setViewVisibility(R.id.widget_empty, View.GONE)
            views.setViewVisibility(R.id.widget_book_info, View.VISIBLE)
            views.setViewVisibility(R.id.widget_controls, View.VISIBLE)
            views.setTextViewText(
                R.id.widget_title,
                state.title.ifBlank { context.getString(R.string.widget_untitled) },
            )
            views.setTextViewText(R.id.widget_author, state.author)
            views.setViewVisibility(R.id.widget_author, if (state.author.isBlank()) View.GONE else View.VISIBLE)
            if (cover != null) {
                views.setImageViewBitmap(R.id.widget_cover, cover)
            } else {
                views.setImageViewResource(R.id.widget_cover, R.drawable.ic_widget_placeholder)
            }
            views.setImageViewResource(
                R.id.widget_play,
                if (state.isPlaying) R.drawable.ic_widget_pause else R.drawable.ic_widget_play,
            )
            views.setContentDescription(
                R.id.widget_play,
                context.getString(if (state.isPlaying) R.string.widget_pause else R.string.widget_play),
            )
            views.setOnClickPendingIntent(
                R.id.widget_play,
                actionIntent(context, WidgetActionReceiver.ACTION_PLAY_PAUSE, requestCode = 1),
            )
            views.setOnClickPendingIntent(
                R.id.widget_back,
                actionIntent(context, WidgetActionReceiver.ACTION_SKIP_BACK, requestCode = 2),
            )
            return views
        }

        private fun openAppIntent(context: Context): PendingIntent {
            val intent = Intent(context, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            return PendingIntent.getActivity(
                context,
                0,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        }

        private fun actionIntent(context: Context, action: String, requestCode: Int): PendingIntent {
            val intent = Intent(context, WidgetActionReceiver::class.java).setAction(action)
            return PendingIntent.getBroadcast(
                context,
                requestCode,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        }
    }
}
