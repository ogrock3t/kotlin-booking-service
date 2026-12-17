@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.ui.ExperimentalComposeUiApi::class)

package ru.booking.mobile

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.UIKitInteropProperties
import androidx.compose.ui.viewinterop.UIKitViewController
import androidx.compose.ui.viewinterop.UIKitView
import com.mohamedrejeb.calf.ui.progress.AdaptiveCircularProgressIndicator
import kotlinx.datetime.LocalDate
import androidx.compose.ui.platform.LocalDensity
import platform.UIKit.UIView
import platform.UIKit.NSLayoutConstraint
import platform.UIKit.UIColor
import platform.UIKit.UIViewController
import platform.UIKit.UIButton
import platform.UIKit.UITabBar
import platform.UIKit.UITabBarItem
import platform.UIKit.UIDevice

internal class IosControls(
    private val makeButton: (String, String, () -> Unit) -> UIButton,
    private val makeTabs: (() -> Unit, () -> Unit, () -> Unit) -> UITabBar,
    private val showDate: (String, String, (String) -> Unit) -> UIViewController,
    private val showTime: (String, Int, (String) -> Unit) -> UIViewController,
    private val showEquipment: (List<String>, List<String>, (List<String>) -> Unit, () -> Unit) -> UIViewController,
    private val native: IosNativeFactory,
) : AppleControls {
    @Composable
    override fun Tabs(model: BookingViewModel) {
        // Classic UITabBar bottom-aligns its 49 pt content in a taller frame.
        // Compose already applies the home indicator inset outside this view.
        val glass = remember { UIDevice.currentDevice.systemVersion.substringBefore('.').toInt() >= 26 }
        val bottom = with(LocalDensity.current) { WindowInsets.safeDrawing.getBottom(this).toDp() }
        UIKitView(
            factory = { makeTabs(model::openRooms, { if (model.screen != Screen.Requests) model.openRequests() }, model::openProfile) },
            modifier = Modifier.fillMaxWidth().height((if (glass) 64.dp else 49.dp) + bottom),
            update = { bar ->
                bar.userInteractionEnabled = !model.busy
                val index = when (model.screen) { Screen.Rooms -> 0; Screen.Requests -> 1; else -> 2 }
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
    @Composable
    override fun Action(title: String, style: String, enabled: Boolean, modifier: Modifier, click: () -> Unit) {
        val currentClick by rememberUpdatedState(click)
        val scale = LocalDensity.current.fontScale
        val width = remember(title, style, scale) { native.actionWidth(title, style).toFloat().dp }
        val background = LocalNativeSurface.current ?: MaterialTheme.colorScheme.background
        key(style) {
        UIKitView(factory = {
            val button = native.action(title, style) { currentClick() }
            UIView().apply {
                addSubview(button)
                button.translatesAutoresizingMaskIntoConstraints = false
                NSLayoutConstraint.activateConstraints(listOf(
                    button.leadingAnchor.constraintEqualToAnchor(leadingAnchor),
                    button.trailingAnchor.constraintEqualToAnchor(trailingAnchor),
                    button.topAnchor.constraintEqualToAnchor(topAnchor),
                    button.bottomAnchor.constraintEqualToAnchor(bottomAnchor),
                ))
            }
        }, modifier = modifier.widthIn(min = width), update = { container ->
            val button = container.subviews.first() as UIButton
            native.updateAction(button, title, enabled)
            container.backgroundColor = UIColor(red = background.red.toDouble(), green = background.green.toDouble(),
                blue = background.blue.toDouble(), alpha = 1.0)
        }, properties = UIKitInteropProperties(isNativeAccessibilityEnabled = true))
        }
    }

    @Composable
    override fun Field(value: String, label: String, kind: String, multiline: Boolean, maximum: Int, enabled: Boolean, modifier: Modifier, change: (String) -> Unit) {
        val currentChange by rememberUpdatedState(change)
        val requester = remember { BringIntoViewRequester() }
        var focused by remember { mutableStateOf(false) }
        val keyboard = WindowInsets.ime.getBottom(LocalDensity.current)
        LaunchedEffect(focused, keyboard) {
            if (focused) requester.bringIntoView()
        }
        UIKitView(factory = { native.field(value, label, kind, multiline, maximum, { currentChange(it) }, { focused = it }) },
            modifier = modifier.bringIntoViewRequester(requester), update = { native.updateField(it, value, enabled) },
            properties = UIKitInteropProperties(isNativeAccessibilityEnabled = true))
    }

    @Composable
    override fun Confirm(title: String, message: String, action: String, destructive: Boolean, reason: Boolean, cancellable: Boolean, result: (String?) -> Unit) {
        val currentResult by rememberUpdatedState(result)
        DisposableEffect(Unit) {
            val controller = native.confirm(title, message, action, destructive, reason, cancellable) { currentResult(it) }
            onDispose { controller.dismissViewControllerAnimated(false, null) }
        }
    }

    @Composable
    override fun Seats(value: Int, close: () -> Unit, apply: (Int) -> Unit) {
        val currentClose by rememberUpdatedState(close)
        val currentApply by rememberUpdatedState(apply)
        DisposableEffect(Unit) {
            val controller = native.seats(value, { currentApply(it) }, { currentClose() })
            onDispose { controller.dismissViewControllerAnimated(false, null) }
        }
    }

    @Composable
    override fun Server(value: String, save: (String) -> String?, close: () -> Unit) {
        val currentSave by rememberUpdatedState(save)
        val currentClose by rememberUpdatedState(close)
        DisposableEffect(Unit) {
            val controller = native.server(value, { currentSave(it) }, { currentClose() })
            onDispose { controller.dismissViewControllerAnimated(false, null) }
        }
    }

    @Composable
    override fun Photos(urls: List<String>, images: List<String>, index: Int, close: () -> Unit) {
        val currentClose by rememberUpdatedState(close)
        DisposableEffect(Unit) {
            val controller = native.photos(urls, images, index) { currentClose() }
            onDispose { controller.dismissViewControllerAnimated(false, null) }
        }
    }

    @Composable
    override fun Profile(name: String, role: String, logout: () -> Unit) {
        val currentLogout by rememberUpdatedState(logout)
        UIKitViewController(factory = { native.profile(name, role) { currentLogout() } },
            modifier = Modifier.fillMaxWidth().height(360.dp * LocalDensity.current.fontScale.coerceAtLeast(1f)),
            properties = UIKitInteropProperties(isNativeAccessibilityEnabled = true))
    }

    @Composable
    override fun Toggle(label: String, value: Boolean, enabled: Boolean, modifier: Modifier, change: (Boolean) -> Unit) {
        val currentChange by rememberUpdatedState(change)
        UIKitView(factory = { native.toggle(label, value) { currentChange(it) } }, modifier = modifier,
            update = { native.updateToggle(it, value, enabled) },
            properties = UIKitInteropProperties(isNativeAccessibilityEnabled = true))
    }

    @Composable
    override fun RequestCard(value: String, enabled: Boolean, click: () -> Unit) {
        val currentClick by rememberUpdatedState(click)
        val scale = LocalDensity.current.fontScale
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val height = remember(value, maxWidth, scale) { native.requestCardHeight(value, maxWidth.value.toDouble()).toFloat().dp }
            UIKitView(factory = { native.requestCard(value) { currentClick() } }, Modifier.fillMaxWidth().height(height),
                update = { native.updateRequestCard(it, value, enabled) },
                properties = UIKitInteropProperties(isNativeAccessibilityEnabled = true))
        }
    }

    @Composable
    override fun RequestDetails(value: String, action: (String) -> Unit, close: () -> Unit) {
        val currentAction by rememberUpdatedState(action)
        val currentClose by rememberUpdatedState(close)
        DisposableEffect(Unit) {
            val controller = native.requestDetails(value, { currentAction(it) }, { currentClose() })
            onDispose { controller.dismissViewControllerAnimated(false, null) }
        }
    }

}
