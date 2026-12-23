package com.strictfocus

import android.content.Context
import android.content.Intent
import android.provider.Settings
import android.telecom.TelecomManager
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class InstalledApp(val label: String, val packageName: String)

/**
 * Every app that can be opened, also the ones that came with the phone (YouTube, for example).
 * The home screen, phone and settings apps are left out, so nobody locks themselves out.
 */
suspend fun loadInstalledApps(context: Context): List<InstalledApp> = withContext(Dispatchers.IO) {
    val manager = context.packageManager
    fun packagesFor(intent: Intent) =
        manager.queryIntentActivities(intent, 0).map { it.activityInfo.packageName }.toSet()

    val never = packagesFor(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)) +
            packagesFor(Intent(Settings.ACTION_SETTINGS)) +
            setOfNotNull(
                context.packageName,
                context.getSystemService(TelecomManager::class.java)?.defaultDialerPackage
            )

    manager.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
        .map { it.activityInfo.applicationInfo }
        .distinctBy { it.packageName }
        .filter { it.packageName !in never }
        .map { InstalledApp(manager.getApplicationLabel(it).toString(), it.packageName) }
        .sortedBy { it.label.lowercase() }
}

/** Never blocked by "All but these": without them a call, an alarm or typing in an allowed app would be covered. */
internal fun alwaysOpen(context: Context): Set<String> {
    val alarms = context.packageManager.queryIntentActivities(Intent(android.provider.AlarmClock.ACTION_SHOW_ALARMS), 0)
        .map { it.activityInfo.packageName }
    val keyboards = context.getSystemService(android.view.inputmethod.InputMethodManager::class.java)
        ?.enabledInputMethodList.orEmpty().map { it.packageName }
    return (alarms + keyboards).toSet()
}

private val iconCache = LruCache<String, ImageBitmap>(200)

/** The app's icon, loaded once and kept, or [placeholder] until it is there. */
@Composable
fun AppIcon(packageName: String, placeholder: @Composable () -> Unit) {
    val context = LocalContext.current
    val packageName = Extras.host(packageName) ?: packageName
    val icon by produceState(iconCache[packageName], packageName) {
        if (value == null) value = withContext(Dispatchers.IO) {
            runCatching {
                context.packageManager.getApplicationIcon(packageName)
                    .toBitmap(width = 96, height = 96).asImageBitmap().also { it.prepareToDraw() }
            }.getOrNull()?.also { iconCache.put(packageName, it) }
        }
    }
    val loaded = icon
    if (loaded == null) placeholder()
    else Image(
        bitmap = loaded,
        contentDescription = null,
        modifier = Modifier.fillMaxSize().padding(3.dp).clip(RoundedCornerShape(8.dp))
    )
}
