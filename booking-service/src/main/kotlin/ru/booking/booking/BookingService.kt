package ru.booking.booking

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.springframework.stereotype.Service
import ru.booking.booking.history.BookingHistoryPage
import ru.booking.booking.history.BookingHistoryRepository
import ru.booking.booking.room.RoomCatalogClient
import ru.booking.contract.users.v1.Actor
import ru.booking.shared.NotFoundException
import ru.booking.shared.ValidationException
import java.time.LocalDate

@Service
class BookingService(
    private val repository: BookingRepository,
    private val rooms: RoomCatalogClient,
    private val transactions: BookingTransactions,
    private val history: BookingHistoryRepository,
) {
    suspend fun findById(id: Long): Booking =
        withContext(Dispatchers.IO) {
            repository.findById(id) ?: throw NotFoundException("Booking $id not found")
        }

    suspend fun findHistory(page: Int): BookingHistoryPage {
        if (page < 0) throw ValidationException("Page must be zero or positive")
        return withContext(Dispatchers.IO) { history.findPage(page) }
    }

    suspend fun findByRoomAndDate(
        roomId: Long,
        date: LocalDate,
    ): List<Booking> {
        rooms.findById(roomId)
        return withContext(Dispatchers.IO) { transactions.findByRoomAndDate(roomId, date) }
    }

    suspend fun create(input: BookingInput): Booking {
        input.validate()
        rooms.findById(input.roomId)
        return withContext(Dispatchers.IO) { transactions.create(input) }
    }

    suspend fun cancel(
        id: Long,
        actor: Actor,
    ) {
        withContext(Dispatchers.IO) { transactions.cancel(id, actor) }
    }
}
