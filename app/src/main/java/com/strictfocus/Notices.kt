package com.strictfocus

import android.app.PendingIntent
import android.content.Context
import android.os.SystemClock
import android.view.View
import android.widget.RemoteViews
import androidx.compose.ui.graphics.toArgb
import androidx.core.app.NotificationCompat

/** Gives every notification the look of the app: a card in its theme, with its font and a soft badge. */
internal object Notices {
    class Button(val label: String, val action: PendingIntent)

    /** [left] counts down in the notification. The plain title and text stay in it, for watches and screen readers. */
    fun dress(
        context: Context, channel: String, title: String, text: String, tone: Tone, icon: Int, left: Long? = null, button: Button? = null
    ): NotificationCompat.Builder {
        val dark = isDark(context)
        val until = left?.let { SystemClock.elapsedRealtime() + it }
        fun views(layout: Int) = RemoteViews(context.packageName, layout).apply {
            setInt(R.id.note, "setBackgroundResource", if (dark) R.drawable.note_dark else R.drawable.note_light)
            setInt(R.id.note_badge, "setColorFilter", toneFill(dark, tone).toArgb())
            setImageViewResource(R.id.note_icon, icon)
            setInt(R.id.note_icon, "setColorFilter", toneOn(dark, tone).toArgb())
            setTextViewText(R.id.note_title, title)
            setTextColor(R.id.note_title, mainTextColor(dark).toArgb())
            setTextViewText(R.id.note_text, text)
            setTextColor(R.id.note_text, mutedColor(dark).toArgb())
            if (until != null) {
                setViewVisibility(R.id.note_time, View.VISIBLE)
                setTextColor(R.id.note_time, mainTextColor(dark).toArgb())
                setChronometerCountDown(R.id.note_time, true)
                setChronometer(R.id.note_time, until, null, true)
            }
            if (button != null) {
                setViewVisibility(R.id.note_button, View.VISIBLE)
                setInt(R.id.note_button_fill, "setColorFilter", mainButtonColor(dark).toArgb())
                setTextViewText(R.id.note_button_text, button.label)
                setTextColor(R.id.note_button_text, onSunColor(dark).toArgb())
                setOnClickPendingIntent(R.id.note_button, button.action)
            }
        }
        return NotificationCompat.Builder(context, channel).setSmallIcon(R.drawable.ic_stat_strictfocus)
            .setGroup(channel) // the phone would fold them together otherwise, without their look
            .setColor(toneColor(dark, tone).toArgb())
            .setContentTitle(title).setContentText(text).setShowWhen(false)
            .setStyle(NotificationCompat.DecoratedCustomViewStyle())
            .setCustomContentView(views(R.layout.note_small))
            .setCustomHeadsUpContentView(views(R.layout.note_small))
            .setCustomBigContentView(views(R.layout.note_big))
    }

    fun isDark(context: Context) = Look.isDark(context)

    /** What is shown now follows the theme, or comes back. The guard looks by itself. */
    fun showAgain(context: Context) {
        FocusWidget.update(context)
        FocusTimer.showAgain()
        FocusRounds.showAgain()
    }
}
