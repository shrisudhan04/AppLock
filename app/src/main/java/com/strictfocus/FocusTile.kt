package com.strictfocus

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** The button in the panel that comes down from the top: shows the block, and opens a new one. */
class FocusTile : TileService() {
    override fun onStartListening() {
        CoroutineScope(Dispatchers.Main).launch {
            withTimeoutOrNull(3_000) { StrictLockManager.awaitRules() }
            val tile = qsTile ?: return@launch
            val end = StrictLockManager.activeRules().maxOfOrNull { it.endMillis }
            val text = if (end == null) "New block" else "Until ${formatTime(end)}"
            tile.state = if (end == null) Tile.STATE_INACTIVE else Tile.STATE_ACTIVE
            tile.label = "StrictFocus"
            if (Build.VERSION.SDK_INT >= 29) tile.subtitle = text
            tile.contentDescription = "StrictFocus, $text"
            tile.updateTile()
        }
    }

    // A block can't be ended, so a tap never starts one by itself: it opens the choice.
    @SuppressLint("StartActivityAndCollapseDeprecated")
    override fun onClick() = unlockAndRun {
        val open = Intent(this, MainActivity::class.java).putExtra(MainActivity.OPEN_NEW, true)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        if (Build.VERSION.SDK_INT >= 34) startActivityAndCollapse(
            PendingIntent.getActivity(this, 7, open, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        ) else @Suppress("DEPRECATION") startActivityAndCollapse(open)
    }
}
