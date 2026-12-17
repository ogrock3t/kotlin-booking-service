@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.ui.ExperimentalComposeUiApi::class)

package ru.booking.mobile

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.UIKitInteropProperties
import androidx.compose.ui.viewinterop.UIKitView
import com.mohamedrejeb.calf.ui.datepicker.AdaptiveDatePicker
import com.mohamedrejeb.calf.ui.datepicker.rememberAdaptiveDatePickerState
import com.mohamedrejeb.calf.ui.progress.AdaptiveCircularProgressIndicator
import com.mohamedrejeb.calf.ui.timepicker.AdaptiveTimePicker
import com.mohamedrejeb.calf.ui.timepicker.rememberAdaptiveTimePickerState
import kotlinx.datetime.LocalDate
import platform.UIKit.UIButton
import platform.UIKit.UITabBar
import platform.UIKit.UITabBarItem
import platform.UIKit.UIDevice

internal class IosControls(
    private val makeButton: (String, String, () -> Unit) -> UIButton,
    private val makeTabs: (() -> Unit, () -> Unit) -> UITabBar,
) : AppleControls {
    @Composable
    override fun Tabs(model: BookingViewModel) {
        // Classic UITabBar bottom-aligns its 49 pt content in a taller frame.
        // Compose already applies the home indicator inset outside this view.
        val glass = remember { UIDevice.currentDevice.systemVersion.substringBefore('.').toInt() >= 26 }
        UIKitView(
            factory = { makeTabs(model::openRooms) { if (model.screen != Screen.Requests) model.openRequests() } },
            modifier = Modifier.fillMaxWidth().height(if (glass) 64.dp else 49.dp),
            update = { bar ->
                bar.userInteractionEnabled = !model.busy
                val index = if (model.screen == Screen.Rooms) 0 else 1
                bar.selectedItem = bar.items?.get(index) as? UITabBarItem
            },
            properties = UIKitInteropProperties(isNativeAccessibilityEnabled = true),
        )
    }

    @Composable
    override fun Icon(symbol: String, label: String, enabled: Boolean, click: () -> Unit) {
        val currentClick by rememberUpdatedState(click)
        key(symbol, label) {
            UIKitView(
                factory = { makeButton(symbol, label) { currentClick() } },
                modifier = Modifier.size(44.dp).clip(CircleShape),
                update = { it.enabled = enabled },
                properties = UIKitInteropProperties(isNativeAccessibilityEnabled = true),
            )
        }
    }

    @Composable
    override fun Spinner() {
        AdaptiveCircularProgressIndicator(Modifier.size(28.dp))
    }

    @Composable
    override fun DateDialog(date: LocalDate, close: () -> Unit, select: (LocalDate) -> Unit) {
        val picker = rememberAdaptiveDatePickerState(initialSelectedDateMillis = date.toPickerMillis())
        PickerSheet(close, { picker.selectedDateMillis?.let { select(pickerDate(it)) } }) {
            AdaptiveDatePicker(
                picker, Modifier.fillMaxWidth(),
                colors = DatePickerDefaults.colors(containerColor = MaterialTheme.colorScheme.surface),
            )
        }
    }

    @Composable
    override fun TimeDialog(time: String, close: () -> Unit, select: (String) -> Unit) {
        val picker = rememberAdaptiveTimePickerState(
            initialHour = time.substringBefore(':').toIntOrNull() ?: 9,
            initialMinute = time.substringAfter(':').toIntOrNull() ?: 0,
            is24Hour = true,
        )
        PickerSheet(close, {
            val hour = picker.hour.toString().padStart(2, '0')
            val minute = picker.minute.toString().padStart(2, '0')
            select("$hour:$minute")
        }) {
            AdaptiveTimePicker(
                picker, Modifier.fillMaxWidth().height(216.dp),
                colors = TimePickerDefaults.colors(containerColor = MaterialTheme.colorScheme.surface),
            )
        }
    }
}

@Composable
private fun PickerSheet(close: () -> Unit, confirm: () -> Unit, content: @Composable () -> Unit) {
    ModalBottomSheet(
        onDismissRequest = close,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surface,
        dragHandle = null,
    ) {
        Row(Modifier.fillMaxWidth().padding(8.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            TextButton(onClick = close) { Text("Отмена") }
            TextButton(onClick = { confirm(); close() }) { Text("Готово") }
        }
        content()
    }
}
