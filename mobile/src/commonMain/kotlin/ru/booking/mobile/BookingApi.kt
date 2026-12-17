package ru.booking.mobile

import io.ktor.client.call.body
import io.ktor.client.request.forms.MultiPartFormDataContent
import io.ktor.client.request.forms.formData
import io.ktor.http.Headers
import io.ktor.http.HttpHeaders
import io.ktor.client.HttpClient
import io.ktor.client.HttpClientConfig
import io.ktor.client.plugins.HttpRequestTimeoutException
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.request.accept
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.parameter
import io.ktor.client.request.request
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpMethod
import io.ktor.http.contentType
import kotlinx.coroutines.CancellationException
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

@Serializable
internal enum class Role { ADMIN, PARTICIPANT }

@Serializable
internal data class Actor(val id: Long, val name: String, val role: Role) {
    val isAdmin get() = role == Role.ADMIN
}

@Serializable
internal data class Room(val id: Long, val name: String, val capacity: Int, val description: String)

@Serializable
internal data class RoomPhoto(val id: Long, val url: String)

@Serializable
internal data class NewRoom(val name: String, val capacity: Int, val description: String)

@Serializable
internal data class Booking(
    val id: Long,
    val title: String,
    val bookedBy: String,
    val startTime: LocalDateTime,
    val endTime: LocalDateTime,
    val userId: Long? = null,
)

@Serializable
internal enum class RequestStatus { PENDING, APPROVED, CANCELLED }

@Serializable
internal data class ReservationRequest(
    val id: Long,
    val roomId: Long,
    val title: String,
    val startTime: LocalDateTime,
    val endTime: LocalDateTime,
    val status: RequestStatus,
    val cancellationReason: String? = null,
    val userId: Long? = null,
)

@Serializable
internal data class RequestPage(val content: List<ReservationRequest>, val page: Int, val hasNext: Boolean)

@Serializable
internal data class ReservationInput(val roomId: Long, val title: String, val startTime: String, val endTime: String)

@Serializable
private data class ErrorBody(val message: String, val conflicts: List<BookingConflict> = emptyList())

@Serializable
private data class BookingConflict(val title: String, val startTime: LocalDateTime, val endTime: LocalDateTime)

@Serializable
private data class CancellationInput(val reason: String?)

@Serializable
private class SignInInput(val login: String, val password: String)

@Serializable
private class SignedIn(val actor: Actor, val token: String)

internal class ApiFailure(
    val userMessage: String,
    val outcomeUnknown: Boolean = false,
    val sessionExpired: Boolean = false,
) : Exception(userMessage)

internal fun HttpClientConfig<*>.configureBookingHttp() {
    followRedirects = false
    install(HttpTimeout) {
        requestTimeoutMillis = 12_000
    }
}

internal class BookingApi(private val http: HttpClient) {
    private val json = Json { ignoreUnknownKeys = true }
    private var baseUrl = ""
    private var token = ""

    suspend fun signIn(address: String, login: String, password: String): Actor {
        val result =
            decode<SignedIn>(
                send(address, null, "/auth/login", HttpMethod.Post, body = json.encodeToString(SignInInput(login, password))),
            )
        baseUrl = address
        token = result.token
        return result.actor
    }

    suspend fun rooms(): List<Room> = decode(call("/rooms"))

    suspend fun createRoom(input: NewRoom): Room = decode(call("/rooms", HttpMethod.Post, true, json.encodeToString(input)))

    suspend fun updateRoom(id: Long, input: NewRoom): Room =
        decode(call("/rooms/$id", HttpMethod.Put, true, json.encodeToString(input)))

    suspend fun deleteRoom(id: Long) { call("/rooms/$id", HttpMethod.Delete, true) }

    suspend fun photos(roomId: Long): List<RoomPhoto> = decode(call("/rooms/$roomId/photos"))

    suspend fun photoBytes(roomId: Long, id: Long): ByteArray = call("/rooms/$roomId/photos/$id").body()

    suspend fun uploadPhoto(roomId: Long, bytes: ByteArray): RoomPhoto = decode(call(
        "/rooms/$roomId/photos", HttpMethod.Post, true,
        MultiPartFormDataContent(formData {
            append("file", bytes, Headers.build {
                append(HttpHeaders.ContentType, "image/jpeg")
                append(HttpHeaders.ContentDisposition, "filename=room.jpg")
            })
        }),
    ))

    suspend fun deletePhoto(roomId: Long, id: Long) { call("/rooms/$roomId/photos/$id", HttpMethod.Delete, true) }

    suspend fun schedule(roomId: Long, date: LocalDate): List<Booking> =
        decode(call("/rooms/$roomId/bookings", query = "date" to date.toString()))

    suspend fun requests(page: Int): RequestPage =
        decode(call("/booking-requests", authenticated = true, query = "page" to page.toString()))

    suspend fun submit(input: ReservationInput, direct: Boolean) {
        call(
            path = if (direct) "/bookings" else "/booking-requests",
            method = HttpMethod.Post,
            authenticated = true,
            body = json.encodeToString(input),
        )
    }

