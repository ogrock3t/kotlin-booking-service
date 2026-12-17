package ru.booking.booking.room

import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.media.Content
import io.swagger.v3.oas.annotations.responses.ApiResponse
import io.swagger.v3.oas.annotations.tags.Tag
import jakarta.validation.Valid
import org.springframework.http.HttpHeaders
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestHeader
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController
import ru.booking.booking.user.BookingAccess
import ru.booking.booking.user.requireRole
import ru.booking.contract.users.v1.UserRole
import ru.booking.room.Room
import java.net.URI

@RestController
@RequestMapping("/api/rooms")
@Tag(name = "Помещения")
class RoomController(
    private val service: RoomService,
    private val access: BookingAccess,
) {
    @GetMapping
    @Operation(summary = "Получить список помещений")
    suspend fun findAll(): List<Room> = service.findAll()

    @GetMapping("/{id}")
    @Operation(summary = "Получить помещение по ID")
    suspend fun findById(
        @PathVariable id: Long,
    ): Room = service.findById(id)

    @PostMapping
    @Operation(summary = "Создать помещение")
    @ApiResponse(responseCode = "201", description = "Помещение создано", useReturnTypeSchema = true)
    suspend fun create(
        @RequestHeader(HttpHeaders.AUTHORIZATION, required = false) authorization: String?,
        @Valid @RequestBody request: RoomRequest,
    ): ResponseEntity<Room> {
        access.authenticate(authorization).requireRole(UserRole.ADMIN)
        val room = service.create(request.toInput())
        return ResponseEntity.created(URI.create("/api/rooms/${room.id}")).body(room)
    }

    @PutMapping("/{id}")
    @Operation(summary = "Изменить помещение")
    suspend fun update(
        @RequestHeader(HttpHeaders.AUTHORIZATION, required = false) authorization: String?,
        @PathVariable id: Long,
        @Valid @RequestBody request: RoomRequest,
    ): Room {
        access.authenticate(authorization).requireRole(UserRole.ADMIN)
        return service.update(id, request.toInput())
    }

    @DeleteMapping("/{id}")
    @Operation(summary = "Удалить помещение без бронирований")
    @ApiResponse(responseCode = "204", description = "Помещение удалено", content = [Content()])
    suspend fun delete(
        @RequestHeader(HttpHeaders.AUTHORIZATION, required = false) authorization: String?,
        @PathVariable id: Long,
    ): ResponseEntity<Void> {
        access.authenticate(authorization).requireRole(UserRole.ADMIN)
        service.delete(id)
        return ResponseEntity.noContent().build()
    }
}
