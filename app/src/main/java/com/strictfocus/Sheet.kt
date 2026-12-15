package com.strictfocus

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.dialog
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties

/** Where a [Sheet] is drawn: over the page, in the same window. */
class SheetHost {
    internal var content by mutableStateOf<(@Composable () -> Unit)?>(null)
}

val LocalSheetHost = staticCompositionLocalOf<SheetHost?> { null }

/** Draws the open sheet; goes last, over everything else. */
@Composable
fun SheetLayer(host: SheetHost) {
    host.content?.invoke()
}

/**
 * A pop-up card in the page's own window. A pop-up window of its own can lose a swipe to the phone's
 * "back" gesture, which would close it instead of starting a block. Outside a [SheetHost] it is a dialog.
 */
@Composable
fun Sheet(isDark: Boolean, onDismiss: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    val host = LocalSheetHost.current
    val dismiss by rememberUpdatedState(onDismiss)
    val body by rememberUpdatedState(content)
    if (host == null) {
        Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
            SheetCard(isDark, body)
        }
        return
    }
    DisposableEffect(host) {
        val shown: @Composable () -> Unit = { SheetFrame(isDark, { dismiss() }, body) }
        host.content = shown
        onDispose { if (host.content === shown) host.content = null }
    }
}

@Composable
private fun SheetFrame(isDark: Boolean, onDismiss: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    BackHandler(onBack = onDismiss)
    val shown = remember { Animatable(0f) }
    LaunchedEffect(Unit) { shown.animateTo(1f, tween(180, easing = DaybookEase)) }
    Box(
        Modifier.fillMaxSize().graphicsLayer { alpha = shown.value }.background(Color.Black.copy(alpha = 0.42f))
            .pointerInput(Unit) { detectTapGestures { onDismiss() } }
            .systemBarsPadding().imePadding().padding(vertical = 24.dp),
        contentAlignment = Alignment.Center
    ) {
        Box(
            Modifier.graphicsLayer { scaleX = 0.96f + 0.04f * shown.value; scaleY = scaleX }
                .pointerInput(Unit) { detectTapGestures { } } // a tap on the card stays there
                .semantics { dialog() }
        ) { SheetCard(isDark, content) }
    }
}

@Composable
private fun SheetCard(isDark: Boolean, content: @Composable ColumnScope.() -> Unit) = Surface(
    modifier = Modifier.fillMaxWidth(0.92f).widthIn(max = 420.dp),
    shape = RoundedCornerShape(16.dp), color = surfaceColor(isDark), border = BorderStroke(1.dp, lineColor(isDark))
) {
    Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp), content = content)
}
