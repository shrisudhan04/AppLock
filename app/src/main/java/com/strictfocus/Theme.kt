package com.strictfocus

import android.content.Context
import java.util.Calendar
import androidx.compose.ui.unit.Dp
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.material3.LocalRippleConfiguration
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp

/** Day sky: white ground, soft skies and one warm sun. In the evening the same in the colors of dusk. */

internal fun backgroundColor(isDark: Boolean) = if (isDark) Color(0xFF17152A) else Color(0xFFFFFFFF)
internal fun surfaceColor(isDark: Boolean) = if (isDark) Color(0xFF211E3A) else Color(0xFFFFFFFF)
internal fun fieldColor(isDark: Boolean) = if (isDark) Color(0xFF29264A) else blended(0.42f) ?: Color(0xFFF3F5FE)
internal fun raisedColor(isDark: Boolean) = if (isDark) Color(0xFF322E56) else blended(0.78f) ?: Color(0xFFEBEEFB)

/** White with a little of the chosen blend. */
private fun blended(part: Float): Color? = Blend.now.sky(false)?.let { lerp(Color.White, lerp(it.air, it.airTo, 0.5f), part) }

internal fun lineColor(isDark: Boolean) = if (isDark) Color(0xFF2D2A4C) else Color(0xFFEDEFF8)
internal fun strongLineColor(isDark: Boolean) = if (isDark) Color(0xFF565080) else Color(0xFFC3C9E4)
internal fun mainTextColor(isDark: Boolean) = if (isDark) Color(0xFFECE9FA) else Color(0xFF3A3357)
internal fun mutedColor(isDark: Boolean) = if (isDark) Color(0xFFBDB7D8) else Color(0xFF5F587C)
internal fun faintColor(isDark: Boolean) = if (isDark) Color(0xFF9B95BB) else Color(0xFF716A8E)
internal fun accentColor(isDark: Boolean) = toneColor(isDark, Tone.Blue)
internal fun accentSoftColor(isDark: Boolean) = fieldColor(isDark)
internal fun accentTextColor(isDark: Boolean) = mainTextColor(isDark)
internal fun successColor(isDark: Boolean) = toneColor(isDark, Tone.Green)
internal fun successSoftColor(isDark: Boolean) = toneSoft(isDark, Tone.Green)
internal fun warningColor(isDark: Boolean) = toneColor(isDark, Tone.Amber)
internal fun warningSoftColor(isDark: Boolean) = if (isDark) Color(0xFF3A3148) else Color(0xFFFFF4DC)
internal fun dangerColor(isDark: Boolean) = toneColor(isDark, Tone.Red)

/** The sun: bars, ticks and what is switched on. */
internal fun sunColor(isDark: Boolean) = Blend.now.sky(isDark)?.sun ?: if (isDark) Color(0xFFFFD27A) else Color(0xFFFFD98A)

/** The one button that matters, and what is written on it. */
internal fun mainButtonColor(isDark: Boolean) = Blend.now.sky(isDark)?.let { lerp(it.sun, Color.White, if (isDark) 0.12f else 0.25f) } ?: if (isDark) Color(0xFFFFDB93) else Color(0xFFFFE3A8)
internal fun onSunColor(isDark: Boolean) = if (isDark) Color(0xFF3B2900) else Color(0xFF4F3700)

/** What a color says: the articles of German nouns, how well a word is known, what went wrong. */
internal enum class Tone { Blue, Teal, Purple, Orange, Pink, Green, Amber, Red, Gray }

/** For text and lines. */
internal fun toneColor(isDark: Boolean, tone: Tone) = when (tone) {
    Tone.Blue -> if (isDark) Color(0xFFA9B9FB) else Color(0xFF3F56B0)
    Tone.Teal -> if (isDark) Color(0xFF7FD0C8) else Color(0xFF1F6F6B)
    Tone.Purple -> if (isDark) Color(0xFFBFB2F7) else Color(0xFF6450B0)
    Tone.Orange -> if (isDark) Color(0xFFF2B193) else Color(0xFFA04A26)
    Tone.Pink -> if (isDark) Color(0xFFF2A9BF) else Color(0xFFA33A5C)
    Tone.Green -> if (isDark) Color(0xFF93D3A2) else Color(0xFF2F7045)
    Tone.Amber -> if (isDark) Color(0xFFFFD98A) else Color(0xFF7F5A00)
    Tone.Red -> if (isDark) Color(0xFFF5A29C) else Color(0xFFB3353B)
    Tone.Gray -> if (isDark) Color(0xFFBDB7D8) else Color(0xFF5F587C)
}

/** A soft patch of the color, for drawings, badges and stamps. */
internal fun toneFill(isDark: Boolean, tone: Tone) = if (isDark) toneColor(true, tone) else when (tone) {
    Tone.Blue -> Color(0xFFC9D5FF)
    Tone.Teal -> Color(0xFFBCE3DE)
    Tone.Purple -> Color(0xFFD6D0F3)
    Tone.Orange -> Color(0xFFFBD0BE)
    Tone.Pink -> Color(0xFFF8CDD6)
    Tone.Green -> Color(0xFFC6E6CA)
    Tone.Amber -> Color(0xFFFFE3A8)
    Tone.Red -> Color(0xFFF8C9C7)
    Tone.Gray -> Color(0xFFE4E7F5)
}

/** On a [toneFill]. */
internal fun toneOn(isDark: Boolean, tone: Tone) = if (isDark) Color(0xFF1B1830) else when (tone) {
    Tone.Blue -> Color(0xFF25356F)
    Tone.Teal -> Color(0xFF164E4B)
    Tone.Purple -> Color(0xFF3F327A)
    Tone.Orange -> Color(0xFF6B2F15)
    Tone.Pink -> Color(0xFF6E2340)
    Tone.Green -> Color(0xFF1F4D2E)
    Tone.Amber -> Color(0xFF4F3700)
    Tone.Red -> Color(0xFF74201F)
    Tone.Gray -> Color(0xFF3A3357)
}

