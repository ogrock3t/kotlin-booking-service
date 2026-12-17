package ru.booking.mobile

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

internal fun RequestStatus.label(): String = when (this) {
    RequestStatus.PENDING -> "На рассмотрении"
    RequestStatus.APPROVED -> "Одобрена"
    RequestStatus.CANCELLED -> "Отменена"
}

@Serializable
private data class RequestPresentation(
    val id: Long, val title: String, val room: String, val start: String, val end: String,
    val status: String, val statusLabel: String, val reason: String?, val canCancel: Boolean, val canApprove: Boolean,
)

internal fun BookingViewModel.present(request: ReservationRequest): String = Json.encodeToString(RequestPresentation(
    request.id, request.title, roomName(request.roomId),
    "${request.startTime.date.label()} · ${clock(request.startTime.hour * 60 + request.startTime.minute)}",
    "${request.endTime.date.label()} · ${clock(request.endTime.hour * 60 + request.endTime.minute)}",
    request.status.name, request.status.label(), request.cancellationReason, canCancelRequest(request),
    actor?.isAdmin == true && request.status == RequestStatus.PENDING,
))
