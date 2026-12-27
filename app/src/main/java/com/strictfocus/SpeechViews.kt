package com.strictfocus

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

internal const val WORD = "word"

/** Says the German on a card. */
@Composable
internal fun SpeakButton(isDark: Boolean, text: String, tone: Tone, tag: String = WORD) {
    val speaking by Speech.speaking.collectAsState()
    val now = speaking == tag
    TapSurface(
        { Speech.say(text, tag) }, Modifier.speaking(now).size(44.dp).semantics { contentDescription = "Pronounce" }, shape = CircleShape,
        color = if (now) toneFill(isDark, tone) else toneSoft(isDark, tone)
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(Lucide.Volume, contentDescription = null, tint = if (now) toneOn(isDark, tone) else toneColor(isDark, tone), modifier = Modifier.size(20.dp))
        }
    }
}

/** The same as a sun, for a word that is only heard. */
@Composable
internal fun ListenButton(isDark: Boolean, text: String, size: Dp) {
    val speaking by Speech.speaking.collectAsState()
    TapSurface(
        { Speech.say(text, WORD) }, Modifier.speaking(speaking == WORD).size(size).semantics { contentDescription = "Listen" }, shape = CircleShape,
        color = skyOf(isDark, Hour.Morning).sun
    ) {
        Box(contentAlignment = Alignment.Center) { Icon(Lucide.Volume, contentDescription = null, tint = onSunColor(isDark), modifier = Modifier.size(size * 0.3f)) }
    }
}

/** Beats softly while the word is being said. */
@Composable
internal fun Modifier.speaking(now: Boolean): Modifier {
    if (!now) return this
    val beat by rememberInfiniteTransition(label = "speaking").animateFloat(1f, 1.05f, infiniteRepeatable(tween(320, easing = DaybookEase), RepeatMode.Reverse), label = "beat")
    return graphicsLayer { scaleX = beat; scaleY = beat }
}

/** The German voices of the phone. A tap chooses one and lets it say [sample]. */
@Composable
internal fun VoiceDialog(isDark: Boolean, sample: String, onClose: () -> Unit) {
    val context = LocalContext.current
    val state by Speech.state.collectAsState()
    val voices by Speech.voices.collectAsState()
    val chosen by Speech.chosen.collectAsState()
    val speaking by Speech.speaking.collectAsState()
    val problem by Speech.problem.collectAsState()
    DisposableEffect(Unit) {
        Speech.open()
        onDispose {
            Speech.stop()
            Speech.close()
        }
    }
    OneDialog(isDark, "Voice", onClose, error = problem.takeIf { state != Speech.State.NoGerman }, footer = { OneButton(isDark, "Done", ButtonKind.Primary, onClick = onClose) }) {
        when (state) {
            Speech.State.NoGerman -> {
                Note(isDark, "This phone has no German voice yet. Get one, then come back here.", warningColor(isDark))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OneButton(isDark, "Get a German voice", ButtonKind.Primary, icon = Lucide.Download, tone = Tone.Green) { Speech.getVoices(context) }
                    OneButton(isDark, "Look again", ButtonKind.Secondary) { Speech.say(sample, "") }
                }
            }
            Speech.State.Ready -> {
                Note(isDark, "Tap a voice to hear it.")
                Column(Modifier.selectableGroup()) {
                    (listOf<GermanVoice?>(null) + voices).forEachIndexed { i, voice ->
                        if (i > 0) HorizontalDivider(color = lineColor(isDark))
                        // A voice that is gone from the phone counts as Automatic.
                        val on = voice?.id == voices.find { it.id == chosen }?.id
                        val tag = "voice ${voice?.id}"
                        VoiceRow(
                            isDark, if (voice == null) "Automatic" else "Voice $i",
                            if (voice == null) "The phone's usual German voice" else listOfNotNull(voice.country.ifEmpty { null }, "needs internet".takeIf { voice.online }).joinToString(" · "),
                            on, speaking == tag
                        ) {
                            Speech.choose(voice?.id)
                            Speech.say(sample, tag)
                        }
                    }
                }
            }
            else -> Note(isDark, "Looking for German voices…")
        }
    }
}

@Composable
private fun VoiceRow(isDark: Boolean, title: String, note: String, on: Boolean, speaking: Boolean, onTap: () -> Unit) = Row(
    Modifier.fillMaxWidth().selectable(on, role = Role.RadioButton, onClick = onTap).heightIn(min = 56.dp).padding(vertical = 8.dp),
    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)
) {
    Icon(
        Lucide.Volume, contentDescription = null, tint = if (speaking || on) mainTextColor(isDark) else faintColor(isDark),
        modifier = Modifier.size(18.dp).speaking(speaking)
    )
    Column(Modifier.weight(1f)) {
        RowTitle(isDark, title)
        if (note.isNotEmpty()) Note(isDark, note)
    }
    if (on) Icon(Lucide.Check, contentDescription = null, tint = mainTextColor(isDark), modifier = Modifier.size(18.dp))
}
