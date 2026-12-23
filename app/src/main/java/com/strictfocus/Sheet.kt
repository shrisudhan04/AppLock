package com.strictfocus

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.dialog
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.semantics.semantics

/** Where a [Sheet] is drawn: over the page, in the same window. */
class SheetHost {
    /** The open ones; the last one is on top, and the one below it comes back when it closes. */
    internal val open = mutableStateListOf<@Composable () -> Unit>()
}

val LocalSheetHost = staticCompositionLocalOf<SheetHost?> { null }

/** Draws the open sheet; goes last, over everything else. */
@Composable
fun SheetLayer(host: SheetHost) {
    host.open.lastOrNull()?.let { key(it) { it() } }
}

/**
 * A pop-up in the page's own window. A pop-up window of its own can lose a swipe to the phone's
 * "back" gesture, which would close it instead of starting a block. Outside a [SheetHost] it is a dialog.
 */
@Composable
fun Sheet(isDark: Boolean, title: String, onDismiss: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    val host = LocalSheetHost.current
    val dismiss by rememberUpdatedState(onDismiss)
    val body by rememberUpdatedState(content)
    val name by rememberUpdatedState(title)
    if (host == null) {
        OneDialog(isDark, title, onDismiss, body = body)
        return
    }
    DisposableEffect(host) {
        val shown: @Composable () -> Unit = { SheetFrame(isDark, name, { dismiss() }, body) }
        host.open.add(shown)
        onDispose { host.open.remove(shown) }
    }
}

@Composable
private fun SheetFrame(isDark: Boolean, title: String, onDismiss: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    BackHandler(onBack = onDismiss)
    val shown = remember { Animatable(0f) }
    LaunchedEffect(Unit) { shown.animateTo(1f, tween(140, easing = DaybookEase)) }
    BoxWithConstraints(
        Modifier.fillMaxSize().graphicsLayer { alpha = shown.value }.background(Color.Black.copy(alpha = if (isDark) 0.62f else 0.42f))
            .pointerInput(Unit) { detectTapGestures { onDismiss() } }.statusBarsPadding().imePadding(),
        contentAlignment = Alignment.BottomCenter
    ) {
        ModalCard(isDark, Modifier.heightIn(max = maxHeight * 0.94f).semantics { dialog() }) {
            ModalParts(isDark, title, onDismiss, footer = null, body = content)
        }
    }
}
