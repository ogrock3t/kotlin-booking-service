package ru.booking.mobile

import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import kotlinx.datetime.LocalDate

internal val LocalAppleControls = staticCompositionLocalOf<AppleControls?> { null }

internal interface AppleControls {
    @Composable fun Tabs(model: BookingViewModel)
    @Composable fun Icon(symbol: String, label: String, enabled: Boolean, click: () -> Unit)
    @Composable fun Spinner()
    @Composable fun DateDialog(date: LocalDate, close: () -> Unit, select: (LocalDate) -> Unit)
    @Composable fun TimeDialog(time: String, close: () -> Unit, select: (String) -> Unit)
}
