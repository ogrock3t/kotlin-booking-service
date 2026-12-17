package ru.booking.booking.request

import org.springframework.jdbc.core.RowMapper
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Repository
import ru.booking.booking.BookingInput
import java.time.Instant
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneOffset

@Repository
class BookingRequestRepository(private val jdbc: JdbcClient) {
    private val requestMapper =
        RowMapper { row, _ ->
            BookingApprovalRequest(
                id = row.getLong("id"),
                roomId = row.getLong("room_id"),
                userId = row.getLong("user_id"),
                title = row.getString("title"),
                startTime = row.getObject("start_time", LocalDateTime::class.java),
                endTime = row.getObject("end_time", LocalDateTime::class.java),
                status = BookingRequestStatus.valueOf(row.getString("status")),
                bookingId = row.getObject("booking_id", Long::class.javaObjectType),
                approvedBy = row.getObject("approved_by", Long::class.javaObjectType),
                approvedAt = row.getObject("approved_at", OffsetDateTime::class.java)?.toInstant(),
                cancellationReason = row.getString("cancellation_reason"),
            )
        }

    fun find(
        id: Long,
        lock: Boolean = false,
    ): BookingApprovalRequest? {
        val lockingClause = if (lock) " FOR UPDATE" else ""
        return jdbc.sql("SELECT * FROM booking_requests WHERE id = :id$lockingClause")
            .param("id", id)
            .query(requestMapper)
            .optional()
            .orElse(null)
    }

    fun create(input: BookingInput): BookingApprovalRequest =
        jdbc.sql(
            """
            INSERT INTO booking_requests (room_id, user_id, title, start_time, end_time)
            VALUES (:roomId, :userId, :title, :startTime, :endTime)
            RETURNING *
            """.trimIndent(),
        )
            .param("roomId", input.roomId)
            .param("userId", checkNotNull(input.userId))
            .param("title", input.title)
            .param("startTime", input.startTime)
            .param("endTime", input.endTime)
            .query(requestMapper)
            .single()

    fun list(
        userId: Long?,
        limit: Int,
        offset: Long,
    ): List<BookingApprovalRequest> {
        val where = if (userId == null) "" else "WHERE user_id = :userId"
        val query = jdbc.sql("SELECT * FROM booking_requests $where ORDER BY id DESC LIMIT :limit OFFSET :offset")
        if (userId != null) query.param("userId", userId)
        return query.param("limit", limit).param("offset", offset).query(requestMapper).list()
    }

    fun cancel(id: Long, reason: String?): BookingApprovalRequest =
        jdbc.sql(
            """
            UPDATE booking_requests SET status = 'CANCELLED', cancellation_reason = :reason
            WHERE id = :id RETURNING *
            """.trimIndent(),
        ).param("id", id).param("reason", reason, java.sql.Types.VARCHAR).query(requestMapper).single()

    fun cancelByBooking(bookingId: Long) {
        jdbc.sql("UPDATE booking_requests SET status = 'CANCELLED' WHERE booking_id = :id AND status = 'APPROVED'")
            .param("id", bookingId).update()
    }

    fun approve(
        id: Long,
        bookingId: Long,
        approvedBy: Long,
        approvedAt: Instant,
    ): BookingApprovalRequest =
        jdbc.sql(
            """
            UPDATE booking_requests
            SET status = 'APPROVED', booking_id = :bookingId, approved_by = :approvedBy, approved_at = :approvedAt
            WHERE id = :id AND status = 'PENDING'
            RETURNING *
            """.trimIndent(),
        )
            .param("id", id)
            .param("bookingId", bookingId)
            .param("approvedBy", approvedBy)
            .param("approvedAt", approvedAt.atOffset(ZoneOffset.UTC))
            .query(requestMapper)
            .single()
}
