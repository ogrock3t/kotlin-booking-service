package ru.booking.mobile

import androidx.compose.ui.graphics.ImageBitmap
import io.ktor.util.encodeBase64
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.datetime.LocalDate
import kotlinx.datetime.daysUntil

internal data class CatalogPage(val rooms: List<Room>, val bookings: Map<Long, Load<List<Booking>>>)
internal data class GalleryPage(
    val roomId: Long,
    val photos: List<RoomPhoto>,
    val images: Map<Long, ImageBitmap>,
    val problem: String? = null,
    val encodedImages: Map<Long, String> = emptyMap(),
)
internal data class SchedulePage(val bookings: List<Booking>, val gallery: GalleryPage)

/** Prepare related resources together; only complete pages are published by the model. */
internal class PageLoader(private val api: BookingApi) {
    private val limit = Semaphore(3)

    suspend fun catalog(day: LocalDate = serverNow().date): CatalogPage = coroutineScope {
        val rooms = api.rooms()
        val bookings = rooms.map { room -> async { room.id to preview(room.id, day) } }.awaitAll().toMap()
        CatalogPage(rooms, bookings)
    }

    suspend fun schedule(room: Room, day: LocalDate, previous: GalleryPage?): SchedulePage = coroutineScope {
        val bookings = async { api.schedule(room.id, day) }
        val gallery = async { previous?.takeIf { it.roomId == room.id } ?: gallery(room.id) }
        SchedulePage(bookings.await(), gallery.await())
    }

    suspend fun gallery(id: Long): GalleryPage = try {
        coroutineScope {
            val photos = api.photos(id)
            val images = photos.map { photo -> async {
                photo.id to try {
                    limit.withPermit {
                        val bytes = api.photoBytes(id, photo.id)
                        withContext(Dispatchers.Default) { photoBitmap(bytes) to bytes.encodeBase64() }
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    if (e is ApiFailure && e.sessionExpired) throw e
                    null
                }
            } }.awaitAll()
            GalleryPage(
                id, photos,
                images.mapNotNull { (key, value) -> value?.let { key to it.first } }.toMap(),
                if (images.any { it.second == null }) "Не удалось загрузить часть фотографий." else null,
                images.mapNotNull { (key, value) -> value?.let { key to it.second } }.toMap(),
            )
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: ApiFailure) {
        if (e.sessionExpired) throw e
        GalleryPage(id, emptyList(), emptyMap(), e.userMessage)
    }

    suspend fun reservation(
        draft: ReservationDraft,
        previous: Map<LocalDate, Load<List<Booking>>> = emptyMap(),
    ): Map<LocalDate, Load<List<Booking>>> = coroutineScope {
        val count = maxOf(2, (draft.startDate.daysUntil(draft.endDate) + 1).coerceIn(1, 7))
        (0 until count).map { offset -> async {
            val day = draft.startDate.plusDays(offset)
            day to (previous[day] ?: preview(draft.room.id, day))
        } }.awaitAll().toMap()
    }

    private suspend fun preview(id: Long, day: LocalDate): Load<List<Booking>> = limit.withPermit {
        try {
            Load.Data(api.schedule(id, day))
        } catch (e: CancellationException) {
            throw e
        } catch (e: ApiFailure) {
            if (e.sessionExpired) throw e
            Load.Error(e.userMessage)
        }
    }
}
