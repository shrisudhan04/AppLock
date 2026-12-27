package com.strictfocus

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** The clock the user made: its two colors (always opaque) and how the numbers are drawn. */
data class ClockStyle(val background: Int, val digits: Int, val font: ClockFont) {
    fun write() = "%08X|%08X|%s".format(java.util.Locale.US, background, digits, font.name)

    companion object {
        val START = ClockStyle(0xFF173B35.toInt(), 0xFFF3E9D2.toInt(), ClockFont.Classic)

        /** Null when [text] isn't a clock. */
        fun read(text: String?): ClockStyle? = runCatching {
            val (background, digits, font) = text!!.split('|')
            fun color(part: String) = part.toLong(16).toInt() or 0xFF000000.toInt()
            ClockStyle(color(background), color(digits), ClockFont.entries.first { it.name == font })
        }.getOrNull()
    }
}

/** From 1 (the same) to 21 (black on white). */
internal fun contrast(a: Color, b: Color): Float {
    val one = a.luminance() + 0.05f
    val two = b.luminance() + 0.05f
    return maxOf(one, two) / minOf(one, two)
}

private val SWATCHES = listOf(
    "White" to 0xFFF7F8FA, "Sand" to 0xFFF3E9D2, "Yellow" to 0xFFFACC15, "Orange" to 0xFFF97316, "Red" to 0xFFDC2626, "Pink" to 0xFFF472B6, "Lilac" to 0xFFC4B5FD,
    "Black" to 0xFF05070D, "Navy" to 0xFF0D1220, "Blue" to 0xFF2F55D4, "Sky" to 0xFF7DD3FC, "Mint" to 0xFF5EEAB5, "Forest" to 0xFF173B35, "Purple" to 0xFF6D28D9
).map { (name, color) -> name to color.toInt() }

private enum class Part { Background, Numbers, Font }

