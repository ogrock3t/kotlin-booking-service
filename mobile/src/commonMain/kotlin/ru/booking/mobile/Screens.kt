package ru.booking.mobile

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.*
import androidx.compose.ui.semantics.Role as SemanticRole
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.*
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime

@Composable
internal fun ConnectionScreen(model: BookingViewModel) {
    var settingsOpen by rememberSaveable { mutableStateOf(false) }
    Box(Modifier.fillMaxWidth()) {
        Text(
            APP_TITLE,
            Modifier.fillMaxWidth().padding(horizontal = 48.dp, vertical = 16.dp),
            style = MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center,
        )
        val apple = LocalAppleControls.current
        Box(Modifier.align(Alignment.TopEnd)) {
            if (apple != null) {
                apple.Icon("gearshape", "Настройки подключения", !model.busy) { settingsOpen = true }
            } else {
                IconButton(
                    onClick = { settingsOpen = true },
                    enabled = !model.busy,
                    modifier = Modifier.semantics { contentDescription = "Настройки подключения" },
                ) { Icon(Icons.Default.Settings, null) }
            }
        }
    }
    if (settingsOpen) {
        var address by rememberSaveable { mutableStateOf(model.address) }
        var error by rememberSaveable { mutableStateOf<String?>(null) }
        AlertDialog(
            onDismissRequest = { settingsOpen = false },
            title = { Text("Настройки подключения") },
            text = {
                Field(
                    value = address,
                    change = {
                        address = it
                        error = null
                    },
                    label = "Адрес сервера",
                    hint = "http://192.168.0.85:8080",
                    error = error,
                    enabled = true,
                    keyboardType = KeyboardType.Uri,
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    error = model.saveAddress(address)
                    if (error == null) settingsOpen = false
                }) { Text("Сохранить") }
            },
            dismissButton = {
                TextButton(onClick = { settingsOpen = false }) { Text("Отмена") }
            },
        )
    }
    Surface(shape = panelShape, color = colors.primaryContainer, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(22.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Icon(Icons.Default.DateRange, null, Modifier.size(36.dp), tint = colors.primary)
            Text("Найдите время для встречи", style = MaterialTheme.typography.titleLarge)
            MutedText("Войдите, чтобы выбрать помещение и проверить расписание.")
        }
    }
    Field(
        value = model.login,
        change = model::editLogin,
        label = "Логин",
        error = model.loginError,
        enabled = !model.busy,
    )
    Field(
        value = model.password,
        change = model::editPassword,
        label = "Пароль",
        error = model.passwordError,
        enabled = !model.busy,
        keyboardType = KeyboardType.Password,
        masked = true,
    )
    Feedback(model)
    Button(model::connect, Modifier.fillMaxWidth(), enabled = !model.busy) {
        Text(if (model.busy) "Подключаемся…" else "Войти")
    }
}

@Composable
internal fun ScheduleScreen(model: BookingViewModel) {
    val room = model.room ?: return
    val actor = model.actor ?: return
    var pickerOpen by rememberSaveable { mutableStateOf(false) }
    PageTitle(room.name, "Мест: ${room.capacity} · ${room.description}")
    if (actor.isAdmin) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            TextButton(model::openEditRoom, enabled = !model.busy) { Text("Изменить аудиторию") }
            TextButton(model::askToDeleteRoom, enabled = !model.busy) { Text("Удалить", color = colors.error) }
        }
    }
    PhotoGallery(model, room)
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        DayButton(-1, "Предыдущий день", model)
        TextButton(
            onClick = { pickerOpen = true },
            enabled = !model.busy,
            modifier = Modifier.weight(1f).semantics { contentDescription = "Выбрать дату" },
        ) { Text(model.date.label(), style = MaterialTheme.typography.titleMedium) }
        DayButton(1, "Следующий день", model)
    }

    WeekStrip(model)
    Feedback(model)
    if (model.error?.outcomeUnknown == true) {
        TextButton(onClick = model::refresh, enabled = !model.busy) { Text("Проверить расписание") }
    }
    ContentState(model.schedule, "Загружаем расписание…", model::refresh) { bookings ->
        if (model.date >= serverNow().date) {
            Button(onClick = { model.openReservation() }, modifier = Modifier.fillMaxWidth(), enabled = !model.busy && !model.refreshing && model.scheduleReady) {
                Text(if (actor.isAdmin) "Забронировать" else "Подать заявку")
            }
        }
        Timeline(model, bookings)
    }
    if (pickerOpen) DateDialog(model.date, { pickerOpen = false }, select = model::changeDate)
}

@Composable
private fun DayButton(offset: Int, label: String, model: BookingViewModel) {
    val apple = LocalAppleControls.current
    val change = { model.changeDate(model.date.plusDays(offset)) }
    val enabled = !model.busy && model.date.plusDays(offset) >= serverNow().date
    if (apple != null) {
        apple.Icon(if (offset < 0) "chevron.left" else "chevron.right", label, enabled, change)
    } else {
        IconButton(change, enabled = enabled) {
            Icon(if (offset < 0) Icons.AutoMirrored.Filled.KeyboardArrowLeft else Icons.AutoMirrored.Filled.KeyboardArrowRight, label, tint = colors.primary)
        }
    }
}

