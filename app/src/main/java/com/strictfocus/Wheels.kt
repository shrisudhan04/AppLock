package com.strictfocus

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.ui.graphics.luminance
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import java.util.Calendar
import kotlin.math.abs
import kotlin.math.roundToLong

private val ROW = 40.dp

/** The number in the middle row. */
private fun centred(list: LazyListState, rowPx: Float) =
    list.firstVisibleItemIndex + if (list.firstVisibleItemScrollOffset > rowPx / 2) 1 else 0

/**
 * A number set by scrolling it up or down, like a phone's clock. Minutes and seconds (up to 59) show two digits.
 * A screen reader changes it like a slider.
 */
@Composable
internal fun NumberField(
    isDark: Boolean, label: String, value: Long, max: Long, modifier: Modifier, min: Long = 0,
    text: (Long) -> String = { if (max == 59L) "%02d".format(it) else it.toString() }, onChange: (Long) -> Unit
) = Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
    Wheel(isDark, label, value, min, max, text, onChange)
    Text(label, color = mutedColor(isDark), fontSize = 13.sp, fontFamily = UiFont, modifier = Modifier.padding(top = 5.dp))
}

@Composable
private fun Wheel(isDark: Boolean, label: String, value: Long, min: Long, max: Long, text: (Long) -> String, onChange: (Long) -> Unit) {
    val count = (max - min + 1).toInt()
    val at = (value - min).toInt().coerceIn(0, count - 1)
    val list = rememberLazyListState(at)
    val rowPx = with(LocalDensity.current) { ROW.toPx() }
    val middle by remember(list) { derivedStateOf { centred(list, rowPx).coerceIn(0, count - 1) } }
    val shown by rememberUpdatedState(value)
    val change by rememberUpdatedState(onChange)
    // Only a scroll by the finger changes the number.
    LaunchedEffect(list, min) {
        snapshotFlow { middle }.collect { if (list.isScrollInProgress && min + it != shown) change(min + it) }
    }
    LaunchedEffect(list) {
        snapshotFlow { list.isScrollInProgress }.collect { moving -> if (!moving && min + middle != shown) change(min + middle) }
    }
    // A preset or a typed number moves it.
    LaunchedEffect(at) { if (!list.isScrollInProgress && middle != at) list.scrollToItem(at) }

    Box(
        Modifier.fillMaxWidth().height(ROW * 3).clip(RoundedCornerShape(10.dp)).background(fieldColor(isDark))
            .border(BorderStroke(1.dp, strongLineColor(isDark)), RoundedCornerShape(10.dp))
            .clearAndSetSemantics {
                contentDescription = label
                stateDescription = text(value)
                progressBarRangeInfo = ProgressBarRangeInfo(value.toFloat(), min.toFloat()..max.toFloat(), (count - 2).coerceAtLeast(0))
                setProgress { change(it.roundToLong().coerceIn(min, max)); true }
            },
        contentAlignment = Alignment.Center
    ) {
        // The chosen row.
        Box(
            Modifier.fillMaxWidth().padding(horizontal = 6.dp).height(ROW).clip(RoundedCornerShape(8.dp))
                .background(accentSoftColor(isDark))
        )
        LazyColumn(
            state = list, flingBehavior = rememberSnapFlingBehavior(list),
            contentPadding = PaddingValues(vertical = ROW), modifier = Modifier.fillMaxSize(),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            items(count) { i ->
                val here = i == middle
                Box(
                    Modifier.height(ROW).fillMaxWidth().graphicsLayer {
                        // Rows fade away from the middle.
                        val item = list.layoutInfo.visibleItemsInfo.firstOrNull { it.index == i }
                        val centre = list.layoutInfo.viewportStartOffset + list.layoutInfo.viewportSize.height / 2f
                        alpha = item?.let { 1f - (abs(it.offset + it.size / 2f - centre) / (rowPx * 2f)).coerceIn(0f, 0.7f) } ?: 1f
                    },
                    contentAlignment = Alignment.Center
                ) {
                    if (here) Text(
                        text(min + i), color = mainTextColor(isDark), fontSize = 22.sp, lineHeight = 1.2.em,
                        letterSpacing = (-0.01).em, fontWeight = HeadingWeight, fontFamily = DisplayFont, maxLines = 1
                    ) else Text(
                        text(min + i), color = mutedColor(isDark), fontSize = 15.sp, fontWeight = FontWeight.Medium,
                        fontFamily = UiFont, maxLines = 1
                    )
                }
            }
        }
    }
}

/** Picks a time of day with three wheels, in the app's own theme and font. */
@Composable
fun ClockPicker(millis: Long, onPick: (hour: Int, minute: Int) -> Unit, onDismiss: () -> Unit) {
    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val time = remember { Calendar.getInstance().apply { timeInMillis = millis } }
    var hour by remember { mutableIntStateOf(time.get(Calendar.HOUR_OF_DAY)) }
    var minute by remember { mutableIntStateOf(time.get(Calendar.MINUTE)) }
    Dialog(onDismissRequest = onDismiss) {
        Surface(shape = RoundedCornerShape(16.dp), color = surfaceColor(isDark), border = BorderStroke(1.dp, lineColor(isDark))) {
            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Text(
                    clock(hour * 60 + minute), color = mainTextColor(isDark), fontSize = 22.sp, lineHeight = 1.2.em,
                    letterSpacing = (-0.01).em, fontWeight = HeadingWeight, fontFamily = DisplayFont
                )
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    NumberField(isDark, "Hour", ((hour + 11) % 12 + 1).toLong(), 12, Modifier.weight(1f), min = 1) {
                        hour = (it.toInt() % 12) + if (hour >= 12) 12 else 0
                    }
                    NumberField(isDark, "Minute", minute.toLong(), 59, Modifier.weight(1f)) { minute = it.toInt() }
                    NumberField(isDark, "AM or PM", if (hour >= 12) 1 else 0, 1, Modifier.weight(1f), text = { if (it == 0L) "AM" else "PM" }) {
                        hour = hour % 12 + if (it == 1L) 12 else 0
                    }
                }
                Row(Modifier.align(Alignment.End)) {
                    TextButton(onClick = onDismiss) { Text("Cancel", color = mutedColor(isDark), fontFamily = UiFont) }
                    TextButton(onClick = { onPick(hour, minute); onDismiss() }) {
                        Text("OK", color = accentTextColor(isDark), fontWeight = LabelWeight, fontFamily = UiFont)
                    }
                }
            }
        }
    }
}
