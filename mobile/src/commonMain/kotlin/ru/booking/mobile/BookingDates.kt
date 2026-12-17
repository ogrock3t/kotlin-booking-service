@file:OptIn(kotlin.time.ExperimentalTime::class)

package ru.booking.mobile

import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.LocalTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.atStartOfDayIn
import kotlinx.datetime.plus
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Clock
import kotlin.time.Instant

private val serverZone = TimeZone.of("Europe/Moscow")

internal fun serverNow(): LocalDateTime = Clock.System.now().toLocalDateTime(serverZone)

internal fun LocalDate.plusDays(days: Int): LocalDate = plus(days, DateTimeUnit.DAY)

internal fun LocalDate.toPickerMillis(): Long = atStartOfDayIn(TimeZone.UTC).toEpochMilliseconds()

internal fun pickerDate(millis: Long): LocalDate =
    Instant.fromEpochMilliseconds(millis).toLocalDateTime(TimeZone.UTC).date

internal fun LocalDate.label(): String = "${day.toString().padStart(2, '0')} ${months[month.ordinal]} $year"

internal fun intervalLabel(start: LocalDateTime, end: LocalDateTime): String {
    val fromLabel = start.time.minuteLabel()
    val tillLabel = end.time.minuteLabel()
    return if (start.date == end.date) {
        "$fromLabel – $tillLabel"
    } else {
        "${start.date.label()}, $fromLabel – ${end.date.label()}, $tillLabel"
    }
}

private fun LocalTime.minuteLabel(): String = toString().take(5)

private val months = listOf(
    "января", "февраля", "марта", "апреля", "мая", "июня",
    "июля", "августа", "сентября", "октября", "ноября", "декабря",
)

internal data class ReservationDraft(
    val room: Room,
    val startDate: LocalDate,
    val endDate: LocalDate = startDate,
    val title: String = "",
    val start: String = "",
    val end: String = "",
) {
    fun validate(now: LocalDateTime = serverNow()): DraftValidation {
        val titleError = when {
            title.isBlank() -> "Введите название встречи."
            title.trim().length > 200 -> "Максимум 200 символов."
            else -> null
        }
        val from = parseTime(start)?.let { LocalDateTime(startDate, it) }
        val till = parseTime(end)?.let { LocalDateTime(endDate, it) }
        val startError = when {
            from == null -> "Введите время в формате ЧЧ:ММ."
            from < now -> "Выберите время в будущем."
            else -> null
        }
        val endError = when {
            till == null -> "Введите время в формате ЧЧ:ММ."
            from != null && till <= from -> "Окончание должно быть позже начала."
            else -> null
        }
        val input = if (titleError == null && startError == null && endError == null && from != null && till != null) {
            ReservationInput(
                room.id,
                title.trim(),
                "${from.date}T${from.time.minuteLabel()}:00",
                "${till.date}T${till.time.minuteLabel()}:00",
            )
        } else {
            null
        }
        return DraftValidation(titleError, startError, endError, input)
    }
}

internal data class DraftValidation(
    val title: String?,
    val start: String?,
    val end: String?,
    val input: ReservationInput?,
)

private val timeFormat = Regex("[0-9]{2}:[0-9]{2}")

internal fun parseTime(value: String): LocalTime? =
    value.takeIf(timeFormat::matches)?.let { runCatching { LocalTime.parse(it) }.getOrNull() }

// Minute precision requires the next whole minute when selecting today's time.
internal fun earliestMinute(day: LocalDate, now: LocalDateTime, after: LocalDateTime? = null): Int {
    val afterMinute = after?.let { it.minuteOn(day) + 1 } ?: 0
    return maxOf(0, now.minuteOn(day) + 1, afterMinute).coerceIn(0, 1440)
}

internal fun earliestBookingDate(now: LocalDateTime): LocalDate =
    if (earliestMinute(now.date, now) == 1440) now.date.plusDays(1) else now.date
