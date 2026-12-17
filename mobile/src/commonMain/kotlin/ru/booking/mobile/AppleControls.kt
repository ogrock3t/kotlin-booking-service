package ru.booking.mobile

import androidx.compose.ui.Modifier
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import kotlinx.datetime.LocalDate

internal val LocalAppleControls = staticCompositionLocalOf<AppleControls?> { null }

internal interface AppleControls {
    @Composable fun Tabs(model: BookingViewModel)
    @Composable fun Icon(symbol: String, label: String, enabled: Boolean, click: () -> Unit)
    @Composable fun Spinner()
    @Composable fun DateDialog(date: LocalDate, minimum: LocalDate, close: () -> Unit, select: (LocalDate) -> Unit)
    @Composable fun TimeDialog(time: String, minimumMinute: Int, close: () -> Unit, select: (String) -> Unit)
    @Composable fun EquipmentDialog(options: List<String>, selected: List<String>, close: () -> Unit, apply: (List<String>) -> Unit)
    @Composable fun Action(title: String, style: String, enabled: Boolean, modifier: Modifier, click: () -> Unit)
    @Composable fun Field(value: String, label: String, kind: String, multiline: Boolean, maximum: Int, enabled: Boolean, modifier: Modifier, change: (String) -> Unit)
    @Composable fun Confirm(title: String, message: String, action: String, destructive: Boolean = false, reason: Boolean = false, cancellable: Boolean = true, result: (String?) -> Unit)
    @Composable fun Seats(value: Int, close: () -> Unit, apply: (Int) -> Unit)
    @Composable fun Photos(urls: List<String>, images: List<String>, index: Int, close: () -> Unit)
    @Composable fun Profile(name: String, role: String, logout: () -> Unit)
    @Composable fun Toggle(label: String, value: Boolean, enabled: Boolean, modifier: Modifier, change: (Boolean) -> Unit)
    @Composable fun RequestCard(value: String, enabled: Boolean, click: () -> Unit)
    @Composable fun RequestDetails(value: String, action: (String) -> Unit, close: () -> Unit)
    @Composable fun Server(value: String, save: (String) -> String?, close: () -> Unit)
}
