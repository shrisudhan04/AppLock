package com.strictfocus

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

/** Onedesk's theme: cool paper with an ink-blue accent (the colors of its src/styles/tokens.css). */

internal fun backgroundColor(isDark: Boolean) = if (isDark) Color(0xFF0D1220) else Color(0xFFEEF1F5)
internal fun surfaceColor(isDark: Boolean) = if (isDark) Color(0xFF141A2A) else Color(0xFFFFFFFF)
internal fun fieldColor(isDark: Boolean) = if (isDark) Color(0xFF192033) else Color(0xFFF7F8FA)
internal fun raisedColor(isDark: Boolean) = if (isDark) Color(0xFF0A0E19) else Color(0xFFE5E9F0)
internal fun lineColor(isDark: Boolean) = if (isDark) Color(0xFF242D43) else Color(0xFFDDE2EA)
internal fun strongLineColor(isDark: Boolean) = if (isDark) Color(0xFF36415E) else Color(0xFFC3CAD6)
internal fun mainTextColor(isDark: Boolean) = if (isDark) Color(0xFFE5E9F3) else Color(0xFF182034)
internal fun mutedColor(isDark: Boolean) = if (isDark) Color(0xFFA8B1C5) else Color(0xFF4A5468)
internal fun faintColor(isDark: Boolean) = if (isDark) Color(0xFF8089A0) else Color(0xFF6F788B)
internal fun accentColor(isDark: Boolean) = if (isDark) Color(0xFF7F97F8) else Color(0xFF2F55D4)
internal fun accentSoftColor(isDark: Boolean) = if (isDark) Color(0xFF1D2850) else Color(0xFFE6ECFC)
internal fun accentTextColor(isDark: Boolean) = if (isDark) Color(0xFFA9B9FB) else Color(0xFF2442A8)
internal fun onAccentColor(isDark: Boolean) = if (isDark) Color(0xFF0D1220) else Color(0xFFFFFFFF)
internal fun successColor(isDark: Boolean) = if (isDark) Color(0xFF4FC17E) else Color(0xFF1F7A44)
internal fun successSoftColor(isDark: Boolean) = if (isDark) Color(0xFF15301F) else Color(0xFFE3F3E9)
internal fun warningColor(isDark: Boolean) = if (isDark) Color(0xFFF0B43C) else Color(0xFF9A6A00)
internal fun warningSoftColor(isDark: Boolean) = if (isDark) Color(0xFF352A12) else Color(0xFFFDF1D8)
internal fun dangerColor(isDark: Boolean) = if (isDark) Color(0xFFF2766D) else Color(0xFFC4372F)

/** The colors of Onedesk's statuses (its src/styles/modules.css). Every section has one, and its buttons share it. */
internal enum class Tone { Blue, Teal, Purple, Orange, Pink, Green, Amber, Red, Gray }

/** The full color: a filled button, or the text of a light one. */
internal fun toneColor(isDark: Boolean, tone: Tone) = when (tone) {
    Tone.Blue -> accentColor(isDark)
    Tone.Teal -> if (isDark) Color(0xFF35C6AF) else Color(0xFF00756A)
    Tone.Purple -> if (isDark) Color(0xFFAB9DF6) else Color(0xFF6446D1)
    Tone.Orange -> if (isDark) Color(0xFFF08D55) else Color(0xFFB4490F)
    Tone.Pink -> if (isDark) Color(0xFFF08FBA) else Color(0xFFB3376E)
    Tone.Green -> successColor(isDark)
    Tone.Amber -> if (isDark) Color(0xFFF0B43C) else Color(0xFF8F6200)
    Tone.Red -> dangerColor(isDark)
    Tone.Gray -> if (isDark) Color(0xFF9AA4B8) else Color(0xFF5B6477)
}

/** Behind a light button, and the line around it. */
internal fun toneSoft(isDark: Boolean, tone: Tone) = lerp(surfaceColor(isDark), toneColor(isDark, tone), if (isDark) 0.17f else 0.10f)
internal fun toneLine(isDark: Boolean, tone: Tone) = lerp(surfaceColor(isDark), toneColor(isDark, tone), if (isDark) 0.42f else 0.36f)

/** What a card or pop-up gives to the buttons, choices and ticks in it. */
internal val LocalTone = androidx.compose.runtime.compositionLocalOf { Tone.Blue }

/** The section with this number, as the cards count them. */
internal fun toneOf(number: Int) = Tone.entries[(number - 1).mod(7)]
internal fun sectionColor(isDark: Boolean, tone: Int) = toneColor(isDark, toneOf(tone))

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
            primary = accentColor(isDark),
            onPrimary = onAccentColor(isDark),
            primaryContainer = accentSoftColor(isDark),
            onPrimaryContainer = accentTextColor(isDark),
            secondary = accentColor(isDark),
            onSecondary = onAccentColor(isDark),
            secondaryContainer = accentSoftColor(isDark),
            onSecondaryContainer = accentTextColor(isDark),
            tertiary = accentColor(isDark),
            onTertiary = onAccentColor(isDark),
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
            extraSmall = RoundedCornerShape(6.dp),
            small = RoundedCornerShape(6.dp),
            medium = RoundedCornerShape(10.dp),
            large = RoundedCornerShape(16.dp),
            extraLarge = RoundedCornerShape(16.dp)
        ),
        typography = DaybookType,
    ) {
        // No ripples and no extra room around small buttons, as in Onedesk.
        CompositionLocalProvider(
            LocalIndication provides PressFade, LocalRippleConfiguration provides null,
            LocalMinimumInteractiveComponentSize provides Dp.Unspecified, content = content
        )
    }
}

/** Daybook's text: its sizes and weights, and no extra space between letters. */
private fun text(size: Int, weight: FontWeight = FontWeight.Normal) = TextStyle(
    fontFamily = UiFont, fontSize = size.sp, fontWeight = weight, lineHeight = 1.5.em, letterSpacing = 0.em
)

private fun heading(size: Int) = TextStyle(
    fontFamily = DisplayFont, fontSize = size.sp, fontWeight = HeadingWeight, lineHeight = 1.2.em, letterSpacing = (-0.01).em
)

private val DaybookType = Typography(
    // The time picker's numbers are the only ones this big.
    displayLarge = heading(48),
    displayMedium = heading(40),
    displaySmall = heading(30),
    headlineLarge = heading(30),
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
