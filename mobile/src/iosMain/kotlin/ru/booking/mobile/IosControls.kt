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
import com.mohamedrejeb.calf.ui.progress.AdaptiveCircularProgressIndicator
import kotlinx.datetime.LocalDate
import androidx.compose.ui.platform.LocalDensity
import platform.UIKit.UIViewController
import platform.UIKit.UIButton
import platform.UIKit.UITabBar
import platform.UIKit.UITabBarItem
import platform.UIKit.UIDevice

internal class IosControls(
    private val makeButton: (String, String, () -> Unit) -> UIButton,
    private val makeTabs: (() -> Unit, () -> Unit) -> UITabBar,
    private val showDate: (String, String, (String) -> Unit) -> UIViewController,
    private val showTime: (String, Int, (String) -> Unit) -> UIViewController,
    private val showEquipment: (List<String>, List<String>, (List<String>) -> Unit, () -> Unit) -> UIViewController,
) : AppleControls {
    @Composable
    override fun Tabs(model: BookingViewModel) {
        // Classic UITabBar bottom-aligns its 49 pt content in a taller frame.
        // Compose already applies the home indicator inset outside this view.
        val glass = remember { UIDevice.currentDevice.systemVersion.substringBefore('.').toInt() >= 26 }
        val bottom = with(LocalDensity.current) { WindowInsets.safeDrawing.getBottom(this).toDp() }
        UIKitView(
            factory = { makeTabs(model::openRooms) { if (model.screen != Screen.Requests) model.openRequests() } },
            modifier = Modifier.fillMaxWidth().height((if (glass) 64.dp else 49.dp) + bottom),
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
    override fun DateDialog(date: LocalDate, minimum: LocalDate, close: () -> Unit, select: (LocalDate) -> Unit) {
        val currentClose by rememberUpdatedState(close)
        val currentSelect by rememberUpdatedState(select)
        DisposableEffect(Unit) {
            val controller = showDate(maxOf(date, minimum).toString(), minimum.toString()) { value ->
                value.takeIf { it.isNotEmpty() }?.let { currentSelect(LocalDate.parse(it)) }
                currentClose()
            }
            onDispose { controller.dismissViewControllerAnimated(false, null) }
        }
    }

    @Composable
    override fun TimeDialog(time: String, minimumMinute: Int, close: () -> Unit, select: (String) -> Unit) {
        val currentClose by rememberUpdatedState(close)
        val currentSelect by rememberUpdatedState(select)
        DisposableEffect(Unit) {
            val controller = showTime(time, minimumMinute) { value ->
                value.takeIf { it.isNotEmpty() }?.let(currentSelect)
                currentClose()
            }
            onDispose { controller.dismissViewControllerAnimated(false, null) }
        }
    }

    @Composable
    override fun EquipmentDialog(options: List<String>, selected: List<String>, close: () -> Unit, apply: (List<String>) -> Unit) {
        val currentClose by rememberUpdatedState(close)
        val currentApply by rememberUpdatedState(apply)
        DisposableEffect(Unit) {
            val controller = showEquipment(options, selected, { currentApply(it) }, { currentClose() })
            onDispose { controller.dismissViewControllerAnimated(false, null) }
        }
    }
}
