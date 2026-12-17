package ru.booking.booking.request

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.springframework.beans.factory.annotation.Value
import org.springframework.stereotype.Service
import ru.booking.booking.BookingInput
import ru.booking.booking.room.RoomCatalogClient
import ru.booking.booking.user.UserCatalogClient
import ru.booking.booking.user.requireOwnerOrAdmin
import ru.booking.booking.user.requireRole
import ru.booking.contract.users.v1.Actor
import ru.booking.contract.users.v1.UserRole
import ru.booking.shared.ConflictException
import ru.booking.shared.NotFoundException
import ru.booking.shared.ValidationException

@Service
class BookingRequestService(
    private val requests: BookingRequestRepository,
    private val transactions: BookingRequestTransactions,
    private val rooms: RoomCatalogClient,
    private val users: UserCatalogClient,
    @Value("\${app.pagination.request-page-size}") private val pageSize: Int,
) {
    init {
        require(pageSize in 1 until Int.MAX_VALUE) { "BOOKING_REQUEST_PAGE_SIZE must allow fetching one additional row" }
    }

    suspend fun create(
        actor: Actor,
        input: BookingInput,
    ): BookingApprovalRequest {
        actor.requireRole(UserRole.PARTICIPANT)
        input.validate()
        rooms.findById(input.roomId)
        return withContext(Dispatchers.IO) { transactions.create(input) }
    }

    suspend fun findById(
        actor: Actor,
        id: Long,
    ): BookingApprovalRequest = load(id).also { actor.requireOwnerOrAdmin(it.userId) }

    suspend fun list(
        actor: Actor,
        page: Int,
    ): BookingRequestPage {
        if (page < 0) throw ValidationException("Page must be zero or positive")
        val userId = if (actor.role == UserRole.ADMIN) null else actor.id
        val results = withContext(Dispatchers.IO) { requests.list(userId, pageSize + 1, page.toLong() * pageSize) }
        return BookingRequestPage(results.take(pageSize), page, pageSize, results.size > pageSize)
    }

    suspend fun approve(
        actor: Actor,
        id: Long,
    ): BookingApprovalRequest {
        actor.requireRole(UserRole.ADMIN)
        val request = load(id)
        if (request.status == BookingRequestStatus.APPROVED) return request
        if (request.status == BookingRequestStatus.CANCELLED) throw ConflictException("Booking request is cancelled")
        val author = users.findById(request.userId)
        if (!author.active) throw ConflictException("Booking request author is inactive")
        rooms.findById(request.roomId)
        return withContext(Dispatchers.IO) { transactions.approve(id, author.name, actor.id) }
    }

    suspend fun cancel(actor: Actor, id: Long, reason: String?): BookingApprovalRequest {
        actor.requireRole(UserRole.ADMIN)
        if (id <= 0) throw ValidationException("Booking request ID must be positive")
        val note = reason?.trim()?.takeIf(String::isNotEmpty)
        if (note != null && (note.length > 500 || '\u0000' in note)) {
            throw ValidationException("Invalid cancellation reason (maximum 500 characters)")
        }
        return withContext(Dispatchers.IO) { transactions.cancel(id, actor, note) }
    }

    private suspend fun load(id: Long): BookingApprovalRequest {
        if (id <= 0) throw ValidationException("Booking request ID must be positive")
        return withContext(Dispatchers.IO) { requests.find(id) ?: throw NotFoundException("Booking request $id not found") }
    }
}