    suspend fun approve(id: Long) {
        call("/booking-requests/$id/approve", HttpMethod.Post, authenticated = true)
    }

    suspend fun cancelRequest(id: Long, reason: String?) {
        call(
            "/booking-requests/$id/cancel",
            HttpMethod.Put,
            authenticated = true,
            body = json.encodeToString(CancellationInput(reason)),
        )
    }

    suspend fun cancel(id: Long) {
        call("/bookings/$id", HttpMethod.Delete, authenticated = true)
    }

    fun signOut() {
        baseUrl = ""
        token = ""
    }

    fun close() = http.close()

    private suspend fun call(
        path: String,
        method: HttpMethod = HttpMethod.Get,
        authenticated: Boolean = false,
        body: Any? = null,
        query: Pair<String, String>? = null,
    ): HttpResponse = send(baseUrl, token.takeIf { authenticated }, path, method, body, query)

    private suspend fun send(
        address: String,
        token: String?,
        path: String,
        verb: HttpMethod = HttpMethod.Get,
        body: Any? = null,
        query: Pair<String, String>? = null,
    ): HttpResponse {
        val signIn = path == "/auth/login"
        val changesData = verb != HttpMethod.Get && !signIn
        try {
            val response = http.request("$address/api$path") {
                method = verb
                accept(ContentType.Application.Json)
                token?.let { bearerAuth(it) }
                query?.let { (name, value) -> parameter(name, value) }
                if (body != null) {
                    if (body is String) contentType(ContentType.Application.Json)
                    setBody(body)
                }
            }
            val expectedStatus = when {
                verb == HttpMethod.Delete -> 204
                changesData && verb == HttpMethod.Post && body != null -> 201
                else -> 200
            }
            if (response.status.value != expectedStatus) {
                if (response.status.value == 401) {
                    if (signIn) throw ApiFailure("Неверный логин или пароль.")
                    throw ApiFailure("Войдите снова. Сессия закончилась.", sessionExpired = token != null)
                }
                val detail = try {
                    json.decodeFromString<ErrorBody>(response.bodyAsText())
                } catch (_: SerializationException) {
                    null
                }
                if (response.status.value == 409 && detail != null && detail.conflicts.isNotEmpty()) {
                    val overlaps = detail.conflicts.joinToString("\n") { conflict ->
                        val interval = intervalLabel(conflict.startTime, conflict.endTime)
                        val time = if (conflict.startTime.date == conflict.endTime.date) {
                            "${conflict.startTime.date.label()}, $interval"
                        } else {
                            interval
                        }
                        "«${conflict.title}» · $time"
                    }
                    throw ApiFailure("Этот интервал пересекается с бронированиями:\n$overlaps")
                }
                throw statusFailure(response.status.value, detail?.message, changesData)
            }
            return response
        } catch (failure: CancellationException) {
            throw failure
        } catch (failure: ApiFailure) {
            throw failure
        } catch (_: HttpRequestTimeoutException) {
            throw ApiFailure("Сервер слишком долго отвечает.", changesData)
        } catch (_: Exception) {
            throw ApiFailure("Связь с сервером прервалась. Проверьте адрес и подключение к сети.", changesData)
        }
    }

    private suspend inline fun <reified T> decode(response: HttpResponse): T =
        try {
            json.decodeFromString<T>(response.bodyAsText())
        } catch (failure: CancellationException) {
            throw failure
        } catch (_: SerializationException) {
            throw ApiFailure("Сервер вернул неожиданный ответ. Проверьте адрес и версию backend.")
        } catch (_: Exception) {
            throw ApiFailure("Связь с сервером прервалась. Повторите загрузку.")
        }

    private fun statusFailure(status: Int, detail: String?, changesData: Boolean): ApiFailure {
        val message = when (status) {
            400 -> if (detail?.contains("past", ignoreCase = true) == true) {
                "Начало уже прошло. Выберите будущее время."
            } else {
                "Сервер отклонил данные. Проверьте дату, время и название."
            }
            403 -> "У этой учётной записи нет доступа к действию."
            404 -> "Запись не найдена. Проверьте адрес сервера или обновите список."
            409 -> when {
                detail?.contains("room", ignoreCase = true) == true && detail.contains("booking", ignoreCase = true) ->
                    "У аудитории есть бронирования. Сначала отмените их, затем удалите аудиторию."
                detail?.contains("booked", ignoreCase = true) == true -> "Этот интервал уже занят. Выберите другое время."
                detail?.contains("inactive", ignoreCase = true) == true -> "Автор заявки деактивирован."
                detail?.contains("cancelled", ignoreCase = true) == true -> "Заявка уже отменена. Обновите список."
                detail?.contains("past", ignoreCase = true) == true -> "Время начала заявки уже прошло."
                else -> "Данные изменились на сервере. Обновите список."
            }
            504 -> "Сервер слишком долго отвечает."
            in 500..599 -> "Сервер временно недоступен. Попробуйте позже."
            else -> "Неожиданный ответ сервера (HTTP $status). Проверьте адрес."
        }
        return ApiFailure(message, changesData && status !in setOf(400, 401, 403, 404, 409, 415))
    }
}
