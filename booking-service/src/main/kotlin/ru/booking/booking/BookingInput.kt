package ru.booking.booking

import ru.booking.shared.ValidationException
import java.time.LocalDateTime
import java.time.temporal.ChronoUnit

data class BookingInput(
    val roomId: Long,
    val bookedBy: String,
    val title: String,
    val startTime: LocalDateTime,
    val endTime: LocalDateTime,
    val userId: Long? = null,
) {
    fun validate() {
        if (roomId <= 0) throw ValidationException("Room ID must be positive")
        if (bookedBy.isBlank() || bookedBy.length > 100) {
            throw ValidationException("Booker name must contain between 1 and 100 characters")
        }
        if (title.isBlank() || title.length > 200) {
            throw ValidationException("Booking title must contain between 1 and 200 characters")
        }
        if (!endTime.isAfter(startTime)) throw ValidationException("End time must be after start time")
        if (startTime != startTime.truncatedTo(ChronoUnit.MICROS) || endTime != endTime.truncatedTo(ChronoUnit.MICROS)) {
            throw ValidationException("Time precision must not exceed 6 fractional digits")
        }
    }
}
