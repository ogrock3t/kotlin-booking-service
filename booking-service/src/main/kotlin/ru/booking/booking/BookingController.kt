package ru.booking.booking

import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.Parameter
import io.swagger.v3.oas.annotations.media.Content
import io.swagger.v3.oas.annotations.responses.ApiResponse
import io.swagger.v3.oas.annotations.security.SecurityRequirement
import io.swagger.v3.oas.annotations.tags.Tag
import jakarta.validation.Valid
import org.springframework.format.annotation.DateTimeFormat
import org.springframework.http.HttpHeaders
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestHeader
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController
import ru.booking.booking.history.BookingHistoryPage
import ru.booking.booking.user.BookingAccess
import ru.booking.booking.user.USER_API_KEY_SCHEME
import ru.booking.booking.user.requireRole
import ru.booking.contract.users.v1.UserRole
import java.net.URI
import java.time.LocalDate

@RestController
@RequestMapping("/api")
@Tag(name = "Бронирования")
class BookingController(
    private val service: BookingService,
    private val access: BookingAccess,
) {
    @GetMapping("/bookings/history")
    @Operation(summary = "История бронирований", description = "Нумерация страниц начинается с 0.")
    suspend fun history(
        @RequestParam(defaultValue = "0") page: Int,
    ): BookingHistoryPage = service.findHistory(page)

    @GetMapping("/bookings/{id}")
    @Operation(summary = "Получить действующую бронь по ID")
    suspend fun findById(
        @PathVariable id: Long,
    ): Booking = service.findById(id)

    @GetMapping("/rooms/{id}/bookings")
    @Operation(summary = "Посмотреть расписание помещения на дату")
    suspend fun findByRoomAndDate(
        @PathVariable id: Long,
        @RequestParam
        @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
        @Parameter(example = "2030-01-02")
        date: LocalDate,
    ): List<Booking> = service.findByRoomAndDate(id, date)

    @PostMapping("/bookings")
    @Operation(summary = "Забронировать аудиторию на своё имя", security = [SecurityRequirement(name = USER_API_KEY_SCHEME)])
    @ApiResponse(responseCode = "201", description = "Бронь создана", useReturnTypeSchema = true)
    suspend fun create(
        @RequestHeader(name = HttpHeaders.AUTHORIZATION, required = false) @Parameter(hidden = true) authorization: String?,
        @Valid @RequestBody request: BookingRequest,
    ): ResponseEntity<Booking> {
        val actor = access.authenticate(authorization).also { it.requireRole(UserRole.ADMIN) }
        val booking = service.create(request.toInput(actor))
        return ResponseEntity.created(URI.create("/api/bookings/${booking.id}")).body(booking)
    }

    @DeleteMapping("/bookings/{id}")
    @Operation(summary = "Отменить бронь", security = [SecurityRequirement(name = USER_API_KEY_SCHEME)])
    @ApiResponse(responseCode = "204", description = "Бронь отменена", content = [Content()])
    suspend fun cancel(
        @RequestHeader(name = HttpHeaders.AUTHORIZATION, required = false) @Parameter(hidden = true) authorization: String?,
        @PathVariable id: Long,
    ): ResponseEntity<Void> {
        service.cancel(id, access.authenticate(authorization))
        return ResponseEntity.noContent().build()
    }
}
