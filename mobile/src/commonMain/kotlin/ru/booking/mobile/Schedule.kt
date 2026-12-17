package ru.booking.mobile

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.datetime.LocalDate
import kotlinx.datetime.daysUntil

@Composable
internal fun WeekStrip(model: BookingViewModel) {
    val origin = remember(model.date.year, model.date.month) { model.date }
    val state = rememberLazyListState(365)
    val index = 365 + origin.daysUntil(model.date)
    val days = listOf("Пн","Вт","Ср","Чт","Пт","Сб","Вс")
    LaunchedEffect(index) { state.scrollToItem((index - 2).coerceAtLeast(0)) }
    LazyRow(state = state, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        items(731) { i ->
            val day = origin.plusDays(i - 365)
            val chosen = day == model.date
            val apple = LocalAppleControls.current
            if (apple != null) {
                apple.Action("${days[day.dayOfWeek.ordinal]}\n${day.day}", if (chosen) "selectedDay" else "day",
                    !model.busy && day >= serverNow().date, Modifier.width(48.dp * LocalDensity.current.fontScale.coerceAtLeast(1f)).height(64.dp * LocalDensity.current.fontScale.coerceAtLeast(1f))) { model.changeDate(day) }
            } else Surface({ model.changeDate(day) }, enabled = !model.busy && day >= serverNow().date,
                modifier = Modifier.width(48.dp).semantics { selected = chosen; contentDescription = day.label() },
                shape = RoundedCornerShape(16.dp), color = if (chosen) colors.primary else colors.surface) {
                Column(Modifier.padding(vertical = 10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(days[day.dayOfWeek.ordinal], style = MaterialTheme.typography.labelMedium)
                    Text(day.day.toString(), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

@Composable
internal fun Timeline(model: BookingViewModel, bookings: List<Booking>) {
    val now = currentMinute()
    val day = model.loadedScheduleDate ?: model.date
    val today = now.date == day
    val current = now.minuteOn(day)
    val busy = bookings.sortedBy { it.startTime }.filter { it.slot(day).length > 0 }
    val slots = busy.map { it.slot(day) }
    val free = gaps(slots, if (today) current+1 else current)
    Panel(Modifier.alpha(if (model.refreshing || !model.scheduleReady) 0.55f else 1f)) {
        DayScale(slots, if (today) current else null)
        MutedText("Мятный — свободно, серый — занято · МСК")
        val hours = (0..23).filter { hour -> free.any { it.from <= hour*60 && it.until >= (hour+1)*60 } }
        if (hours.isNotEmpty()) {
            Text("На один час", style = MaterialTheme.typography.titleMedium)
            val hourState = rememberLazyListState()
            LaunchedEffect(model.date, hours) {
                hourState.scrollToItem(hours.indexOfFirst { it >= 9 }.coerceAtLeast(0))
            }
            LazyRow(state = hourState, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                items(hours.size) { i ->
                    val from = hours[i]*60
                    ActionButton(clock(from), { model.openReservation(Slot(from, from+60)) },
                        enabled = !model.busy && !model.refreshing, style = ActionStyle.Chip)
                }
            }
        }
        (free.map { it to null } + busy.map { it.slot(day) to it }).sortedBy { it.first.from }
            .forEach { (slot, booking) ->
                HorizontalDivider(color = colors.outlineVariant)
                if (booking == null) {
                    ActionButton("${slot.label()} · Выбрать", { model.openReservation(Slot(slot.from, minOf(slot.from+60, slot.until))) },
                        Modifier.fillMaxWidth(), !model.busy && !model.refreshing, ActionStyle.Plain)
                } else {
                    Column(Modifier.padding(vertical = 6.dp)) {
                        Text(slot.label(), style = MaterialTheme.typography.labelLarge)
                        Text(booking.title, style = MaterialTheme.typography.titleMedium)
                        MutedText(booking.bookedBy)
                        if (model.actor?.isAdmin == true || model.actor?.id == booking.userId) {
                            ActionButton("Отменить бронь", { model.askToCancel(booking) },
                                enabled = !model.busy && !model.refreshing && model.scheduleReady && model.error?.outcomeUnknown != true,
                                style = ActionStyle.Destructive)
                        }
                    }
                }
            }
        if (free.isEmpty() && busy.isEmpty()) MutedText("В этот день бронирований не было")
    }
}

@Composable
private fun preview(model: BookingViewModel, id: Long, day: LocalDate): Load<List<Booking>> {
    var data by remember(id, day, model.error) { mutableStateOf<Load<List<Booking>>>(Load.Loading) }
    LaunchedEffect(id, day, model.error) {
        data = model.preview(id, day)
    }
    return data
}

@Composable
internal fun IntervalReview(model: BookingViewModel, draft: ReservationDraft, enabled: Boolean) {
    val selected = draft.interval() ?: return
    Text("Длительность · ${duration(selected.length)}", style = MaterialTheme.typography.titleMedium)
    val now = currentMinute()
    val count = (selected.until - 1) / 1440 + 1
    var conflict = false
    val first = preview(model, draft.room.id, draft.startDate)
    for (offset in 0 until minOf(count, 7)) {
        val day = draft.startDate.plusDays(offset)
        val data = if (offset == 0) first else preview(model, draft.room.id, day)
        val range = Slot(maxOf(0, selected.from - offset*1440), minOf(1440, selected.until - offset*1440))
        when (data) {
            is Load.Data -> {
                val slots = data.value.map { it.slot(day) }
                if (count > 1) MutedText(day.label())
                DayScale(slots, selection = range)
                data.value.filter { it.slot(day).overlaps(range) }.forEach {
                    conflict = true
                    Notice("Пересечение с «${it.title}» · ${it.slot(day).label()}", true)
                }
            }
            is Load.Error -> MutedText("Не удалось проверить ${day.label()}. Интервал проверит сервер.")
            Load.Loading -> MutedText("Проверяем занятость…")
        }
    }
    if (count > 7) MutedText("Показаны первые 7 дней. Весь интервал проверит сервер.")
    if (!conflict || first !is Load.Data || !enabled) return
    val day = draft.startDate
    val minimum = maxOf(0, now.minuteOn(day) + 1)
    val length = selected.length.coerceAtMost(1440)
    val today = suggestions(first.value.map { it.slot(day) }, minimum, length, selected.from)
    val target = if (today.isEmpty()) day.plusDays(1) else day
    val options = if (today.isNotEmpty()) today else {
        val next = preview(model, draft.room.id, target) as? Load.Data ?: return
        suggestions(next.value.map { it.slot(target) }, maxOf(0, now.minuteOn(target)+1), length, selected.from)
    }
    if (options.isEmpty()) return
    Text("Свободно ${target.label()} · ${duration(length)}", style = MaterialTheme.typography.titleMedium)
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEach { option ->
            ActionButton(option.label(), { model.editDraft { it.at(target, option) } }, style = ActionStyle.Chip)
        }
    }
}
