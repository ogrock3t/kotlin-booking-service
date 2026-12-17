package ru.booking.mobile

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.datetime.LocalDateTime

@Composable
internal fun currentMinute(): LocalDateTime {
    var now by remember { mutableStateOf(serverNow()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(15000)
            now = serverNow()
        }
    }
    return now
}

@Composable
internal fun DayScale(busy: List<Slot>, marker: Int? = null, selection: Slot? = null) {
    val track = colors.primaryContainer
    val booked = colors.onSurfaceVariant
    val accent = colors.primary
    val danger = colors.error
    val summary = busy.joinToString { it.label() }.ifEmpty { "нет" }
    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Canvas(Modifier.fillMaxWidth().height(16.dp).semantics { contentDescription = "Занятые интервалы: $summary" }) {
            val unit = size.width / 1440f
            fun band(slot: Slot, color: Color, height: Float) {
                val end = slot.until.coerceAtMost(1440)
                if (end <= slot.from) return
                drawRoundRect(color, Offset(slot.from * unit, (size.height-height)/2),
                    Size(((end-slot.from)*unit).coerceAtLeast(1f), height), CornerRadius(2.dp.toPx()))
            }
            for (hour in 0..23) band(Slot(hour*60, hour*60+55), track, 8.dp.toPx())
            busy.forEach { band(it, booked, 8.dp.toPx()) }
            if (selection != null) {
                band(selection, accent, 12.dp.toPx())
                busy.filter(selection::overlaps).forEach {
                    band(Slot(maxOf(it.from, selection.from), minOf(it.until, selection.until)), danger, 14.dp.toPx())
                }
            }
            if (marker != null) drawLine(accent, Offset(marker*unit, 0f), Offset(marker*unit, size.height), 2.dp.toPx())
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            listOf("00", "06", "12", "18", "24").forEach {
                Text(it, color = colors.onSurfaceVariant, style = MaterialTheme.typography.labelSmall)
            }
        }
    }
}

@Composable
internal fun RoomsScreen(model: BookingViewModel) {
    val actor = model.actor ?: return
    var query by rememberSaveable { mutableStateOf("") }
    var seats by rememberSaveable { mutableStateOf(0) }
    var equipment by rememberSaveable { mutableStateOf(listOf<String>()) }
    var free by rememberSaveable { mutableStateOf(false) }
    val now = currentMinute()
    val minute = now.minuteOn(now.date)
    PageTitle("Помещения", if (actor.isAdmin) "Администратор · ${now.date.label()} · МСК" else "Сегодня, ${now.date.label()} · МСК")
    if (actor.isAdmin) {
        ActionButton("Добавить аудиторию", model::openNewRoom, Modifier.fillMaxWidth(), !model.busy, ActionStyle.Tonal)
    }
    Feedback(model)
    ContentState(model.rooms, "Получаем помещения…", model::refresh) { rooms ->
        if (rooms.isEmpty()) {
            Panel { Text("В каталоге пока нет помещений") }
            return@ContentState
        }
        val schedule = remember(rooms, now.date) { mutableStateMapOf<Long, Load<List<Booking>>>() }
        LaunchedEffect(rooms, now.date, minute / 5, model.catalogRevision) {
            rooms.forEach { room -> launch { schedule[room.id] = model.preview(room.id, now.date) } }
        }
        val apple = LocalAppleControls.current
        if (apple != null) apple.Field(query, "Название или оборудование", "search", false, 200, true,
            Modifier.fillMaxWidth().height(50.dp)) { query = it }
        else TextField(query, { query = it }, Modifier.fillMaxWidth(), singleLine = true,
            placeholder = { Text("Название или оборудование") },
            leadingIcon = { Icon(Icons.Default.Search, "Поиск") },
            trailingIcon = if (query.isBlank()) null else {
                { IconButton({ query = "" }) { Icon(Icons.Default.Close, "Очистить") } }
            },
            shape = panelShape, colors = TextFieldDefaults.colors(
                focusedContainerColor = colors.surface, unfocusedContainerColor = colors.surface,
                focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent,
            ))
        RoomFilters(
            free, { free = !free },
            seats, { seats = it },
            equipment, { equipment = it },
            rooms.flatMap { it.equipment() }.distinct(),
        )
        if (schedule.values.any { it is Load.Error }) {
            MutedText("Часть расписаний недоступна. Потяните вниз для обновления.")
        }
        val results = rooms.filter { room ->
            val bookings = (schedule[room.id] as? Load.Data)?.value
            room.matchesFilters(seats, equipment) &&
                "${room.name} ${room.description} ${room.equipment().joinToString()}".contains(query.trim(), true) &&
                (!free || bookings?.none { now >= it.startTime && now < it.endTime } == true)
        }
        if (results.isEmpty()) {
            if (free && schedule.size < rooms.size) MutedText("Проверяем расписание…")
            else Panel {
                Text("Нет подходящих помещений", style = MaterialTheme.typography.titleMedium)
                ActionButton("Сбросить фильтры", { seats = 0; free = false; equipment = emptyList(); query = "" }, style = ActionStyle.Plain)
            }
        }
        results.forEach { room ->
            CatalogCard({ model.openSchedule(room) }, !model.busy) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(room.name, style = MaterialTheme.typography.titleLarge)
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Icon(Icons.Default.Person, null, Modifier.size(18.dp), tint = colors.onSurfaceVariant)
                        MutedText((listOf("Мест: ${room.capacity}") + room.equipment()).joinToString(" · "))
                    }
                    when (val data = schedule[room.id]) {
                        is Load.Error -> MutedText("Расписание недоступно")
                        is Load.Data -> {
                            val slots = data.value.map { it.slot(now.date) }.filter { it.length > 0 }
                            val gap = gaps(slots, minute).firstOrNull()
                            val available = gap?.from == minute
                            val status = when {
                                gap == null -> "Занято до конца дня"
                                available && gap.until == 1440 -> "Свободно до конца дня"
                                available -> "Свободно до ${clock(gap.until)}"
                                else -> "Занято · свободно с ${clock(gap.from)}"
                            }
                            Text(status, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold,
                                color = if (available) colors.primary else colors.onSurfaceVariant)
                            DayScale(slots, minute)
                        }
                        else -> MutedText("Проверяем занятость…")
                    }
                }
            }
        }
    }
}

@Composable
private fun CatalogCard(click: () -> Unit, enabled: Boolean, content: @Composable () -> Unit) {
    if (LocalAppleControls.current == null) {
        Surface(onClick = click, modifier = Modifier.fillMaxWidth(), enabled = enabled,
            shape = panelShape, color = colors.surface, content = content)
    } else {
        Box(Modifier.fillMaxWidth().background(colors.surface, panelShape).clickable(
            interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
            indication = null, enabled = enabled, role = androidx.compose.ui.semantics.Role.Button, onClick = click,
        )) { content() }
    }
}
