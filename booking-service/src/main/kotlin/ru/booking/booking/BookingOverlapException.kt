package ru.booking.booking

import java.time.LocalDateTime

data class BookingConflict(val title: String, val startTime: LocalDateTime, val endTime: LocalDateTime)

class BookingOverlapException(val conflicts: List<BookingConflict>) : RuntimeException("Room is already booked for this time")
