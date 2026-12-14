package com.strictfocus

import androidx.compose.ui.unit.em
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import java.util.Locale

/** The installed version, in the menu. A tap looks for a newer one. */
@Composable
fun VersionRow(isDark: Boolean, update: UpdateState) {
    val context = LocalContext.current
    val version = remember { Updates.installedVersion(context) }
    val ready = update.release != null
    PanelRow(
        isDark, Icons.Filled.SystemUpdate, "Version $version",
        when {
            update.release != null -> "Version ${update.release.version} is ready"
            update.error != null -> update.error
            update.status == UpdateStatus.Checking -> "Checking…"
            update.status == UpdateStatus.Current -> "You have the newest version"
            else -> "Tap to check for updates"
        },
        noteColor = if (update.error != null && !ready) dangerColor(isDark) else faintColor(isDark),
        enabled = update.status != UpdateStatus.Checking,
        end = {
            Text(
                if (ready) "Update" else "Check", color = accentTextColor(isDark),
                fontSize = 13.sp, fontWeight = LabelWeight, fontFamily = UiFont
            )
        }
    ) { if (ready) Updates.show() else Updates.check(context) }
}

/** Offers the new version, and shows the download while it runs. */
@Composable
fun UpdateDialog(isDark: Boolean, update: UpdateState) {
    val release = update.release ?: return
    val context = LocalContext.current
    val version = remember { Updates.installedVersion(context) }
    val downloading = update.status == UpdateStatus.Downloading
    Dialog(onDismissRequest = { if (!downloading) Updates.later(context) }) {
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = surfaceColor(isDark),
            border = BorderStroke(1.dp, lineColor(isDark))
        ) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Text(
                    "StrictFocus ${release.version} is ready", color = mainTextColor(isDark),
                    fontSize = 22.sp, letterSpacing = (-0.01).em, lineHeight = 1.2.em, fontWeight = HeadingWeight, fontFamily = DisplayFont
                )
                val size = if (release.size > 0) {
                    String.format(Locale.getDefault(), "The download is %.1f MB. ", release.size / 1_048_576f)
                } else ""
                Text(
                    "You have $version. ${size}Your blocks and settings stay as they are.",
                    color = mutedColor(isDark), fontSize = 13.sp, fontFamily = UiFont
                )
                if (release.notes.isNotEmpty()) {
                    Surface(shape = RoundedCornerShape(10.dp), color = fieldColor(isDark), modifier = Modifier.fillMaxWidth()) {
                        Text(
                            release.notes, color = mainTextColor(isDark),
                            fontSize = 13.sp, fontFamily = UiFont,
                            modifier = Modifier.heightIn(max = 200.dp).verticalScroll(rememberScrollState()).padding(14.dp)
                        )
                    }
                }
                if (downloading) {
                    val bar = Modifier.fillMaxWidth().height(6.dp)
                    if (update.percent >= 0) {
                        LinearProgressIndicator(
                            progress = { update.percent / 100f }, modifier = bar,
                            color = accentColor(isDark), trackColor = raisedColor(isDark), drawStopIndicator = {}
                        )
                    } else LinearProgressIndicator(bar, accentColor(isDark), raisedColor(isDark))
                }
                if (update.status == UpdateStatus.Installing) Text(
                    "Android will ask you to confirm. If it asks, allow StrictFocus to install apps.",
                    color = mutedColor(isDark), fontSize = 13.sp, fontFamily = UiFont
                )
                update.error?.let {
                    Text(it, color = dangerColor(isDark), fontSize = 13.sp, fontFamily = UiFont)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedButton(
                        onClick = { Updates.later(context) },
                        enabled = !downloading,
                        modifier = Modifier.weight(1f).height(48.dp),
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, strongLineColor(isDark)),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = mainTextColor(isDark))
                    ) { Text("Later", fontFamily = UiFont, maxLines = 1) }
                    Button(
                        onClick = { Updates.install(context) },
                        enabled = !downloading,
                        modifier = Modifier.weight(1.4f).height(48.dp),
                        shape = RoundedCornerShape(10.dp),
                        contentPadding = PaddingValues(horizontal = 8.dp)
                    ) {
                        Text(
                            if (downloading) "Downloading…" else "Update now",
                            fontWeight = LabelWeight, fontFamily = UiFont, maxLines = 1
                        )
                    }
                }
            }
        }
    }
}
