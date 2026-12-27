package com.strictfocus

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

/*
 * The circle over a word. It is a sun while the word is asked; with the answer it carries the article and
 * its color, and the sky behind the card takes that color too.
 */

/** The one article a card teaches: that of a noun, or of a pattern whose answer is an article. */
internal fun articleOf(card: WordCard): String? = when (card.category) {
    "Nouns" -> FIRST_ARTICLES.find(card.back)?.value
    "Patterns" -> card.back.trim()
    else -> null
}?.takeIf { it in setOf("der", "die", "das") }

/** Der is blue, die red and das green, as in Deutschly. */
internal fun articleTone(article: String) = when (article) { "der" -> Tone.Blue; "die" -> Tone.Red; else -> Tone.Green }

/** The sky behind a card whose article is in sight. */
internal fun articleSky(isDark: Boolean, article: String): Sky = when (article) {
    "der" -> plainSky(isDark, Hour.Morning)
    "die" -> if (isDark) Sky(Color(0xFF43263F), Color(0xFF5E3653), Color(0xFF93607E), Color(0xFFF5A29C)) else Sky(Color(0xFFFCE3E5), Color(0xFFF6CBD1), Color(0xFFE9AEB8), Color(0xFFF7A9A6))
    else -> if (isDark) Sky(Color(0xFF1F3B3A), Color(0xFF2D514D), Color(0xFF5A8478), Color(0xFFFFDB93)) else Sky(Color(0xFFE4F4E6), Color(0xFFC9E6CD), Color(0xFFA3CDAA), Color(0xFFFFE3A8))
}

/** Rises once and then only breathes, with a soft ring around it. */
@Composable
internal fun WordSun(isDark: Boolean, size: Dp) {
    val rise = remember { Animatable(0f) }
    LaunchedEffect(Unit) { rise.animateTo(1f, tween(900, easing = DaybookEase)) }
    val breath by rememberInfiniteTransition(label = "breath").animateFloat(0f, 1f, infiniteRepeatable(tween(2_600, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "breath")
    val sun = skyOf(isDark, Hour.Morning).sun
    Canvas(Modifier.size(size)) {
        val at = center + Offset(0f, (1f - rise.value) * this.size.height * 0.45f)
        val round = this.size.minDimension / 2 * 0.86f
        drawCircle(sun, round * (1.04f + 0.12f * breath), at, alpha = 0.28f * rise.value)
        drawCircle(sun, round, at, alpha = rise.value)
    }
}

/** The sun, now with the [article]: it grows into its place, and beats while the word is said. */
@Composable
internal fun ArticleSun(isDark: Boolean, article: String, size: Dp) {
    val grow = remember { Animatable(0.55f) }
    LaunchedEffect(Unit) { grow.animateTo(1f, spring(dampingRatio = 0.5f, stiffness = 260f)) }
    val color = remember { androidx.compose.animation.Animatable(skyOf(isDark, Hour.Morning).sun) }
    val tone = articleTone(article)
    LaunchedEffect(isDark) { color.animateTo(toneFill(isDark, tone), tween(420, easing = DaybookEase)) }
    val speaking by Speech.speaking.collectAsState()
    Box(
        Modifier.size(size).speaking(speaking == WORD).graphicsLayer { scaleX = grow.value; scaleY = grow.value }.clip(CircleShape).background(color.value),
        contentAlignment = Alignment.Center
    ) { ArticleText(article, toneOn(isDark, tone), size) }
}

/** Three suns to choose from. The one that was [chosen] grows and the others fade. */
@Composable
internal fun ArticleChoice(isDark: Boolean, size: Dp, gap: Dp, chosen: String?, onChoose: (String) -> Unit) = Row(horizontalArrangement = Arrangement.spacedBy(gap)) {
    listOf("der", "die", "das").forEachIndexed { i, article ->
        val come = remember { Animatable(0f) }
        LaunchedEffect(Unit) {
            delay(120L + i * 90)
            come.animateTo(1f, spring(dampingRatio = 0.6f, stiffness = 260f))
        }
        val seen by animateFloatAsState(if (chosen == null || chosen == article) 1f else 0.25f, tween(220), label = "seen")
        val large by animateFloatAsState(if (chosen == article) 1.12f else 1f, spring(dampingRatio = 0.5f, stiffness = 400f), label = "large")
        val tone = articleTone(article)
        Box(
            Modifier.size(size).graphicsLayer {
                scaleX = (0.6f + 0.4f * come.value) * large
                scaleY = scaleX
                translationY = (1f - come.value) * 18.dp.toPx()
                alpha = (come.value * seen).coerceIn(0f, 1f)
            }.clip(CircleShape).background(toneFill(isDark, tone)).clickable(enabled = chosen == null, role = Role.Button) { onChoose(article) },
            contentAlignment = Alignment.Center
        ) { ArticleText(article, toneOn(isDark, tone), size) }
    }
}

/** Grows with the phone's text size, but never out of its circle. */
@Composable
private fun ArticleText(article: String, color: Color, circle: Dp) {
    val text = with(LocalDensity.current) { minOf((circle.value * 0.29f).sp.toPx(), circle.toPx() * 0.4f).toSp() }
    androidx.compose.material3.Text(article, color = color, fontSize = text, fontFamily = UiFont, fontWeight = LabelWeight, maxLines = 1)
}

/** Comes up softly, [after] so many milliseconds. */
@Composable
internal fun Modifier.comesUp(after: Int): Modifier {
    val up = remember { Animatable(0f) }
    LaunchedEffect(Unit) { up.animateTo(1f, tween(420, delayMillis = after, easing = DaybookEase)) }
    return graphicsLayer { alpha = up.value; translationY = (1f - up.value) * 14.dp.toPx() }
}

/** The words of today, put down like a fan: all of them rest. */
@Composable
internal fun CardsDone(isDark: Boolean, modifier: Modifier) {
    val open = rememberGrow()
    val breath by rememberInfiniteTransition(label = "rest").animateFloat(0f, 1f, infiniteRepeatable(tween(2_600), RepeatMode.Reverse), label = "rest")
    val tones = listOf(Tone.Purple, Tone.Orange, Tone.Green)
    Canvas(modifier) {
        val h = size.height
        val wide = h * 0.52f
        val high = h * 0.72f
        val foot = Offset(size.width / 2, h * 1.05f)
        tones.forEachIndexed { i, tone ->
            rotate((listOf(-20f, 20f, 0f)[i]) * open.value * (0.94f + 0.06f * breath), foot) {
                val at = Offset(foot.x - wide / 2, h * 0.14f)
                drawRoundRect(toneSoft(isDark, tone), at, Size(wide, high), CornerRadius(h * 0.08f))
                drawRoundRect(softTone(isDark, tone), at, Size(wide, high), CornerRadius(h * 0.08f), Stroke(h * 0.025f))
            }
        }
        // The tick draws itself on the card in front.
        val c = Offset(size.width / 2, h * 0.5f)
        val a = c + Offset(-h * 0.11f, 0.01f * h)
        val b = c + Offset(-h * 0.03f, 0.09f * h)
        val d = c + Offset(h * 0.12f, -0.09f * h)
        val part = ((open.value - 0.4f) / 0.6f).coerceIn(0f, 1f)
        val color = softTone(isDark, Tone.Green)
        if (part > 0f) drawLine(color, a, a + (b - a) * (part * 2.5f).coerceAtMost(1f), h * 0.05f, StrokeCap.Round)
        if (part > 0.4f) drawLine(color, b, b + (d - b) * ((part - 0.4f) / 0.6f), h * 0.05f, StrokeCap.Round)
    }
}
