package ru.booking.booking.request

import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Isolation
import org.springframework.transaction.annotation.Transactional
import ru.booking.booking.BookingInput
import ru.booking.booking.BookingTransactions
import ru.booking.shared.NotFoundException
import ru.booking.shared.ValidationException
import java.time.Clock
import java.time.LocalDateTime

@Service
class BookingRequestTransactions(
    private val requests: BookingRequestRepository,
    private val bookings: BookingTransactions,
    private val clock: Clock,
) {
    @Transactional(isolation = Isolation.READ_COMMITTED)
    fun create(input: BookingInput): BookingApprovalRequest {
        bookings.lockBookableRoom(input.roomId)
        if (input.startTime.isBefore(LocalDateTime.now(clock))) {
            throw ValidationException("Booking start time must not be in the past")
        }
        return requests.create(input)
    }

    @Transactional(isolation = Isolation.READ_COMMITTED, rollbackFor = [Exception::class])
    fun approve(
        id: Long,
        authorName: String,
        adminId: Long,
    ): BookingApprovalRequest {
        val request = requests.find(id, lock = true) ?: throw NotFoundException("Booking request $id not found")
        if (request.status == BookingRequestStatus.APPROVED) return request

        val input = BookingInput(request.roomId, authorName, request.title, request.startTime, request.endTime, request.userId)
        val booking = bookings.create(input, approvingRequest = true)
        return requests.approve(id, booking.id, adminId, clock.instant())
    }
}
