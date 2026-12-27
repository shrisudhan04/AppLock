package com.strictfocus

import android.app.PendingIntent
import android.content.Context
import android.graphics.Bitmap
import android.os.Build
import android.os.SystemClock
import android.view.View
import android.widget.RemoteViews
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationCompat

/** The middle peak of the app icon. */
internal const val ICON_BLUE = 0xFF4A5FC4.toInt()

/** Gives every notification the look of the app: a piece of its sky with the sun, and over the hills when pulled open. */
internal object Notices {
    class Button(val label: String, val action: PendingIntent)

    /**
     * [left] counts down in the notification. [sun] is how high the sun stands, from 1 to 0 when it is down; leave it out
     * where nobody keeps it up to date. The plain title and text stay in it, for watches and screen readers.
     */
    fun dress(
        context: Context, channel: String, title: String, text: String, tone: Tone, icon: Int, left: Long? = null, button: Button? = null, sun: Float? = null
    ): NotificationCompat.Builder {
        val dark = isDark(context)
        val until = left?.let { SystemClock.elapsedRealtime() + it }
        val hour = hourOf(tone, left.takeIf { sun != null })
        val sky = skyOf(dark, hour)
        val land = if (Build.VERSION.SDK_INT >= 31) // cut to the round corners since then
            runCatching { landPicture(context, dark, hour, sun ?: 0.9f) }.getOrNull() // a notification without hills is better than none
        else null
        val air = if (Build.VERSION.SDK_INT >= 31 && sky.air != sky.airTo) runCatching { airPicture(sky) }.getOrNull() else null
        fun views(layout: Int) = RemoteViews(context.packageName, layout).apply {
            if (air != null) setImageViewBitmap(R.id.note_sky, air) else setInt(R.id.note_sky, "setColorFilter", sky.air.toArgb())
            if (layout == R.layout.note_small) {
                setInt(R.id.note_badge, "setColorFilter", (if (tone == Tone.Red) toneFill(dark, tone) else sky.sun).toArgb())
                setImageViewResource(R.id.note_icon, icon)
                setInt(R.id.note_icon, "setColorFilter", (if (tone == Tone.Red) toneOn(dark, tone) else onSunColor(false)).toArgb())
            } else if (land != null) setImageViewBitmap(R.id.note_land, land)
            else setViewVisibility(R.id.note_land, View.GONE)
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
            .setColor(ICON_BLUE) // always that of the app icon, whatever the notification says
            .setContentTitle(title).setContentText(text).setShowWhen(false)
            .setStyle(NotificationCompat.DecoratedCustomViewStyle())
            .setCustomContentView(views(R.layout.note_small))
            .setCustomHeadsUpContentView(views(R.layout.note_small))
            .setCustomBigContentView(views(R.layout.note_big))
    }

    /** The sky of a page that fits: the time of day while a block runs, night when something is done. */
    private fun hourOf(tone: Tone, left: Long?): Hour = when {
        left != null -> hourFor(((left + 59_999) / 60_000).toInt())
        tone == Tone.Green -> Hour.Night
        tone == Tone.Amber -> Hour.Noon
        tone == Tone.Red -> Hour.Dusk
        tone == Tone.Teal || tone == Tone.Orange -> Hour.Calm
        else -> Hour.Morning
    }

    /** Two colors that run into each other, small, as it is stretched. */
    private fun airPicture(sky: Sky): Bitmap = ImageBitmap(180, 60).also {
        CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, Canvas(it), Size(180f, 60f)) { air(sky) }
    }.asAndroidBitmap()

    /** The hills with the sun behind them, or the moon at night, and the ground at the bottom. */
    private fun landPicture(context: Context, dark: Boolean, hour: Hour, sun: Float): Bitmap {
        val density = Density(context.resources.displayMetrics.density.coerceAtMost(2.5f))
        val sky = skyOf(dark, hour)
        return with(density) {
            val size = Size(360.dp.toPx(), 44.dp.toPx())
            val picture = ImageBitmap(size.width.toInt(), size.height.toInt())
            CanvasDrawScope().draw(this, LayoutDirection.Ltr, Canvas(picture), size) {
                val high = 15.dp.toPx()
                val at = Offset(size.width * 0.72f, high + (38.dp.toPx() - high) * (1f - sun.coerceIn(0f, 1f)))
                if (hour == Hour.Night) {
                    moon(sky, at, 11.dp.toPx(), listOf(0.24f to 0.3f, 0.42f to 0.12f, 0.58f to 0.36f).map { (x, y) -> Offset(size.width * x, size.height * y) }, 1f)
                } else drawCircle(sky.sun, 13.dp.toPx(), at)
                land(sky, backgroundColor(dark), size.height, 0.5.dp.toPx())
            }
            picture.asAndroidBitmap()
        }
    }

    fun isDark(context: Context) = Look.isDark(context)

    /** What is shown now follows the theme, or comes back. The guard looks by itself. */
    fun showAgain(context: Context) {
        FocusWidget.update(context)
        ScreenWidget.update(context, force = true)
        FocusTimer.showAgain()
        FocusRounds.showAgain()
    }
}
