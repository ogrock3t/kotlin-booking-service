package ru.booking.mobile

import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlin.test.*

class DateLimitsTest {
    private val today = LocalDate(2026, 12, 17)

    @Test fun todayStartsAtTheNextWholeMinute() {
        val now = LocalDateTime.parse("2026-12-17T18:42:35")
        assertEquals(1123, earliestMinute(today, now))
        assertEquals(0, earliestMinute(today.plusDays(1), now))
        assertEquals(1440, earliestMinute(today.plusDays(-1), now))
    }

    @Test fun endMustBeLaterThanStartOnTheSameDay() {
        val now = LocalDateTime.parse("2026-12-17T10:00:00")
        val start = LocalDateTime.parse("2026-12-17T20:30:00")
        assertEquals(1231, earliestMinute(today, now, start))
        assertEquals(0, earliestMinute(today.plusDays(1), now, start))
    }

    @Test fun finalMinuteRequiresTheNextDay() {
        val now = LocalDateTime.parse("2026-12-17T23:59:00")
        assertEquals(1440, earliestMinute(today, now))
        assertEquals(today.plusDays(1), earliestBookingDate(now))
        assertEquals(today, earliestBookingDate(LocalDateTime.parse("2026-12-17T23:58:59")))
    }
}
