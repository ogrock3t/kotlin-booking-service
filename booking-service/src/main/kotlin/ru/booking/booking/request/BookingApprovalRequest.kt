package ru.booking.booking.request

import java.time.Instant
import java.time.LocalDateTime

enum class BookingRequestStatus { PENDING, APPROVED }

data class BookingApprovalRequest(
    val id: Long,
    val roomId: Long,
    val userId: Long,
    val title: String,
    val startTime: LocalDateTime,
    val endTime: LocalDateTime,
    val status: BookingRequestStatus,
    val bookingId: Long?,
    val approvedBy: Long?,
    val approvedAt: Instant?,
)

data class BookingRequestPage(val content: List<BookingApprovalRequest>, val page: Int, val size: Int, val hasNext: Boolean)
