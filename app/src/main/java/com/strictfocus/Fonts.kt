@file:OptIn(ExperimentalTextApi::class)

package com.strictfocus

import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight

/** Everything in the app: Outfit, thin for the big numbers. */
val UiFont = variableFont(R.font.outfit, 300, 400, 500, 600)

/** A soft serif, only for the Classic clock. */
val SerifFont = variableFont(R.font.fraunces, 560)

val NumberWeight = FontWeight(300)
val HeadingWeight = FontWeight(400)
val PanelWeight = FontWeight(500)
val LabelWeight = FontWeight(500)

private fun variableFont(file: Int, vararg weights: Int) = FontFamily(
    weights.map { Font(file, FontWeight(it), variationSettings = FontVariation.Settings(FontVariation.weight(it))) }
)
