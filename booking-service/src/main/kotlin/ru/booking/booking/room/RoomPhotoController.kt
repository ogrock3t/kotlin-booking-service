package ru.booking.booking.room

import org.springframework.http.CacheControl
import org.springframework.http.HttpHeaders
import org.springframework.http.MediaType
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestHeader
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController
import org.springframework.web.multipart.MultipartFile
import ru.booking.booking.user.BookingAccess
import ru.booking.booking.user.requireRole
import ru.booking.contract.users.v1.UserRole
import ru.booking.shared.ValidationException
import java.net.URI
import java.util.concurrent.TimeUnit

data class PhotoResponse(val id: Long, val url: String)

@RestController
@RequestMapping("/api/rooms/{roomId}/photos")
class RoomPhotoController(private val catalog: RoomCatalogClient, private val access: BookingAccess) {
    @GetMapping
    suspend fun list(
        @PathVariable roomId: Long,
    ): List<PhotoResponse> = catalog.photos(roomId).map { response(roomId, it.id) }

    @GetMapping("/{id}")
    suspend fun get(
        @PathVariable roomId: Long,
        @PathVariable id: Long,
    ): ResponseEntity<ByteArray> {
        val photo = catalog.photo(roomId, id)
        return ResponseEntity.ok().contentType(MediaType.parseMediaType(photo.contentType))
            .header("X-Content-Type-Options", "nosniff")
            .cacheControl(CacheControl.maxAge(1, TimeUnit.HOURS)).body(photo.content.toByteArray())
    }

    @PostMapping(consumes = [MediaType.MULTIPART_FORM_DATA_VALUE])
    suspend fun upload(
        @PathVariable roomId: Long,
        @RequestHeader(HttpHeaders.AUTHORIZATION, required = false) authorization: String?,
        @RequestParam("file") file: MultipartFile,
    ): ResponseEntity<PhotoResponse> {
        access.authenticate(authorization).requireRole(UserRole.ADMIN)
        if (file.isEmpty || file.size > 2 * 1024 * 1024) throw ValidationException("Фото должно быть не больше 2 МБ.")
        val photo = catalog.uploadPhoto(roomId, file.bytes)
        val result = response(roomId, photo.id)
        return ResponseEntity.created(URI.create(result.url)).body(result)
    }

    @DeleteMapping("/{id}")
    suspend fun delete(
        @PathVariable roomId: Long,
        @PathVariable id: Long,
        @RequestHeader(HttpHeaders.AUTHORIZATION, required = false) authorization: String?,
    ): ResponseEntity<Void> {
        access.authenticate(authorization).requireRole(UserRole.ADMIN)
        catalog.removePhoto(roomId, id)
        return ResponseEntity.noContent().build()
    }

    private fun response(
        room: Long,
        id: Long,
    ) = PhotoResponse(id, "/api/rooms/$room/photos/$id")
}
