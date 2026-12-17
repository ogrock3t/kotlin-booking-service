package ru.booking.mobile

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.input.*
import androidx.compose.ui.unit.dp

internal val LocalNativeSurface = staticCompositionLocalOf<Color?> { null }

internal enum class ActionStyle { Primary, Secondary, Plain, Destructive, Tonal, Chip }

@Composable
internal fun ActionButton(title: String, click: () -> Unit, modifier: Modifier = Modifier,
                          enabled: Boolean = true, style: ActionStyle = ActionStyle.Primary) {
    val apple = LocalAppleControls.current
    if (apple != null) {
        val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
        apple.Action(title, if (style == ActionStyle.Tonal || style == ActionStyle.Chip) "secondary" else style.name.lowercase(), enabled,
            modifier.heightIn(min = (if (style == ActionStyle.Primary) 50.dp else 44.dp) * scale), click)
    } else when (style) {
        ActionStyle.Tonal -> FilledTonalButton(click, modifier, enabled) { Text(title) }
        ActionStyle.Chip -> SuggestionChip(click, { Text(title) }, modifier, enabled)
        ActionStyle.Primary -> Button(click, modifier, enabled) { Text(title) }
        ActionStyle.Secondary -> OutlinedButton(click, modifier, enabled) { Text(title) }
        ActionStyle.Plain -> TextButton(click, modifier, enabled) { Text(title) }
        ActionStyle.Destructive -> TextButton(click, modifier, enabled) { Text(title, color = colors.error) }
    }
}

@Composable
internal fun FormField(value: String, change: (String) -> Unit, label: String, error: String? = null,
                       enabled: Boolean = true, hint: String? = null, keyboardType: KeyboardType = KeyboardType.Text,
                       masked: Boolean = false, multiline: Boolean = false, maximum: Int = 1000, help: String? = null) {
    val apple = LocalAppleControls.current
    if (apple != null) {
        val kind = when {
            masked -> "password"
            keyboardType == KeyboardType.Number -> "number"
            keyboardType == KeyboardType.Uri -> "url"
            else -> "text"
        }
        val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(label, style = MaterialTheme.typography.labelLarge, color = colors.onSurfaceVariant)
            apple.Field(value, hint ?: label, kind, multiline, maximum, enabled,
                Modifier.fillMaxWidth().height((if (multiline) 120.dp else 50.dp) * scale), change)
            (error ?: help)?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = if (error == null) colors.onSurfaceVariant else colors.error) }
        }
        return
    }
    OutlinedTextField(value, change, Modifier.fillMaxWidth(), shape = panelShape,
        label = { Text(label) }, placeholder = hint?.let { { Text(it) } },
        supportingText = (error ?: help)?.let { { Text(it) } },
        singleLine = !multiline, minLines = if (multiline) 3 else 1, maxLines = if (multiline) 6 else 1,
        isError = error != null, enabled = enabled, keyboardOptions = KeyboardOptions(keyboardType = keyboardType, autoCorrectEnabled = false),
        visualTransformation = if (masked) PasswordVisualTransformation() else VisualTransformation.None)
}
