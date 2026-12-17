package ru.booking.mobile

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role as UiRole
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

internal fun Room.matchesFilters(seats: Int, required: List<String>) =
    capacity >= seats && equipment().containsAll(required)

@Composable
internal fun RoomFilters(
    free: Boolean, toggleFree: () -> Unit,
    seats: Int, setSeats: (Int) -> Unit,
    equipment: List<String>, setEquipment: (List<String>) -> Unit,
    options: List<String>,
) {
    var showSeats by rememberSaveable { mutableStateOf(false) }
    var showEquipment by rememberSaveable { mutableStateOf(false) }
    val apple = LocalAppleControls.current
    val seatsLabel = if (seats == 0) "Места" else "От $seats мест"
    val equipmentLabel = if (equipment.isEmpty()) "Оснащение" else "Оснащение · ${equipment.size}"
    val hasEquipment = options.isNotEmpty() || equipment.isNotEmpty()
    if (apple != null) {
        val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically) {
            apple.Toggle("Свободно", free, true, Modifier.weight(0.39f).height(44.dp * scale)) { toggleFree() }
            apple.Action(if (seats == 0) "Места" else "От $seats", if (seats > 0) "activeFilter" else "filter", true,
                Modifier.weight(0.23f).height(44.dp * scale)) { showSeats = true }
            if (hasEquipment) apple.Action(equipmentLabel, if (equipment.isNotEmpty()) "activeFilter" else "filter", true,
                Modifier.weight(0.38f).height(44.dp * scale)) { showEquipment = true }
        }
    } else Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        FilterPill("Свободно", 96.dp, free, if (free) "Включено" else "Выключено", false, toggleFree)
        FilterPill(seatsLabel, 84.dp, seats > 0,
            if (seats > 0) "Минимум мест: $seats" else "Любая вместимость") { showSeats = true }
        if (hasEquipment) FilterPill(equipmentLabel, 130.dp, equipment.isNotEmpty(),
            equipment.joinToString().ifEmpty { "Любое" }) { showEquipment = true }
    }
    if (showSeats) SeatsDialog(seats, { showSeats = false }) {
        setSeats(it)
        showSeats = false
    }
    if (showEquipment) EquipmentDialog(options, equipment, { showEquipment = false }) {
        setEquipment(it)
        showEquipment = false
    }
}

@Composable
private fun FilterPill(
    label: String, width: Dp, active: Boolean, state: String, dropdown: Boolean = true, click: () -> Unit,
) {
    val apple = LocalAppleControls.current
    if (apple != null) {
        apple.Action(label, if (dropdown) { if (active) "activeFilter" else "filter" } else { if (active) "secondary" else "plain" },
            true, Modifier.widthIn(min = width).height(44.dp * LocalDensity.current.fontScale.coerceAtLeast(1f)), click)
        return
    }
    Surface(
        onClick = click,
        modifier = Modifier.widthIn(min = width).semantics { stateDescription = state },
        shape = CircleShape,
        color = if (active) colors.primaryContainer else colors.background,
        contentColor = if (active) colors.onPrimaryContainer else colors.onSurfaceVariant,
        border = if (active) null else BorderStroke(1.dp, colors.outlineVariant),
    ) {
        Row(Modifier.heightIn(min = 38.dp).padding(horizontal = 10.dp),
            horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
            Text(label, style = MaterialTheme.typography.labelLarge, maxLines = 1)
            if (dropdown && !active) Icon(Icons.Default.ArrowDropDown, null, Modifier.size(18.dp))
        }
    }
}

@Composable
private fun SeatsDialog(initial: Int, close: () -> Unit, apply: (Int) -> Unit) {
    val apple = LocalAppleControls.current
    if (apple != null) { apple.Seats(initial, close, apply); return }
    var input by rememberSaveable { mutableStateOf(if (initial == 0) "" else initial.toString()) }
    val count = input.toIntOrNull()?.takeIf { it > 0 }
    val invalid = input.isNotEmpty() && count == null
    AlertDialog(
        onDismissRequest = close,
        title = { Text("Сколько человек?") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = input,
                    onValueChange = { value -> if (value.all { it in '0'..'9' }) input = value },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Минимум мест") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    isError = invalid,
                    supportingText = { Text(if (invalid) "Введите целое число от 1" else "Пустое поле — любое количество") },
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(5, 10, 15, 20, 30, 40, 50, 60).forEach { size ->
                        FilterChip(count == size, { input = size.toString() }, { Text(size.toString()) })
                    }
                }
                TextButton({ input = "" }) { Text("Сбросить") }
            }
        },
        confirmButton = { Button({ apply(count ?: 0) }, enabled = !invalid) { Text("Применить") } },
        dismissButton = { TextButton(close) { Text("Отмена") } },
    )
}

@Composable
private fun EquipmentDialog(options: List<String>, initial: List<String>, close: () -> Unit, apply: (List<String>) -> Unit) {
    val apple = LocalAppleControls.current
    if (apple != null) {
        apple.EquipmentDialog((options + initial).distinct(), initial, close, apply)
        return
    }
    var selected by rememberSaveable { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = close,
        title = { Text("Оснащение") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                MutedText("Покажем помещения, где есть всё выбранное.")
                (options + initial).distinct().forEach { name ->
                    val checked = name in selected
                    Row(
                        Modifier.fillMaxWidth().toggleable(checked, role = UiRole.Checkbox) {
                            selected = if (it) selected + name else selected - name
                        }.heightIn(min = 48.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(name, Modifier.weight(1f))
                        Checkbox(checked, onCheckedChange = null)
                    }
                }
                TextButton({ selected = emptyList() }) { Text("Сбросить") }
            }
        },
        confirmButton = { Button({ apply(selected) }) { Text("Применить") } },
        dismissButton = { TextButton(close) { Text("Отмена") } },
    )
}
