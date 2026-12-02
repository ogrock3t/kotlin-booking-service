package ru.booking.booking.history

import org.springframework.beans.factory.annotation.Value
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Repository
import ru.booking.booking.Booking
import java.sql.Types
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneOffset

@Repository
class BookingHistoryRepository(
    private val jdbc: JdbcClient,
    @Value("\${app.pagination.history-page-size}") private val pageSize: Int,
) {
    init {
        require(pageSize in 1 until Int.MAX_VALUE) { "BOOKING_HISTORY_PAGE_SIZE must allow fetching one additional row" }
    }

    fun record(event: BookingEvent) {
        val booking = event.booking
        jdbc.sql(
            """
            INSERT INTO booking_history
                (booking_id, room_id, user_id, booked_by, title, start_time, end_time, status, changed_at)
            VALUES
                (:bookingId, :roomId, :userId, :bookedBy, :title, :startTime, :endTime, :status, :changedAt)
            ON CONFLICT (booking_id) DO UPDATE SET status = EXCLUDED.status, changed_at = EXCLUDED.changed_at
            WHERE booking_history.status = 'CONFIRMED' AND EXCLUDED.status = 'CANCELLED'
            """.trimIndent(),
        )
            .param("bookingId", booking.id)
            .param("roomId", booking.roomId)
            .param("userId", booking.userId, Types.BIGINT)
            .param("bookedBy", booking.bookedBy)
            .param("title", booking.title)
            .param("startTime", booking.startTime)
            .param("endTime", booking.endTime)
            .param("status", event.status.name)
            .param("changedAt", event.changedAt.atOffset(ZoneOffset.UTC))
            .update()
    }

    fun findPage(page: Int): BookingHistoryPage {
        val events =
            jdbc.sql(
                """
                SELECT booking_id, room_id, user_id, booked_by, title, start_time, end_time, status, changed_at
                FROM booking_history ORDER BY booking_id DESC
                LIMIT :limit OFFSET :offset
                """.trimIndent(),
            )
                .param("limit", pageSize + 1)
                .param("offset", page.toLong() * pageSize)
                .query { row, _ ->
                    BookingEvent(
                        Booking(
                            row.getLong("booking_id"),
                            row.getLong("room_id"),
                            row.getString("booked_by"),
                            row.getString("title"),
                            row.getObject("start_time", LocalDateTime::class.java),
                            row.getObject("end_time", LocalDateTime::class.java),
                            row.getObject("user_id", Long::class.javaObjectType),
                        ),
                        BookingStatus.valueOf(row.getString("status")),
                        row.getObject("changed_at", OffsetDateTime::class.java).toInstant(),
                    )
                }
                .list()

        return BookingHistoryPage(events.take(pageSize), page, pageSize, events.size > pageSize)
    }
}
