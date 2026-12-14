package com.strictfocus

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.os.SystemClock
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.util.TypedValue
import android.widget.RemoteViews
import kotlin.math.ceil

/** On the home screen: the time left of a block, the rounds or the timer, or what comes next. */
class FocusWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) = update(context)

    companion object {
        fun update(context: Context) {
            runCatching {
                val manager = AppWidgetManager.getInstance(context) ?: return
                val ids = manager.getAppWidgetIds(ComponentName(context, FocusWidget::class.java))
                if (ids.isNotEmpty()) manager.updateAppWidget(ids, views(context))
            }
        }

        /** A widget can't use the app's fonts, so every word is a picture: it shows when something ends, as a running time would be in the phone's font. */
        private fun words(context: Context, text: String, font: Int, weight: Int, size: Float, color: Int): Bitmap {
            val scale = context.resources.displayMetrics
            val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                typeface = context.resources.getFont(font)
                fontVariationSettings = "'wght' $weight"
                textSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, size, scale)
                this.color = color
            }
            val width = ceil(Layout.getDesiredWidth(text, paint)).toInt().coerceIn(1, (170 * scale.density).toInt())
            val layout = StaticLayout.Builder.obtain(text, 0, text.length, paint, width)
                .setAlignment(Layout.Alignment.ALIGN_CENTER).setMaxLines(2).build()
            return Bitmap.createBitmap(width, layout.height, Bitmap.Config.ARGB_8888).also { layout.draw(Canvas(it)) }
        }

        internal fun views(context: Context): RemoteViews {
            val isDark = context.getSharedPreferences("strictfocus_preferences", Context.MODE_PRIVATE).getBoolean("dark_theme", true)
            val views = RemoteViews(context.packageName, if (isDark) R.layout.widget_dark else R.layout.widget_light)
            val now = FocusClock.now()
            val clock = SystemClock.elapsedRealtime()
            val active = StrictLockManager.activeRules(now)
            val phase = FocusRounds.phase(clock)?.takeIf { !it.isOver }
            val timer = FocusTimer.state.value
            var openTimer = false

            val (title, left) = when {
                phase != null -> {
                    openTimer = true
                    (if (phase.isBreak) "Break until" else "Round ${phase.round} of ${FocusRounds.settings.value.count} until") to phase.left
                }
                active.isNotEmpty() -> "${appCount(active.map { it.packageName }.distinct().size)} blocked until" to
                        active.maxOf { it.endMillis } - now
                timer.isRunning && !timer.isOver(clock) -> {
                    openTimer = true
                    "Timer until" to timer.left(clock)
                }
                else -> {
                    val next = StrictLockManager.nextStart(now)
                    (if (next == null) "StrictFocus" else "Next block ${formatDay(next)}, ${formatTime(next)}") to null
                }
            }
            val strong = if (isDark) 0xFFE5E9F3.toInt() else 0xFF182034.toInt()
            views.setImageViewBitmap(
                R.id.widget_title, words(context, title, R.font.onest, 500, 13f, if (isDark) 0xFFA8B1C5.toInt() else 0xFF4A5468.toInt())
            )
            views.setContentDescription(R.id.widget_title, title)
            val main = if (left == null) context.getString(R.string.widget_idle) else formatTime(now + left)
            views.setImageViewBitmap(R.id.widget_text, words(context, main, R.font.fraunces, 560, if (left == null) 22f else 30f, strong))
            views.setContentDescription(R.id.widget_text, main)

            val open = PendingIntent.getActivity(
                context, if (openTimer) 3 else 2,
                Intent(context, MainActivity::class.java).putExtra(MainActivity.OPEN_TIMER, openTimer)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
            views.setOnClickPendingIntent(R.id.widget, open)
            return views
        }
    }
}
