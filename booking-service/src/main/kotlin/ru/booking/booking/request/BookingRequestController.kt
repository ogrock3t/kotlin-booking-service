package ru.booking.booking.request

import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.Parameter
import io.swagger.v3.oas.annotations.responses.ApiResponse
import io.swagger.v3.oas.annotations.security.SecurityRequirement
import io.swagger.v3.oas.annotations.tags.Tag
import jakarta.validation.Valid
import org.springframework.http.HttpHeaders
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestHeader
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController
import ru.booking.booking.BookingRequest
import ru.booking.booking.user.BookingAccess
import ru.booking.booking.user.USER_API_KEY_SCHEME
import java.net.URI

data class CancelBookingRequest(val reason: String? = null)

@RestController
@RequestMapping("/api/booking-requests")
@Tag(name = "Заявки на бронирование")
@SecurityRequirement(name = USER_API_KEY_SCHEME)
class BookingRequestController(private val service: BookingRequestService, private val access: BookingAccess) {
    @PostMapping
    @Operation(summary = "Подать заявку на бронирование")
    @ApiResponse(responseCode = "201", description = "Заявка подана", useReturnTypeSchema = true)
    suspend fun create(
        @RequestHeader(name = HttpHeaders.AUTHORIZATION, required = false) @Parameter(hidden = true) authorization: String?,
        @Valid @RequestBody request: BookingRequest,
    ): ResponseEntity<BookingApprovalRequest> {
        val actor = access.authenticate(authorization)
        val created = service.create(actor, request.toInput(actor))
        return ResponseEntity.created(URI.create("/api/booking-requests/${created.id}")).body(created)
    }

    @GetMapping
    @Operation(summary = "Посмотреть заявки")
    suspend fun list(
        @RequestHeader(name = HttpHeaders.AUTHORIZATION, required = false) @Parameter(hidden = true) authorization: String?,
        @RequestParam(defaultValue = "0") page: Int,
    ): BookingRequestPage = service.list(access.authenticate(authorization), page)

    @GetMapping("/{id}")
    @Operation(summary = "Получить заявку по ID")
    suspend fun findById(
        @RequestHeader(name = HttpHeaders.AUTHORIZATION, required = false) @Parameter(hidden = true) authorization: String?,
        @PathVariable id: Long,
    ): BookingApprovalRequest = service.findById(access.authenticate(authorization), id)

    @PostMapping("/{id}/approve")
    @Operation(summary = "Одобрить заявку и создать бронь")
    suspend fun approve(
        @RequestHeader(name = HttpHeaders.AUTHORIZATION, required = false) @Parameter(hidden = true) authorization: String?,
        @PathVariable id: Long,
    ): BookingApprovalRequest = service.approve(access.authenticate(authorization), id)

    @PutMapping("/{id}/cancel")
    @Operation(summary = "Отменить заявку и связанную бронь")
    suspend fun cancel(
        @RequestHeader(name = HttpHeaders.AUTHORIZATION, required = false) @Parameter(hidden = true) authorization: String?,
        @PathVariable id: Long,
        @RequestBody(required = false) request: CancelBookingRequest?,
    ): BookingApprovalRequest = service.cancel(access.authenticate(authorization), id, request?.reason)
}
