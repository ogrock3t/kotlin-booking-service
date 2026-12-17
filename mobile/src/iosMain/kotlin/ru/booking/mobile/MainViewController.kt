@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)

package ru.booking.mobile

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import platform.UIKit.UIButton
import platform.UIKit.UITabBar
import androidx.compose.ui.window.ComposeUIViewController
import androidx.compose.ui.uikit.OnFocusBehavior
import androidx.lifecycle.viewmodel.compose.viewModel
import io.ktor.client.HttpClient
import io.ktor.client.engine.darwin.Darwin
import platform.Foundation.NSUserDefaults
import platform.UIKit.UIViewController

fun MainViewController(allowHttp: Boolean,
    makeTabs: (() -> Unit, () -> Unit, () -> Unit) -> UITabBar,
    makeButton: (String, String, () -> Unit) -> UIButton,
    showDate: (String, String, (String) -> Unit) -> UIViewController,
    showTime: (String, Int, (String) -> Unit) -> UIViewController,
    native: IosNativeFactory,
    showEquipment: (List<String>, List<String>, (List<String>) -> Unit, () -> Unit) -> UIViewController,
): UIViewController =
    ComposeUIViewController(configure = { onFocusBehavior = OnFocusBehavior.DoNothing }) {
        val model = viewModel {
            val http = HttpClient(Darwin) { configureBookingHttp() }
            val settings = NSUserDefaults.standardUserDefaults
            val address = settings.stringForKey("serverAddress") ?: if (allowHttp) "http://localhost:8080" else ""
            BookingViewModel(BookingApi(http), address, allowHttp) {
                settings.setObject(it, forKey = "serverAddress")
            }
        }
        CompositionLocalProvider(LocalAppleControls provides remember { IosControls(makeButton, makeTabs, showDate, showTime, showEquipment, native) }) {
            BookingApp(model)
        }
    }