private enum class Picker { StartDate, EndDate, StartTime, EndTime }

@Composable
internal fun ReservationScreen(model: BookingViewModel) {
    val draft = model.draft ?: return
    val admin = model.actor?.isAdmin == true
    val validation = if (model.showDraftErrors || (draft.start.isNotEmpty() && draft.end.isNotEmpty())) draft.validate() else null
    val enabled = !model.busy && model.error?.outcomeUnknown != true
    var picker by rememberSaveable { mutableStateOf<Picker?>(null) }
    PageTitle(if (admin) "Новое бронирование" else "Заявка на бронь", draft.room.name)
    Field(draft.title, { value -> model.editDraft { it.copy(title = value) } }, "Название встречи", if (model.showDraftErrors) validation?.title else null, enabled)
    Panel {
        PickerRow("Дата начала", draft.startDate.label(), enabled) { picker = Picker.StartDate }
        HorizontalDivider()
        PickerRow("Дата окончания", draft.endDate.label(), enabled) { picker = Picker.EndDate }
    }
    val startChanged = { value: String -> model.editDraft { it.copy(start = value) } }
    val endChanged = { value: String -> model.editDraft { it.copy(end = value) } }
    Panel {
        PickerRow("Время начала", draft.start, enabled) { picker = Picker.StartTime }
        validation?.start?.let { Text(if (draft.start.isEmpty()) "Выберите время начала." else it, color = MaterialTheme.colorScheme.error) }
        HorizontalDivider()
        PickerRow("Время окончания", draft.end, enabled) { picker = Picker.EndTime }
        validation?.end?.let { Text(if (draft.end.isEmpty()) "Выберите время окончания." else it, color = MaterialTheme.colorScheme.error) }
    }
    IntervalReview(model, draft, enabled)
    MutedText(if (admin) "Время московское" else "Время московское. Слот закрепится после одобрения.")
    Feedback(model)
    if (model.error?.outcomeUnknown == true) {
        OutlinedButton(model::checkSubmission, Modifier.fillMaxWidth(), enabled = !model.busy) {
            Text(if (admin) "Проверить расписание" else "Проверить заявки")
        }
    } else {
        Button(model::submit, Modifier.fillMaxWidth(), enabled = !model.busy) {
            Text(
                when {
                    model.busy -> "Отправляем…"
                    admin -> "Подтвердить бронь"
                    else -> "Отправить заявку"
                },
            )
        }
    }
    val close = { picker = null }
    val now = currentMinute()
    val minimumDate = earliestBookingDate(now)
    val minimumStart = earliestMinute(draft.startDate, now)
    val after = parseTime(draft.start)?.let { LocalDateTime(draft.startDate, it) }
    val minimumEnd = earliestMinute(draft.endDate, now, after)
    when (picker) {
        Picker.StartDate -> DateDialog(draft.startDate, close, minimumDate) { date ->
            model.editDraft {
                val end = if (it.startDate == it.endDate) date else maxOf(date, it.endDate)
                it.copy(startDate = date, endDate = end)
            }
        }
        Picker.EndDate -> DateDialog(draft.endDate, close, maxOf(draft.startDate, minimumDate)) { date -> model.editDraft { it.copy(endDate = date) } }
        Picker.StartTime -> ClockDialog(draft.start, minimumStart, close, startChanged)
        Picker.EndTime -> ClockDialog(draft.end, minimumEnd, close, endChanged)
        null -> Unit
    }
}

@Composable
private fun PickerRow(label: String, value: String, enabled: Boolean, click: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(enabled = enabled, role = SemanticRole.Button, onClick = click)
            .padding(vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, Modifier.weight(1f))
        Text(value.ifBlank { "Выбрать" }, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Medium)
    }
}

