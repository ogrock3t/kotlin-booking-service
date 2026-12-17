package ru.booking.mobile

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp

@Composable
internal fun NewRoomScreen(model: BookingViewModel) {
    if (model.actor?.isAdmin != true) return
    val editing = model.screen == Screen.EditRoom
    val initial = model.room.takeIf { editing }
    var name by rememberSaveable { mutableStateOf(initial?.name.orEmpty()) }
    var seats by rememberSaveable { mutableStateOf(initial?.capacity?.toString().orEmpty()) }
    var description by rememberSaveable { mutableStateOf(initial?.description.orEmpty()) }
    var attempted by rememberSaveable { mutableStateOf(false) }
    val capacity = seats.toIntOrNull()?.takeIf { it > 0 }
    val enabled = !model.busy && model.error?.outcomeUnknown != true
    PageTitle(if (editing) "Изменить аудиторию" else "Новая аудитория",
        if (editing) "Обновите название, вместимость и оснащение" else "Добавьте помещение в общий каталог")
    FormField(name, { if (it.length <= 100) name = it }, "Название",
        error = if (attempted && name.isBlank()) "Введите название" else null,
        enabled = enabled, maximum = 100, help = "${name.length}/100")
    FormField(seats, { if (it.all { ch -> ch in '0'..'9' }) seats = it }, "Количество мест",
        error = if (attempted && capacity == null) "Введите положительное целое число" else null,
        enabled = enabled, keyboardType = KeyboardType.Number, maximum = 10)
    FormField(description, { if (it.length <= 1000) description = it }, "Описание и оборудование",
        enabled = enabled, multiline = true, maximum = 1000, help = "${description.length}/1000")
    if (!editing) MutedText("Фотографии можно добавить после создания аудитории.")
    Feedback(model)
    if (model.error?.outcomeUnknown == true) {
        ActionButton("Проверить каталог перед повтором", model::checkRoomCreation, Modifier.fillMaxWidth(), style = ActionStyle.Secondary)
    } else ActionButton(if (model.busy) "Сохраняем…" else if (editing) "Сохранить изменения" else "Создать аудиторию", {
        attempted = true
        if (name.isNotBlank() && capacity != null) {
            val input = NewRoom(name.trim(), capacity, description.trim())
            if (editing) model.updateRoom(input) else model.createRoom(input)
        }
    }, Modifier.fillMaxWidth(), enabled)
}