/** For drawings: soft, and still clear on the ground. */
internal fun softTone(isDark: Boolean, tone: Tone) = if (tone == Tone.Amber) sunColor(isDark) else lerp(toneFill(isDark, tone), toneColor(isDark, tone), if (isDark) 0.1f else 0.3f)

/** One of the soft colors for what comes in a row, such as badges and sessions. */
internal fun toneOf(number: Int): Tone = listOf(Tone.Amber, Tone.Orange, Tone.Purple, Tone.Teal, Tone.Pink, Tone.Green, Tone.Blue)[(number - 1).mod(7)]

/** Behind a text in the color. */
internal fun toneSoft(isDark: Boolean, tone: Tone) =
    if (tone == Tone.Blue) fieldColor(isDark) else lerp(surfaceColor(isDark), toneFill(isDark, tone), if (isDark) 0.14f else 0.38f)

/** Light, dark, or by the time of day: dusk from eight in the evening until six. */
enum class Look(val label: String) {
    Auto("By time of day"), Light("Light"), Dark("Dark");

    fun isDark(hour: Int = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)) = if (this == Auto) hour >= 20 || hour < 6 else this == Dark

    companion object {
        private fun prefs(context: Context) = context.getSharedPreferences("strictfocus_preferences", Context.MODE_PRIVATE)
        fun of(name: String?) = entries.find { it.name == name } ?: Auto
        fun chosen(context: Context) = of(prefs(context).getString("look", null))
        fun choose(context: Context, look: Look) = prefs(context).edit().putString("look", look.name).apply()
        fun isDark(context: Context) = chosen(context).isDark()
    }
}

/** The window behind the screen, which shows until the first picture is drawn, follows the app's theme and not the phone's. */
internal fun android.app.Activity.paintWindow(isDark: Boolean) {
    window.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(backgroundColor(isDark).toArgb()))
    // Android remembers this and uses it for the empty window it shows while the app starts.
    if (android.os.Build.VERSION.SDK_INT >= 31) getSystemService(android.app.UiModeManager::class.java)
        ?.setApplicationNightMode(if (isDark) android.app.UiModeManager.MODE_NIGHT_YES else android.app.UiModeManager.MODE_NIGHT_NO)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StrictFocusTheme(isDark: Boolean, content: @Composable () -> Unit) {
    val base = if (isDark) darkColorScheme() else lightColorScheme()
    MaterialTheme(
        colorScheme = base.copy(
            primary = sunColor(isDark),
            onPrimary = onSunColor(isDark),
            primaryContainer = accentSoftColor(isDark),
            onPrimaryContainer = accentTextColor(isDark),
            secondary = accentColor(isDark),
            onSecondary = onSunColor(isDark),
            secondaryContainer = accentSoftColor(isDark),
            onSecondaryContainer = accentTextColor(isDark),
            tertiary = accentColor(isDark),
            onTertiary = onSunColor(isDark),
            tertiaryContainer = accentSoftColor(isDark),
            onTertiaryContainer = accentTextColor(isDark),
            background = backgroundColor(isDark),
            onBackground = mainTextColor(isDark),
            surface = surfaceColor(isDark),
            onSurface = mainTextColor(isDark),
            surfaceVariant = raisedColor(isDark),
            onSurfaceVariant = mutedColor(isDark),
            surfaceTint = surfaceColor(isDark),
            surfaceContainerLowest = surfaceColor(isDark),
            surfaceContainerLow = surfaceColor(isDark),
            surfaceContainer = surfaceColor(isDark),
            surfaceContainerHigh = surfaceColor(isDark),
            surfaceContainerHighest = raisedColor(isDark),
            outline = strongLineColor(isDark),
            outlineVariant = lineColor(isDark),
            error = dangerColor(isDark)
        ),
        shapes = Shapes(
            extraSmall = RoundedCornerShape(10.dp),
            small = RoundedCornerShape(14.dp),
            medium = RoundedCornerShape(18.dp),
            large = RoundedCornerShape(24.dp),
            extraLarge = RoundedCornerShape(28.dp)
        ),
        typography = SkyType,
    ) {
        // No ripples and no extra room around small buttons.
        CompositionLocalProvider(
            LocalIndication provides PressFade, LocalRippleConfiguration provides null,
            LocalMinimumInteractiveComponentSize provides Dp.Unspecified, content = content
        )
    }
}

private fun text(size: Int, weight: FontWeight = FontWeight.Normal) = TextStyle(
    fontFamily = UiFont, fontSize = size.sp, fontWeight = weight, lineHeight = 1.5.em, letterSpacing = 0.em
)

private fun heading(size: Int, weight: FontWeight = HeadingWeight) = TextStyle(
    fontFamily = UiFont, fontSize = size.sp, fontWeight = weight, lineHeight = 1.2.em, letterSpacing = (-0.02).em
)

private val SkyType get() = Typography(
    displayLarge = heading(48, NumberWeight),
    displayMedium = heading(48, NumberWeight),
    displaySmall = heading(26),
    headlineLarge = heading(26),
    headlineMedium = heading(22),
    headlineSmall = heading(22),
    titleLarge = heading(22),
    titleMedium = text(17, PanelWeight),
    titleSmall = text(13, LabelWeight),
    bodyLarge = text(15),
    bodyMedium = text(13),
    bodySmall = text(12),
    labelLarge = text(13, LabelWeight),
    labelMedium = text(12, FontWeight.Medium),
    labelSmall = text(12, FontWeight.Medium)
)
