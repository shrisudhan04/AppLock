@file:OptIn(ExperimentalMaterial3Api::class)

package com.strictfocus

import androidx.compose.ui.graphics.luminance
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import java.util.Calendar
import java.util.TimeZone

/** Picks a day, in the app's own theme and font. */
@Composable
fun DayPicker(millis: Long, onPick: (year: Int, month: Int, day: Int) -> Unit, onDismiss: () -> Unit) {
    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    // The date picker counts in UTC days.
    fun utc() = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply { clear() }
    val day = Calendar.getInstance().apply { timeInMillis = millis }
    val state = rememberDatePickerState(
        initialSelectedDateMillis = utc().apply {
            set(day.get(Calendar.YEAR), day.get(Calendar.MONTH), day.get(Calendar.DAY_OF_MONTH))
        }.timeInMillis
    )
    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            OneButton(isDark, "OK", ButtonKind.Primary, Modifier.padding(end = 8.dp, bottom = 8.dp)) {
                state.selectedDateMillis?.let {
                    val picked = utc().apply { timeInMillis = it }
                    onPick(picked.get(Calendar.YEAR), picked.get(Calendar.MONTH), picked.get(Calendar.DAY_OF_MONTH))
                }
                onDismiss()
            }
        },
        dismissButton = { OneButton(isDark, "Cancel", ButtonKind.Ghost, onClick = onDismiss) }
    ) {
        DatePicker(state, showModeToggle = false, modifier = Modifier.verticalScroll(rememberScrollState()))
    }
}
