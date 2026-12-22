@file:OptIn(ExperimentalTextApi::class)

package com.strictfocus

import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight

/** Headings and big numbers: Fraunces, a soft serif. */
val DisplayFont = variableFont(R.font.fraunces, 400, 480, 560)

/** Everything else: Onest. */
val UiFont = variableFont(R.font.onest, 400, 500, 550, 600, 620)

/** The weights Daybook draws its text with (src/styles/ui.css). Rows use Medium, 500. */
val HeadingWeight = FontWeight(560)
val PanelWeight = FontWeight(620)
val LabelWeight = FontWeight(550)

private fun variableFont(file: Int, vararg weights: Int) = FontFamily(
    weights.map { Font(file, FontWeight(it), variationSettings = FontVariation.Settings(FontVariation.weight(it))) }
)
