@file:OptIn(ExperimentalTextApi::class)

package com.strictfocus

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.font.DeviceFontFamilyName
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight

/** The app's own font, thin for the big numbers. */
val Figtree = FontFamily(listOf(300, 400, 500, 600).map { font(R.font.figtree, it, figtreeWeight(it)) })

/** A font of the phone's own, by the name Android gives it. */
private fun phoneFont(name: String) = FontFamily(listOf(300, 400, 500, 600).map { Font(DeviceFontFamilyName(name), FontWeight(it)) })

/** The fonts that can be chosen for the words in the app. */
enum class AppFont(val label: String, val family: FontFamily) {
    Fokus("Figtree", Figtree),
    Phone("Phone's font", FontFamily.Default),
    Serif("Serif", FontFamily.Serif),
    Narrow("Narrow", phoneFont("sans-serif-condensed")),
    Casual("Casual", phoneFont("casual")),
    Mono("Typewriter", FontFamily.Monospace);

    companion object {
        /** The chosen one. A change shows everywhere at once. */
        var now by mutableStateOf(Fokus)
            private set

        private fun prefs(context: Context) = context.getSharedPreferences("strictfocus_preferences", Context.MODE_PRIVATE)
        fun init(context: Context) {
            now = entries.find { it.name == prefs(context).getString("font", null) } ?: Fokus
        }

        fun choose(context: Context, font: AppFont) {
            now = font
            prefs(context).edit().putString("font", font.name).apply()
        }
    }
}

/** Everything in the app is written in the chosen font. */
val UiFont: FontFamily get() = AppFont.now.family

/** All fonts, each written in itself. */
@Composable
internal fun FontChoice(isDark: Boolean, onChoose: (AppFont) -> Unit) = Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
    FieldLabel(isDark, "Font")
    Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        AppFont.entries.chunked(2).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                row.forEach { font ->
                    val on = font == AppFont.now
                    Box(
                        Modifier.weight(1f).heightIn(min = 48.dp).clip(ButtonShape).background(fieldColor(isDark))
                            .border(if (on) 2.dp else 1.dp, if (on) mainTextColor(isDark) else lineColor(isDark), ButtonShape)
                            .selectable(on, role = Role.RadioButton) { onChoose(font) }.padding(10.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(font.label, color = mainTextColor(isDark), fontSize = 15.sp, fontFamily = font.family, textAlign = TextAlign.Center)
                    }
                }
            }
        }
    }
}

/** A soft serif, only for the Classic clock. */
val SerifFont = FontFamily(font(R.font.fraunces, 560, 560))

/** Figtree's lines are thinner than its numbers say, so each weight is drawn heavier. The notification layouts have the same numbers. */
internal fun figtreeWeight(weight: Int) = when (weight) {
    300 -> 320
    400 -> 440
    500 -> 590
    600 -> 700
    else -> weight
}

val NumberWeight = FontWeight(300)
val HeadingWeight = FontWeight(400)
val PanelWeight = FontWeight(500)
val LabelWeight = FontWeight(500)

private fun font(file: Int, weight: Int, drawn: Int) = Font(file, FontWeight(weight), variationSettings = FontVariation.Settings(FontVariation.weight(drawn)))
