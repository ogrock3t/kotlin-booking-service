package ru.booking.mobile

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
}
