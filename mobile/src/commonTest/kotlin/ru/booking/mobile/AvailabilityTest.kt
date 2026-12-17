package ru.booking.mobile

import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlin.test.*

class AvailabilityTest {
    private val date = LocalDate(2026, 12, 16)

    @Test fun roomMustFitEveryoneAndHaveAllEquipment() {
        val room = Room(1, "Зал", 17, "С проектором и доской")
        val required = listOf("Проектор", "Доска")
        assertTrue(room.matchesFilters(17, required))
        assertFalse(room.matchesFilters(18, required))
        assertFalse(room.copy(description = "С доской").matchesFilters(17, required))
        assertTrue(room.matchesFilters(0, emptyList()))
    }

    @Test fun freeTimeExcludesOverlapsAndPast() {
        val busy = listOf(Slot(540,600), Slot(600,630), Slot(560,580), Slot(720,1440))
        assertEquals(listOf(Slot(630,720)), gaps(busy, 550))
        assertEquals(listOf(Slot(630,675), Slot(675,720)), suggestions(busy, 550, 45))
        assertTrue(gaps(emptyList(), 1440).isEmpty())
        assertFalse(Slot(0,540).overlaps(busy.first()))
    }

    @Test fun conflictOffersNearestTimesOnBothSides() {
        val choices = suggestions(listOf(Slot(740, 810)), 0, 60, preferred = 720)
        assertEquals(listOf(Slot(680, 740), Slot(810, 870)), choices.take(2))
    }

    @Test fun overnightBookingIsClippedToEachDay() {
        val booking = Booking(1, "Встреча", "Автор",
            LocalDateTime.parse("2026-12-16T23:15"), LocalDateTime.parse("2026-12-17T00:30"))
        assertEquals(Slot(1395,1440), booking.slot(date))
        assertEquals(Slot(0,30), booking.slot(date.plusDays(1)))
    }

    @Test fun midnightIsSubmittedOnNextDay() {
        val draft = ReservationDraft(Room(1, "Зал", 10, ""), date, title = "Встреча")
            .at(date, Slot(1380,1440))
        assertEquals("00:00", draft.end)
        assertEquals(60, draft.interval()?.length)
        assertEquals("2026-12-17T00:00:00", draft.validate(LocalDateTime.parse("2026-12-16T15:00")).input?.endTime)
        assertNull(draft.copy(endDate = date).interval())
    }
}
