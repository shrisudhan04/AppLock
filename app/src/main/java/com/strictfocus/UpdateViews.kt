package com.strictfocus

import androidx.compose.ui.draw.clip
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.Locale

/** The installed version, on the Settings page, with a look for a newer one. */
@Composable
fun VersionRow(isDark: Boolean, update: UpdateState) {
    val context = LocalContext.current
    val version = remember { Updates.installedVersion(context) }
    val release = update.release
    SettingLine(
        isDark, "Version $version",
        when {
            release != null -> "Version ${release.version} is ready."
            update.error != null -> update.error
            update.status == UpdateStatus.Checking -> "Checking…"
            update.status == UpdateStatus.Current -> "You have the newest version."
            else -> "Looks for a newer version on GitHub."
        },
        noteColor = if (update.error != null && release == null) dangerColor(isDark) else faintColor(isDark)
    ) {
        if (release != null) OneButton(isDark, "Update to ${release.version}", ButtonKind.Primary, icon = Lucide.Download, small = true, tone = Tone.Green) { Updates.show() }
        else OneButton(isDark, "Check", ButtonKind.Secondary, small = true, enabled = update.status != UpdateStatus.Checking) { Updates.check(context) }
    }
}

/** Offers the new version, and shows the download while it runs. */
@Composable
fun UpdateDialog(isDark: Boolean, update: UpdateState) {
    val release = update.release ?: return
    val context = LocalContext.current
    val version = remember { Updates.installedVersion(context) }
    val downloading = update.status == UpdateStatus.Downloading
    OneDialog(isDark, "StrictFocus ${release.version} is ready", { Updates.later(context) }, canDismiss = !downloading, footer = {
        OneButton(isDark, "Later", ButtonKind.Ghost, enabled = !downloading) { Updates.later(context) }
        OneButton(isDark, if (downloading) "Downloading…" else "Update now", ButtonKind.Primary, icon = Lucide.Download, enabled = !downloading, tone = Tone.Green) {
            Updates.install(context)
        }
    }) {
        val size = if (release.size > 0) String.format(Locale.getDefault(), "The download is %.1f MB. ", release.size / 1_048_576f) else ""
        Note(isDark, "You have $version. ${size}Your blocks and settings stay as they are.")
        if (release.notes.isNotEmpty()) Text(
            release.notes, color = mutedColor(isDark), fontSize = 13.sp, fontFamily = UiFont,
            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(fieldColor(isDark)).heightIn(max = 200.dp)
                .verticalScroll(rememberScrollState()).padding(horizontal = 14.dp, vertical = 12.dp)
        )
        if (downloading) Box(Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)).background(raisedColor(isDark))) {
            val known = update.percent >= 0
            Box(
                Modifier.fillMaxHeight().fillMaxWidth(if (known) update.percent / 100f else 1f)
                    .background(accentColor(isDark).copy(alpha = if (known) 1f else 0.5f))
            )
        }
        if (update.status == UpdateStatus.Installing) Note(isDark, "Android will ask you to confirm. If it asks, allow StrictFocus to install apps.")
        update.error?.let { Note(isDark, it, dangerColor(isDark)) }
    }
}
