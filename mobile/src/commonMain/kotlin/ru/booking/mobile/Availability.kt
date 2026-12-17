package ru.booking.mobile

import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.daysUntil

internal data class Slot(val from: Int, val until: Int) {
    val length get() = until - from
    fun overlaps(other: Slot) = from < other.until && other.from < until
    fun label() = "${clock(from)} – ${clock(until)}"
}

internal fun clock(minutes: Int) =
    (minutes / 60).toString().padStart(2, '0') + ":" + (minutes % 60).toString().padStart(2, '0')

internal fun LocalDateTime.minuteOn(day: LocalDate) =
    day.daysUntil(date) * 1440 + hour * 60 + minute

internal fun Booking.slot(day: LocalDate): Slot {
    val extra = if (endTime.second != 0 || endTime.nanosecond != 0) 1 else 0
    return Slot(startTime.minuteOn(day).coerceIn(0, 1440), (endTime.minuteOn(day) + extra).coerceIn(0, 1440))
}

// Intervals are half-open. Adjacent meetings can share a boundary.
internal fun gaps(busy: List<Slot>, earliest: Int = 0): List<Slot> = buildList {
    var cursor = earliest.coerceIn(0, 1440)
    for (slot in busy.sortedBy { it.from }) {
        if (slot.length <= 0) continue
        if (cursor < slot.from) add(Slot(cursor, slot.from))
        cursor = maxOf(cursor, slot.until)
    }
    if (cursor < 1440) add(Slot(cursor, 1440))
}

internal fun suggestions(
    busy: List<Slot>,
    earliest: Int,
    length: Int,
    preferred: Int = earliest,
): List<Slot> {
    if (length <= 0) return emptyList()
    val candidates = gaps(busy, earliest).filter { it.length >= length }.flatMap { gap ->
        val closest = preferred.coerceIn(gap.from, gap.until - length)
        listOf(closest, closest - length, closest + length)
            .filter { it >= gap.from && it + length <= gap.until }
            .map { Slot(it, it + length) }
    }
    return candidates.sortedBy { kotlin.math.abs(it.from - preferred) }.take(3)
}

internal fun ReservationDraft.interval(): Slot? {
    val from = parseTime(start) ?: return null
    val until = parseTime(end) ?: return null
    return Slot(from.hour * 60 + from.minute, startDate.daysUntil(endDate) * 1440 + until.hour * 60 + until.minute)
        .takeIf { it.length > 0 }
}

internal fun ReservationDraft.at(day: LocalDate, slot: Slot) = copy(
    startDate = day, endDate = day.plusDays(slot.until / 1440),
    start = clock(slot.from), end = clock(slot.until % 1440),
)

internal fun duration(minutes: Int) = listOfNotNull(
    if (minutes >= 60) "${minutes / 60} ч" else null,
    if (minutes % 60 != 0) "${minutes % 60} мин" else null,
).joinToString(" ")

internal val equipmentNames = mapOf(
    "Проектор" to "проектор", "Доска" to "доск", "Экран" to "экран",
    "Компьютеры" to "компьютер", "Телевизор" to "телевизор", "Камера" to "камер", "Микрофон" to "микрофон",
)

internal fun Room.equipment() = equipmentNames.filterValues { word ->
    description.contains(word, true) && !description.contains("без $word", true)
}.keys