/** Colors and font of the user's own clock, with the clock itself on top. */
@Composable
fun OwnClockDialog(isDark: Boolean, saved: ClockStyle, onDismiss: () -> Unit, onSave: (ClockStyle) -> Unit) {
    var style by remember { mutableStateOf(saved) }
    var part by remember { mutableStateOf(Part.Background) }
    OneDialog(isDark, "Your own clock", onDismiss, footer = {
        OneButton(isDark, "Cancel", ButtonKind.Ghost, onClick = onDismiss)
        OneButton(isDark, "Save", ButtonKind.Primary) { onSave(style) }
    }) {
        val shape = RoundedCornerShape(10.dp)
        ClockFace(
            ClockLook.Own, isDark, "25:00", 0.7f, Modifier.fillMaxWidth().height(130.dp).clip(shape).border(1.dp, lineColor(isDark), shape), style
        )
        if (contrast(Color(style.background), Color(style.digits)) < 2f) {
            Note(isDark, "The numbers are hard to see on this background.", warningColor(isDark))
        }
        Segmented(isDark, listOf(Segment(Part.Background, "Background"), Segment(Part.Numbers, "Numbers"), Segment(Part.Font, "Font")), part, fill = true) { part = it }
        when (part) {
            Part.Background -> key(part) { ColorPick(isDark, style.background) { style = style.copy(background = it) } }
            Part.Numbers -> key(part) { ColorPick(isDark, style.digits) { style = style.copy(digits = it) } }
            Part.Font -> Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                ClockFont.entries.chunked(3).forEach { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        row.forEach { font -> FontTile(isDark, style.copy(font = font), font == style.font, Modifier.weight(1f)) { style = style.copy(font = font) } }
                        repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
        }
    }
}

@Composable
private fun FontTile(isDark: Boolean, style: ClockStyle, chosen: Boolean, modifier: Modifier, onChoose: () -> Unit) {
    val shape = RoundedCornerShape(10.dp)
    Column(modifier.clip(shape).selectable(chosen, role = Role.RadioButton, onClick = onChoose), horizontalAlignment = Alignment.CenterHorizontally) {
        ClockFace(
            ClockLook.Own, isDark, "25", 0.7f,
            Modifier.fillMaxWidth().height(60.dp).clip(shape).border(if (chosen) 2.dp else 1.dp, if (chosen) sunColor(isDark) else lineColor(isDark), shape), style
        )
        Text(
            style.font.label, color = if (chosen) accentTextColor(isDark) else mutedColor(isDark), fontSize = 13.sp,
            fontWeight = if (chosen) LabelWeight else FontWeight.Normal, fontFamily = UiFont, modifier = Modifier.padding(vertical = 6.dp)
        )
    }
}

/** Ready colors, and any other one: how strong and light in the square, which color in the bar. */
@Composable
private fun ColorPick(isDark: Boolean, color: Int, onChange: (Int) -> Unit) {
    val change by rememberUpdatedState(onChange)
    // Kept apart from the color: grey and black have no hue of their own to go back to.
    var hsv by remember { mutableStateOf(FloatArray(3).also { android.graphics.Color.colorToHSV(color, it) }) }
    fun pick(next: FloatArray) {
        hsv = next
        change(android.graphics.Color.HSVToColor(next))
    }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SWATCHES.chunked(7).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { (name, swatch) ->
                    val chosen = swatch == color
                    Box(
                        Modifier.weight(1f).aspectRatio(1f).clip(CircleShape).selectable(chosen, role = Role.RadioButton) {
                            hsv = FloatArray(3).also { android.graphics.Color.colorToHSV(swatch, it) }
                            change(swatch)
                        }.background(Color(swatch)).border(1.dp, strongLineColor(isDark), CircleShape).semantics { contentDescription = name },
                        contentAlignment = Alignment.Center
                    ) {
                        if (chosen) Icon(
                            Lucide.Check, contentDescription = null, modifier = Modifier.size(18.dp),
                            tint = if (Color(swatch).luminance() > 0.35f) Color(0xFF0D1220) else Color.White
                        )
                    }
                }
            }
        }
        Spacer(Modifier.height(2.dp))
        Note(isDark, "Or any other color")
        val shape = RoundedCornerShape(10.dp)
        Canvas(
            Modifier.fillMaxWidth().height(120.dp).clip(shape).border(1.dp, lineColor(isDark), shape).semantics { contentDescription = "How strong and light" }
                .touched { x, y -> pick(floatArrayOf(hsv[0], x, 1f - y)) }
        ) {
            drawRect(Brush.horizontalGradient(listOf(Color.White, Color.hsv(hsv[0].coerceIn(0f, 360f), 1f, 1f))))
            drawRect(Brush.verticalGradient(listOf(Color.Transparent, Color.Black)))
            val r = 9.dp.toPx()
            val at = Offset((size.width * hsv[1]).coerceIn(r, size.width - r), (size.height * (1f - hsv[2])).coerceIn(r, size.height - r))
            drawCircle(Color.Black.copy(alpha = 0.35f), r + 1.dp.toPx(), at)
            drawCircle(Color(color), r, at)
            drawCircle(Color.White, r, at, style = Stroke(2.5.dp.toPx()))
        }
        Canvas(
            Modifier.fillMaxWidth().height(28.dp).clip(CircleShape).semantics { contentDescription = "Which color" }
                .touched { x, _ -> pick(floatArrayOf(x * 360f, if (hsv[1] < 0.05f) 0.7f else hsv[1], if (hsv[2] < 0.08f) 0.7f else hsv[2])) }
        ) {
            drawRect(Brush.horizontalGradient((0..6).map { Color.hsv(it * 60f, 1f, 1f) }))
            val r = 11.dp.toPx()
            val at = Offset((size.width * hsv[0] / 360f).coerceIn(size.height / 2, size.width - size.height / 2), size.height / 2)
            drawCircle(Color.Black.copy(alpha = 0.35f), r + 1.dp.toPx(), at)
            drawCircle(Color.hsv(hsv[0].coerceIn(0f, 360f), 1f, 1f), r, at)
            drawCircle(Color.White, r, at, style = Stroke(2.5.dp.toPx()))
        }
    }
}

/** Where the finger is, both ways from 0 to 1. The page doesn't scroll along. */
private fun Modifier.touched(onMove: (Float, Float) -> Unit) = composed {
    val move by rememberUpdatedState(onMove)
    pointerInput(Unit) {
        fun tell(at: Offset) = move((at.x / size.width).coerceIn(0f, 1f), (at.y / size.height).coerceIn(0f, 1f))
        awaitEachGesture {
            val down = awaitFirstDown()
            down.consume()
            tell(down.position)
            while (true) {
                val finger = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                if (!finger.pressed) break
                tell(finger.position)
                finger.consume()
            }
        }
    }
}