@Composable
internal fun RequestsScreen(model: BookingViewModel) {
    val admin = model.actor?.isAdmin == true
    PageTitle(if (admin) "Заявки на бронь" else "Мои заявки")
    Feedback(model)
    if (model.error?.outcomeUnknown == true) {
        TextButton(onClick = model::refresh, enabled = !model.busy) { Text("Проверить заявки") }
    }
    ContentState(model.requests, "Загружаем заявки…", model::refresh) { page ->
        if (page.content.isEmpty()) {
            Panel {
                Text("Заявок пока нет", style = MaterialTheme.typography.titleMedium)
                MutedText(
                    if (admin) "Здесь появятся заявки участников."
                    else "Откройте расписание помещения, чтобы подать заявку.",
                )
            }
        }
        page.content.groupBy { it.status }.entries.sortedBy { it.key.ordinal }.forEach { (status, items) ->
            val heading = when (status) {
                RequestStatus.PENDING -> "На рассмотрении"
                RequestStatus.APPROVED -> "Одобрено"
                RequestStatus.CANCELLED -> "Отменено"
            }
            val tint = when (status) {
                RequestStatus.CANCELLED -> colors.error
                RequestStatus.APPROVED -> colors.primary
                RequestStatus.PENDING -> colors.onSurfaceVariant
            }
            Text("$heading · ${items.size}", style = MaterialTheme.typography.titleMedium,
                color = tint, modifier = Modifier.semantics { heading() })
            items.forEach { request ->
                Panel {
                    Text(request.title, style = MaterialTheme.typography.titleLarge)
                    MutedText(model.roomName(request.roomId))
                    request.cancellationReason?.let { Text("Причина: $it", color = colors.error) }
                    val day = request.startTime.date.label()
                    val interval = intervalLabel(request.startTime, request.endTime)
                    val overnight = request.startTime.date != request.endTime.date
                    Text(if (overnight) interval else "$day · $interval", style = MaterialTheme.typography.bodyMedium)
                    if (admin && request.status == RequestStatus.PENDING) {
                        OutlinedButton(
                            onClick = { model.askToApprove(request) },
                            enabled = !model.busy && model.error?.outcomeUnknown != true,
                        ) {
                            Text("Одобрить заявку")
                        }
                    }
                    if (admin && request.status != RequestStatus.CANCELLED) {
                        TextButton(
                            onClick = { model.askToCancelRequest(request) },
                            enabled = !model.busy && model.error?.outcomeUnknown != true,
                        ) {
                            Text("Отменить заявку", color = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            }
        }
        if (page.page > 0 || page.hasNext) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(onClick = { model.openRequests(page.page - 1) }, enabled = page.page > 0 && !model.busy) {
                    Text("Назад")
                }
                MutedText("Страница ${page.page + 1}")
                TextButton(onClick = { model.openRequests(page.page + 1) }, enabled = page.hasNext && !model.busy) {
                    Text("Далее")
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ClockDialog(value: String, minimumMinute: Int, close: () -> Unit, change: (String) -> Unit) {
    if (minimumMinute >= 1440) {
        AlertDialog(onDismissRequest = close, title = { Text("Выберите другой день") },
            text = { Text("На выбранную дату подходящего времени больше нет.") },
            confirmButton = { TextButton(close) { Text("Понятно") } })
        return
    }
    val apple = LocalAppleControls.current
    if (apple != null) {
        apple.TimeDialog(value, minimumMinute, close, change)
        return
    }
    val time = parseTime(value)
    val initial = maxOf(time?.let { it.hour * 60 + it.minute } ?: maxOf(540, minimumMinute), minimumMinute)
    val state = rememberTimePickerState(initial / 60, initial % 60, is24Hour = true)
    val valid = state.hour * 60 + state.minute >= minimumMinute
    AlertDialog(
        onDismissRequest = close,
        text = { Column(Modifier.verticalScroll(rememberScrollState())) {
            TimePicker(state)
            if (!valid) Text("Выберите время не раньше ${clock(minimumMinute)}.", color = colors.error)
        } },
        confirmButton = {
            TextButton({ change(clock(state.hour * 60 + state.minute)); close() }, enabled = valid) { Text("Готово") }
        },
        dismissButton = { TextButton(close) { Text("Отмена") } },
    )
}

@Composable
private fun Field(
    value: String,
    change: (String) -> Unit,
    label: String,
    error: String?,
    enabled: Boolean,
    hint: String? = null,
    keyboardType: KeyboardType = KeyboardType.Text,
    masked: Boolean = false,
) {
    OutlinedTextField(
        value = value,
        onValueChange = change,
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        label = { Text(label) },
        placeholder = hint?.let { { Text(it) } },
        supportingText = error?.let { { Text(it) } },
        singleLine = true,
        isError = error != null,
        enabled = enabled,
        keyboardOptions = KeyboardOptions(keyboardType = keyboardType, autoCorrectEnabled = false),
        visualTransformation = if (masked) PasswordVisualTransformation() else VisualTransformation.None,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DateDialog(initialDate: LocalDate, close: () -> Unit, minimum: LocalDate = serverNow().date, select: (LocalDate) -> Unit) {
    val apple = LocalAppleControls.current
    if (apple != null) {
        apple.DateDialog(initialDate, minimum, close, select)
        return
    }
    val picker = rememberDatePickerState(initialSelectedDateMillis = maxOf(initialDate, minimum).toPickerMillis(),
        selectableDates = object : SelectableDates {
            override fun isSelectableDate(utcTimeMillis: Long) = pickerDate(utcTimeMillis) >= minimum
            override fun isSelectableYear(year: Int) = year >= minimum.year
        })
    DatePickerDialog(
        onDismissRequest = close,
        confirmButton = {
            TextButton(
                onClick = {
                    picker.selectedDateMillis?.let { select(pickerDate(it)) }
                    close()
                },
                enabled = picker.selectedDateMillis != null,
            ) { Text("Выбрать") }
        },
        dismissButton = { TextButton(onClick = close) { Text("Закрыть") } },
    ) {
        DatePicker(picker, title = null, headline = null)
    }
}
