@file:OptIn(ExperimentalTextApi::class)

package com.strictfocus

import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight

/** Everything in the app: Figtree, thin for the big numbers. */
val UiFont = FontFamily(listOf(300, 400, 500, 600).map { font(R.font.figtree, it, figtreeWeight(it)) })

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
