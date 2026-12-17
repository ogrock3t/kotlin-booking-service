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
    OutlinedTextField(name, { if (it.length <= 100) name = it }, Modifier.fillMaxWidth(),
        label = { Text("Название") }, shape = panelShape, singleLine = true, enabled = enabled,
        isError = attempted && name.isBlank(), supportingText = {
            Text(if (attempted && name.isBlank()) "Введите название" else "${name.length}/100")
        })
    OutlinedTextField(seats, { if (it.all { ch -> ch in '0'..'9' }) seats = it }, Modifier.fillMaxWidth(),
        label = { Text("Количество мест") }, shape = panelShape, singleLine = true, enabled = enabled,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        isError = attempted && capacity == null,
        supportingText = { if (attempted && capacity == null) Text("Введите положительное целое число") })
    OutlinedTextField(description, { if (it.length <= 1000) description = it }, Modifier.fillMaxWidth(),
        label = { Text("Описание и оборудование") }, shape = panelShape, minLines = 3, maxLines = 6,
        enabled = enabled, supportingText = { Text("${description.length}/1000") })
    if (!editing) MutedText("Фотографии можно добавить после создания аудитории.")
    Feedback(model)
    if (model.error?.outcomeUnknown == true) {
        OutlinedButton(model::checkRoomCreation, Modifier.fillMaxWidth()) { Text("Проверить каталог перед повтором") }
    } else Button({
        attempted = true
        if (name.isNotBlank() && capacity != null) {
            val input = NewRoom(name.trim(), capacity, description.trim())
            if (editing) model.updateRoom(input) else model.createRoom(input)
        }
    }, Modifier.fillMaxWidth().heightIn(min = 48.dp), enabled = enabled) {
        Text(if (model.busy) "Сохраняем…" else if (editing) "Сохранить изменения" else "Создать аудиторию")
    }
}
