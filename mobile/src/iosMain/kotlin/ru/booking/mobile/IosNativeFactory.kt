package ru.booking.mobile

import platform.UIKit.UIButton
import platform.UIKit.UIView
import platform.UIKit.UIViewController

/** UIKit implementations are owned by the iOS host; business rules stay in the shared model. */
interface IosNativeFactory {
    fun action(title: String, style: String, click: () -> Unit): UIButton
    fun actionWidth(title: String, style: String): Double
    fun updateAction(button: UIButton, title: String, enabled: Boolean)
    fun field(value: String, label: String, kind: String, multiline: Boolean, maximum: Int, change: (String) -> Unit, focus: (Boolean) -> Unit): UIView
    fun updateField(view: UIView, value: String, enabled: Boolean)
    fun confirm(title: String, message: String, action: String, destructive: Boolean, reason: Boolean, cancellable: Boolean, result: (String?) -> Unit): UIViewController
    fun seats(value: Int, apply: (Int) -> Unit, close: () -> Unit): UIViewController
    fun photos(urls: List<String>, images: List<String>, index: Int, close: () -> Unit): UIViewController
    fun profile(name: String, role: String, logout: () -> Unit): UIViewController
    fun toggle(label: String, value: Boolean, change: (Boolean) -> Unit): UIView
    fun updateToggle(view: UIView, value: Boolean, enabled: Boolean)
    fun requestCard(value: String, click: () -> Unit): UIView
    fun updateRequestCard(view: UIView, value: String, enabled: Boolean)
    fun requestCardHeight(value: String, width: Double): Double
    fun requestDetails(value: String, action: (String) -> Unit, close: () -> Unit): UIViewController
    fun server(value: String, save: (String) -> String?, close: () -> Unit): UIViewController
}
