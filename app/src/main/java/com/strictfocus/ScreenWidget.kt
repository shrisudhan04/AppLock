package com.strictfocus

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.view.View
import android.widget.RemoteViews
import androidx.compose.ui.graphics.toArgb
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/** On the home screen: the time on the phone today, and the app that took most of it. */
class ScreenWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        val pending = goAsync()
        CoroutineScope(Dispatchers.Main).launch {
            runCatching { ScreenTime.refresh(context) }
            update(context, force = true)
            pending?.finish()
        }
    }

    companion object {
        private var shown: Any? = null

        fun isUsed(context: Context): Boolean = runCatching {
            AppWidgetManager.getInstance(context)?.getAppWidgetIds(ComponentName(context, ScreenWidget::class.java))?.isNotEmpty() == true
        }.getOrDefault(false)

        /** Shows what was read last, when that is something new. */
        fun update(context: Context, force: Boolean = false) {
            val state = texts(context) to Look.isDark(context)
            if (!force && state == shown || !isUsed(context)) return
            runCatching {
                AppWidgetManager.getInstance(context).updateAppWidget(ComponentName(context, ScreenWidget::class.java), views(context))
                shown = state
            }
        }

        /** The total, and the app that took most of it. */
        private fun texts(context: Context): Pair<String, String?> {
            val today = ScreenTime.today.value
            val top = today?.most()?.firstOrNull()?.first
            return when {
                !hasUsageAccess(context) -> "Off" to "Tap to turn it on"
                today == null -> "0 min" to null
                else -> useText(today.total) to top?.let { "Mostly ${appName(context, it)}" }
            }
        }

        internal fun views(context: Context): RemoteViews {
            val isDark = Look.isDark(context)
            val (main, more) = texts(context)
            val title = "Screen time today"
            fun small(text: String) = FocusWidget.words(context, text, R.font.figtree, 500, 13f, mutedColor(isDark).toArgb())
            return RemoteViews(context.packageName, if (isDark) R.layout.screen_widget_dark else R.layout.screen_widget_light).apply {
                setInt(R.id.widget, "setBackgroundResource", Blend.now.widget(isDark))
                setImageViewBitmap(R.id.widget_title, small(title))
                setContentDescription(R.id.widget_title, title)
                setImageViewBitmap(R.id.widget_text, FocusWidget.words(context, main, R.font.figtree, 300, 34f, mainTextColor(isDark).toArgb()))
                setContentDescription(R.id.widget_text, main)
                setViewVisibility(R.id.widget_more, if (more == null) View.GONE else View.VISIBLE)
                if (more != null) {
                    setImageViewBitmap(R.id.widget_more, small(more))
                    setContentDescription(R.id.widget_more, more)
                }
                setOnClickPendingIntent(
                    R.id.widget, PendingIntent.getActivity(
                        context, 5, ScreenTimeActivity.intent(context).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
                        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
                    )
                )
            }
        }
    }
}
