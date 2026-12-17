package ru.booking

import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import com.fasterxml.jackson.databind.node.ObjectNode
import io.grpc.netty.shaded.io.grpc.netty.GrpcSslContexts
import io.grpc.netty.shaded.io.grpc.netty.NettyServerBuilder
import io.grpc.netty.shaded.io.netty.handler.ssl.ClientAuth
import kotlinx.coroutines.delay
import org.awaitility.Awaitility.await
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.autoconfigure.r2dbc.R2dbcAutoConfiguration
import org.springframework.boot.builder.SpringApplicationBuilder
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.web.client.TestRestTemplate
import org.springframework.context.ConfigurableApplicationContext
import org.springframework.context.annotation.Import
import org.springframework.http.HttpEntity
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpMethod
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.http.ResponseEntity
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.test.annotation.DirtiesContext
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import org.springframework.transaction.support.TransactionTemplate
import org.testcontainers.DockerClientFactory
import org.testcontainers.containers.PostgreSQLContainer
import org.testcontainers.junit.jupiter.Container
import org.testcontainers.junit.jupiter.Testcontainers
import org.testcontainers.kafka.KafkaContainer
import ru.booking.booking.BookingInput
import ru.booking.booking.BookingRequest
import ru.booking.booking.BookingTransactions
import ru.booking.booking.request.BookingRequestTransactions
import ru.booking.contract.users.v1.Actor
import ru.booking.contract.users.v1.ResolveActorRequest
import ru.booking.contract.users.v1.UserCatalogGrpcKt.UserCatalogCoroutineImplBase
import ru.booking.room.RoomApplication
import ru.booking.room.RoomGrpcServer
import ru.booking.user.UserApplication
import ru.booking.user.UserGrpcServer
import java.nio.file.Files
import java.nio.file.Path
import java.time.Duration
import java.time.LocalDateTime
import java.util.UUID
import java.util.concurrent.Callable
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Testcontainers
@Tag("integration")
@DirtiesContext
@Import(FixedClockConfig::class)
class BookingApiIntegrationTest
    @Autowired
    constructor(
        private val http: TestRestTemplate,
        private val json: ObjectMapper,
        private val jdbc: JdbcTemplate,
        private val transactions: BookingTransactions,
        private val requestTransactions: BookingRequestTransactions,
        private val transactionTemplate: TransactionTemplate,
    ) {
        @BeforeEach
        fun cleanBookings() {
            jdbc.execute("TRUNCATE bookings, booking_requests, room_deletions")
        }

        @Test
        fun `admin creates room and manages photos while participant can only view`() {
            val participant = createParticipant()
            val roomBody = """{"name":"Photo room","capacity":17,"description":"Проектор и доска"}"""
            assertEquals(HttpStatus.UNAUTHORIZED, request(HttpMethod.POST, "/api/rooms", roomBody, null).statusCode)
            assertEquals(HttpStatus.FORBIDDEN, request(HttpMethod.POST, "/api/rooms", roomBody, participant.key).statusCode)
            val created = request(HttpMethod.POST, "/api/rooms", roomBody)
            assertEquals(HttpStatus.CREATED, created.statusCode)
            val room = body(created)["id"].asLong()
            assertEquals(HttpStatus.UNAUTHORIZED, request(HttpMethod.PUT, "/api/rooms/$room", roomBody, null).statusCode)
            assertEquals(HttpStatus.FORBIDDEN, request(HttpMethod.PUT, "/api/rooms/$room", roomBody, participant.key).statusCode)
            assertEquals(HttpStatus.UNAUTHORIZED, request(HttpMethod.DELETE, "/api/rooms/$room", apiKey = null).statusCode)
            assertEquals(HttpStatus.FORBIDDEN, delete("/api/rooms/$room", participant.key).statusCode)
            val editedBody = """{"name":"Updated room","capacity":24,"description":"Экран"}"""
            assertEquals(HttpStatus.OK, request(HttpMethod.PUT, "/api/rooms/$room", editedBody).statusCode)
            assertEquals("Updated room", body(get("/api/rooms/$room"))["name"].asText())
            assertEquals(24, body(get("/api/rooms/$room"))["capacity"].asInt())
            val output = java.io.ByteArrayOutputStream()
            javax.imageio.ImageIO.write(java.awt.image.BufferedImage(16, 12, java.awt.image.BufferedImage.TYPE_INT_RGB), "png", output)
            val bytes = output.toByteArray()

            fun upload(
                data: ByteArray,
                key: String? = ADMIN_KEY,
            ): ResponseEntity<String> {
                val resource =
                    object : org.springframework.core.io.ByteArrayResource(data) {
                        override fun getFilename() = "room.png"
                    }
                val parts = org.springframework.util.LinkedMultiValueMap<String, Any>()
                parts.add("file", resource)
                val headers =
                    HttpHeaders().apply {
                        contentType = MediaType.MULTIPART_FORM_DATA
                        key?.let { setBearerAuth(it) }
                    }
                return http.postForEntity("/api/rooms/$room/photos", HttpEntity(parts, headers), String::class.java)
            }
            assertEquals(HttpStatus.UNAUTHORIZED, upload(bytes, null).statusCode)
            assertEquals(HttpStatus.FORBIDDEN, upload(bytes, participant.key).statusCode)
            assertEquals(HttpStatus.PAYLOAD_TOO_LARGE, upload(ByteArray(2 * 1024 * 1024 + 1)).statusCode)
            assertEquals(HttpStatus.BAD_REQUEST, upload("not an image".toByteArray()).statusCode)
            val uploaded = upload(bytes)
            assertEquals(HttpStatus.CREATED, uploaded.statusCode, uploaded.body)
            val url = body(uploaded)["url"].asText()
            assertEquals(1, body(get("/api/rooms/$room/photos")).size())
            val downloaded = http.getForEntity(url, ByteArray::class.java)
            assertEquals(HttpStatus.OK, downloaded.statusCode)
            org.junit.jupiter.api.Assertions.assertArrayEquals(bytes, downloaded.body)
            assertEquals(MediaType.IMAGE_PNG, downloaded.headers.contentType)
            assertEquals(HttpStatus.FORBIDDEN, delete(url, participant.key).statusCode)
            repeat(4) { assertEquals(HttpStatus.CREATED, upload(bytes).statusCode) }
            assertEquals(HttpStatus.BAD_REQUEST, upload(bytes).statusCode)
            assertEquals(HttpStatus.NO_CONTENT, delete(url).statusCode)
            assertEquals(HttpStatus.NOT_FOUND, get(url).statusCode)
            assertEquals(HttpStatus.NO_CONTENT, delete("/api/rooms/$room").statusCode)
            assertEquals(HttpStatus.NOT_FOUND, get("/api/rooms/$room/photos").statusCode)
        }

        @Test
        fun `Swagger UI documents the public REST operations`() {
            val swagger = get("/swagger-ui/index.html")
            assertEquals(HttpStatus.OK, swagger.statusCode)
            assertTrue(swagger.body.orEmpty().contains("Swagger UI"))

            val response = get("/v3/api-docs")
            assertEquals(HttpStatus.OK, response.statusCode)
            val document = body(response)
            val paths = document["paths"]
            val operations =
                mapOf(
                    "/api/rooms" to setOf("get", "post"),
                    "/api/rooms/{id}" to setOf("get", "put", "delete"),
                    "/api/rooms/{roomId}/photos" to setOf("get", "post"),
                    "/api/rooms/{roomId}/photos/{id}" to setOf("get", "delete"),
                    "/api/rooms/{id}/bookings" to setOf("get"),
                    "/api/bookings" to setOf("post"),
                    "/api/bookings/{id}" to setOf("get", "delete"),
                    "/api/bookings/history" to setOf("get"),
                    "/api/users" to setOf("get", "post"),
                    "/api/users/{id}" to setOf("get", "put", "delete"),
                    "/api/users/me" to setOf("get"),
                    "/api/users/{id}/password" to setOf("put"),
                    "/api/auth/login" to setOf("post"),
                    "/api/users/{id}/api-key/rotate" to setOf("post"),
                    "/api/booking-requests" to setOf("get", "post"),
                    "/api/booking-requests/{id}" to setOf("get"),
                    "/api/booking-requests/{id}/approve" to setOf("post"),
                    "/api/booking-requests/{id}/cancel" to setOf("put"),
                )
            assertEquals(operations.keys, paths.fieldNames().asSequence().toSet())
            operations.forEach { (path, methods) ->
                assertEquals(methods, paths[path].fieldNames().asSequence().toSet(), path)
            }

            val createBooking = paths["/api/bookings"]["post"]
            assertTrue(createBooking["responses"].has("201"))
            assertTrue(createBooking["security"][0].has("bookingApiKey"))
            assertTrue(createBooking["requestBody"]["content"].has("application/json"))
            val bookingProperties = document["components"]["schemas"]["BookingRequest"]["properties"]
            assertEquals("2030-01-02T10:00:00", bookingProperties["startTime"]["example"].asText())
        }

        @Test
        fun `room and booking lifecycle reaches the Kafka history`() {
            val roomId = createRoom()
            val rooms = get("/api/rooms")
            assertEquals(HttpStatus.OK, rooms.statusCode)
            assertTrue(body(rooms).any { it["id"].asLong() == roomId })

            val update =
                request(
                    HttpMethod.PUT,
                    "/api/rooms/$roomId",
                    """{"name":"102","capacity":15,"description":"Доска"}""",
                )
            assertEquals(HttpStatus.OK, update.statusCode)
            val updated = body(get("/api/rooms/$roomId"))
            assertEquals("102", updated["name"].asText())
            assertEquals(15, updated["capacity"].asInt())
            assertEquals("Доска", updated["description"].asText())

            val created = createBooking(input(roomId))
            assertEquals(HttpStatus.CREATED, created.statusCode)
            val bookingId = body(created)["id"].asLong()
            assertEquals("/api/bookings/$bookingId", created.headers.location?.path)
            assertEquals(1, bookingCount())
            assertEquals(roomId, body(get("/api/bookings/$bookingId"))["roomId"].asLong())
            assertEquals(1, body(get("/api/rooms/$roomId/bookings?date=2030-01-02")).size())
            awaitHistory(bookingId, "CONFIRMED")

            assertEquals(HttpStatus.CONFLICT, delete("/api/rooms/$roomId").statusCode)
            assertEquals(HttpStatus.NO_CONTENT, delete("/api/bookings/$bookingId").statusCode)
            assertEquals(HttpStatus.NOT_FOUND, delete("/api/bookings/$bookingId").statusCode)
            assertEquals(HttpStatus.NOT_FOUND, get("/api/bookings/$bookingId").statusCode)
            assertEquals(0, bookingCount())
            val history = awaitHistory(bookingId, "CANCELLED")
            assertEquals(roomId, history["booking"]["roomId"].asLong())
            assertEquals(HttpStatus.NO_CONTENT, delete("/api/rooms/$roomId").statusCode)
            assertEquals(HttpStatus.NOT_FOUND, get("/api/rooms/$roomId").statusCode)
        }

        @Test
        fun `history returns ten most recent bookings at a time`() {
            val roomId = createRoom()
            val original = input(roomId)
            val ids =
                (0L..11L).map { index ->
                    val result =
                        createBooking(
                            original.copy(startTime = original.startTime.plusHours(index), endTime = original.endTime.plusHours(index)),
                        )
                    assertEquals(HttpStatus.CREATED, result.statusCode)
                    body(result)["id"].asLong()
                }.reversed()

            await().atMost(Duration.ofSeconds(15)).untilAsserted {
                val firstPage = body(get("/api/bookings/history"))
                val nextPage = body(get("/api/bookings/history?page=1"))
                assertEquals(0, firstPage["page"].asInt())
                assertEquals(10, firstPage["size"].asInt())
                assertTrue(firstPage["hasNext"].asBoolean())
                assertEquals(ids.take(10), firstPage["content"].map { it["booking"]["id"].asLong() })
                assertEquals(ids.drop(10), nextPage["content"].take(2).map { it["booking"]["id"].asLong() })
            }
            assertEquals(0, body(get("/api/bookings/history?page=1000"))["content"].size())
            assertEquals(HttpStatus.BAD_REQUEST, get("/api/bookings/history?page=-1").statusCode)
        }

        @Test
        fun `rejects overlapping bookings but allows adjacent bookings and other rooms`() {
            val original = input(createRoom())
            assertEquals(HttpStatus.CREATED, createBooking(original).statusCode)
            val overlaps =
                listOf(
                    original,
                    original.copy(startTime = original.startTime.plusMinutes(10), endTime = original.endTime.minusMinutes(10)),
                    original.copy(startTime = original.startTime.minusHours(1), endTime = original.endTime.plusHours(1)),
                    original.copy(startTime = original.startTime.minusMinutes(30), endTime = original.startTime.plusMinutes(30)),
                    original.copy(startTime = original.endTime.minusMinutes(30), endTime = original.endTime.plusMinutes(30)),
                )
            overlaps.forEach { assertEquals(HttpStatus.CONFLICT, createBooking(it).statusCode) }

            val after = original.copy(startTime = original.endTime, endTime = original.endTime.plusHours(1))
            val before = original.copy(startTime = original.startTime.minusHours(1), endTime = original.startTime)
            assertEquals(HttpStatus.CREATED, createBooking(after).statusCode)
            assertEquals(HttpStatus.CREATED, createBooking(before).statusCode)
            assertEquals(HttpStatus.CREATED, createBooking(original.copy(roomId = createRoom())).statusCode)
        }

        @Test
        fun `schedule includes overnight bookings and excludes the midnight boundary`() {
            val room = createRoom()
            val overnight =
                input(room).copy(
                    startTime = LocalDateTime.parse("2030-01-02T23:00:00"),
                    endTime = LocalDateTime.parse("2030-01-03T01:00:00"),
                )
            val earlier = overnight.copy(startTime = overnight.startTime.minusHours(1), endTime = overnight.startTime)
            assertEquals(HttpStatus.CREATED, createBooking(overnight).statusCode)
            assertEquals(HttpStatus.CREATED, createBooking(earlier).statusCode)
            assertEquals(1, body(get("/api/rooms/$room/bookings?date=2030-01-03")).size())
            assertEquals(0, body(get("/api/rooms/$room/bookings?date=2030-01-04")).size())
        }

        @Test
        fun `returns 400 for invalid requests and 404 for missing resources`() {
            val roomId = createRoom()
            val valid = input(roomId)
            listOf(
                valid.copy(endTime = valid.startTime),
                valid.copy(startTime = valid.startTime.minusYears(1), endTime = valid.endTime.minusYears(1)),
                valid.copy(title = " "),
                valid.copy(roomId = -1),
                valid.copy(startTime = valid.startTime.plusNanos(1)),
            ).forEach { assertEquals(HttpStatus.BAD_REQUEST, createBooking(it).statusCode) }

            for (invalid in listOf("{}", "{", """{"roomId":null}""", """{"startTime":"bad-date"}""")) {
                val result = request(HttpMethod.POST, "/api/bookings", invalid)
                assertEquals(HttpStatus.BAD_REQUEST, result.statusCode)
                assertTrue(body(result)["message"].asText().isNotBlank())
            }
            for (path in listOf("/api/rooms/$roomId/bookings", "/api/rooms/$roomId/bookings?date=wrong", "/api/rooms/wrong")) {
                assertEquals(HttpStatus.BAD_REQUEST, get(path).statusCode)
            }
            val missingId = Long.MAX_VALUE
            assertEquals(HttpStatus.NOT_FOUND, createBooking(valid.copy(roomId = missingId)).statusCode)
            assertEquals(HttpStatus.NOT_FOUND, get("/api/rooms/$missingId/bookings?date=2030-01-02").statusCode)
            assertEquals(
                HttpStatus.NOT_FOUND,
                request(HttpMethod.PUT, "/api/rooms/$missingId", """{"name":"101","capacity":10}""").statusCode,
            )
            assertEquals(HttpStatus.NOT_FOUND, delete("/api/rooms/$missingId").statusCode)
            assertEquals(0, bookingCount())
        }

        @Test
        fun `two concurrent requests for the same room and time create only one booking`() {
            val booking = input(createRoom())
            val statuses = race({ createBooking(booking).statusCode.value() }, { createBooking(booking).statusCode.value() })
            assertEquals(listOf(201, 409), statuses.sorted())
            assertEquals(1, bookingCount())
        }

        @Test
        fun `deleting a room concurrently with booking never leaves an orphan`() {
            val room = createRoom()
            val statuses =
                race(
                    { createBooking(input(room)).statusCode.value() },
                    { delete("/api/rooms/$room").statusCode.value() },
                )
            assertTrue(statuses == listOf(201, 409) || statuses == listOf(404, 204), "Statuses: $statuses")
            if (bookingCount() == 1) {
                assertEquals(HttpStatus.OK, get("/api/rooms/$room").statusCode)
            } else {
                assertEquals(HttpStatus.NOT_FOUND, get("/api/rooms/$room").statusCode)
            }
        }

        @Test
        fun `room service outage returns 503 and pending deletion resumes after recovery`() {
            val roomId = createRoom()
            val roomToDelete = createRoom()
            roomContext.stop()
            try {
                val response = createBooking(input(roomId))
                assertEquals(HttpStatus.SERVICE_UNAVAILABLE, response.statusCode)
                assertEquals("Room service is unavailable", body(response)["message"].asText())
                assertEquals(0, bookingCount())

                // Simulate an interruption after the deletion marker commits but before the gRPC call succeeds.
                transactions.beginRoomDeletion(roomToDelete)
            } finally {
                roomContext.start()
            }

            await().atMost(Duration.ofSeconds(15)).untilAsserted {
                assertEquals(HttpStatus.NOT_FOUND, get("/api/rooms/$roomToDelete").statusCode)
                assertEquals(
                    true,
                    jdbc.queryForObject("SELECT completed FROM room_deletions WHERE room_id = ?", Boolean::class.java, roomToDelete),
                )
            }
            assertEquals(HttpStatus.CREATED, createBooking(input(roomId)).statusCode)
        }

        @Test
        fun `rollback discards both the booking and its outbox event`() {
            val roomId = createRoom()
            val bookingId =
                transactionTemplate.execute { status ->
                    val booking = transactions.create(input(roomId))
                    assertEquals(1, pendingEvents(booking.id))
                    status.setRollbackOnly()
                    booking.id
                }

            assertEquals(0, bookingCount())
            assertEquals(0, pendingEvents(requireNotNull(bookingId)))
        }

        @Test
        fun `bookings remain durable while Kafka is unavailable and history catches up`() {
            val roomId = createRoom()
            val original = input(roomId)
            val docker = DockerClientFactory.instance().client()
            docker.pauseContainerCmd(kafka.containerId).exec()
            val bookingIds =
                try {
                    (0L..2L).map { offset ->
                        val input =
                            original.copy(
                                startTime = original.startTime.plusHours(offset),
                                endTime = original.endTime.plusHours(offset),
                            )
                        val response = createBooking(input)
                        assertEquals(HttpStatus.CREATED, response.statusCode)
                        body(response)["id"].asLong().also { assertEquals(1, pendingEvents(it)) }
                    }.also { assertEquals(it.size, bookingCount()) }
                } finally {
                    docker.unpauseContainerCmd(kafka.containerId).exec()
                }

            bookingIds.forEach { awaitHistory(it, "CONFIRMED") }
            await().atMost(Duration.ofSeconds(10)).untilAsserted {
                bookingIds.forEach { assertEquals(0, pendingEvents(it)) }
            }
        }

        @Test
        fun `participants request approval and admins approve exactly once`() {
            val participant = createParticipant()
            val other = createParticipant()
            val slot = input(createRoom())
            assertEquals(HttpStatus.UNAUTHORIZED, get("/api/users/me").statusCode)
            val current = body(get("/api/users/me", participant.key))
            assertEquals(participant.id, current["id"].asLong())
            assertEquals("Участник", current["name"].asText())
            assertEquals("PARTICIPANT", current["role"].asText())
            assertEquals("ADMIN", body(get("/api/users/me", ADMIN_KEY))["role"].asText())
            assertEquals(HttpStatus.UNAUTHORIZED, postRequest(slot, null).statusCode)
            assertEquals(HttpStatus.UNAUTHORIZED, postRequest(slot, "invalid-api-key-0000000000000000000").statusCode)
            assertEquals(
                HttpStatus.FORBIDDEN,
                request(HttpMethod.POST, "/api/bookings", bookingBody(slot), participant.key).statusCode,
            )
            assertEquals(HttpStatus.FORBIDDEN, postRequest(slot, ADMIN_KEY).statusCode)
            val created = postRequest(slot, participant.key)
            assertEquals(HttpStatus.CREATED, created.statusCode, created.body)
            val requestId = body(created)["id"].asLong()
            val path = "/api/booking-requests/$requestId"
            assertEquals(path, created.headers.location?.path)
            assertEquals("PENDING", body(created)["status"].asText())
            assertEquals(participant.id, body(created)["userId"].asLong())
            assertEquals(0, bookingCount())
            assertEquals(0, body(get("/api/rooms/${slot.roomId}/bookings?date=2030-01-02")).size())
            assertEquals(HttpStatus.FORBIDDEN, get(path, other.key).statusCode)
            assertEquals(HttpStatus.FORBIDDEN, approve(requestId, participant.key).statusCode)
            assertEquals(listOf(requestId), body(get("/api/booking-requests", participant.key))["content"].map { it["id"].asLong() })
            assertEquals(0, body(get("/api/booking-requests", other.key))["content"].size())
            assertEquals(1, body(get("/api/booking-requests", ADMIN_KEY))["content"].size())

            val statuses = race({ approve(requestId).statusCode.value() }, { approve(requestId).statusCode.value() })
            assertEquals(listOf(200, 200), statuses)
            val approved = body(get(path, participant.key))
            assertEquals("APPROVED", approved["status"].asText())
            val bookingId = approved["bookingId"].asLong()
            assertEquals(bookingId, body(approve(requestId))["bookingId"].asLong())
            assertEquals(1, bookingCount())
            val booking = body(get("/api/bookings/$bookingId"))
            assertEquals(participant.id, booking["userId"].asLong())
            assertEquals("Участник", booking["bookedBy"].asText())
            assertEquals(participant.id, awaitHistory(bookingId, "CONFIRMED")["booking"]["userId"].asLong())

            assertEquals(HttpStatus.FORBIDDEN, delete("/api/bookings/$bookingId", other.key).statusCode)
            assertEquals(HttpStatus.NO_CONTENT, delete("/api/bookings/$bookingId", participant.key).statusCode)
            assertEquals(HttpStatus.CONFLICT, approve(requestId).statusCode)
            assertEquals("CANCELLED", body(get(path, participant.key))["status"].asText())
            awaitHistory(bookingId, "CANCELLED")
        }

        @Test
        fun `admin cancellation keeps an optional reason and releases an approved slot`() {
            val participant = createParticipant()
            val slot = input(createRoom())
            val pendingId = body(postRequest(slot, participant.key))["id"].asLong()
            val pending = "/api/booking-requests/$pendingId/cancel"
            assertEquals(HttpStatus.FORBIDDEN, request(HttpMethod.PUT, pending, apiKey = createParticipant().key).statusCode)
            assertEquals("CANCELLED", body(request(HttpMethod.PUT, pending))["status"].asText())

            val approvedId = body(postRequest(slot, participant.key))["id"].asLong()
            val bookingId = body(approve(approvedId))["bookingId"].asLong()
            val conflict = postRequest(slot, participant.key)
            assertEquals(HttpStatus.CONFLICT, conflict.statusCode)
            assertEquals(1, body(conflict)["conflicts"].size())

            val cancelPath = "/api/booking-requests/$approvedId/cancel"
            val cancelled = body(request(HttpMethod.PUT, cancelPath, """{"reason":"Перенос встречи"}"""))
            assertEquals("CANCELLED", cancelled["status"].asText())
            assertEquals("Перенос встречи", cancelled["cancellationReason"].asText())
            assertEquals(cancelled, body(request(HttpMethod.PUT, cancelPath)))
            assertEquals(HttpStatus.NOT_FOUND, get("/api/bookings/$bookingId").statusCode)
            assertEquals(HttpStatus.CREATED, createBooking(slot).statusCode)
        }

        @Test
        fun `participant can cancel own pending and approved requests but cannot cancel another user request`() {
            val participant = createParticipant()
            val other = createParticipant()
            val slot = input(createRoom())
            val pendingId = body(postRequest(slot, participant.key))["id"].asLong()
            val pending = "/api/booking-requests/$pendingId/cancel"
            assertEquals(HttpStatus.FORBIDDEN, request(HttpMethod.PUT, pending, apiKey = other.key).statusCode)
            assertEquals("CANCELLED", body(request(HttpMethod.PUT, pending, apiKey = participant.key))["status"].asText())
            assertEquals(HttpStatus.FORBIDDEN, request(HttpMethod.PUT, pending, apiKey = other.key).statusCode)
            assertEquals(HttpStatus.OK, request(HttpMethod.PUT, pending, apiKey = participant.key).statusCode)
            val approvedId = body(postRequest(slot, participant.key))["id"].asLong()
            val bookingId = body(approve(approvedId))["bookingId"].asLong()
            val path = "/api/booking-requests/$approvedId/cancel"
            assertEquals(HttpStatus.FORBIDDEN, request(HttpMethod.PUT, path, apiKey = other.key).statusCode)
            assertEquals("CANCELLED", body(request(HttpMethod.PUT, path, apiKey = participant.key))["status"].asText())
            assertEquals(HttpStatus.NOT_FOUND, get("/api/bookings/$bookingId").statusCode)
            assertEquals(HttpStatus.CREATED, createBooking(slot).statusCode)
        }

        @Test
        fun `direct bookings and approvals contend for the same slot and inactive users cannot be approved`() {
            val participant = createParticipant()
            val slot = input(createRoom())
            val requestId = body(postRequest(slot, participant.key))["id"].asLong()
            val statuses = race({ createBooking(slot).statusCode.value() }, { approve(requestId).statusCode.value() })
            assertTrue(statuses == listOf(201, 409) || statuses == listOf(409, 200), "Statuses: $statuses")
            assertEquals(1, bookingCount())

            val anotherRequest = body(postRequest(input(createRoom()), participant.key))["id"].asLong()
            assertEquals(HttpStatus.NO_CONTENT, delete("/api/users/${participant.id}").statusCode)
            assertEquals(HttpStatus.NO_CONTENT, delete("/api/users/${participant.id}").statusCode)
            assertEquals(HttpStatus.CONFLICT, approve(anotherRequest).statusCode)
            assertEquals("PENDING", body(get("/api/booking-requests/$anotherRequest", ADMIN_KEY))["status"].asText())
            assertEquals(HttpStatus.UNAUTHORIZED, get("/api/booking-requests", participant.key).statusCode)
        }

        @Test
        fun `rolling back approval leaves the request pending and discards the booking and outbox event`() {
            val participant = createParticipant()
            val requestId = body(postRequest(input(createRoom()), participant.key))["id"].asLong()
            val bookingId =
                transactionTemplate.execute { status ->
                    val approved = requestTransactions.approve(requestId, "Участник", 1)
                    val bookingId = requireNotNull(approved.bookingId)
                    assertEquals(1, pendingEvents(bookingId))
                    status.setRollbackOnly()
                    bookingId
                }

            assertEquals(0, bookingCount())
            assertEquals(0, pendingEvents(requireNotNull(bookingId)))
            assertEquals("PENDING", body(get("/api/booking-requests/$requestId", ADMIN_KEY))["status"].asText())
        }

        @Test
        fun `profile API issues a key once and enforces normalized email uniqueness`() {
            val email = "profile-${UUID.randomUUID()}@example.com"
            val created = request(HttpMethod.POST, "/api/users", """{"name":" Участник ","email":" ${email.uppercase()} "}""")
            assertEquals(HttpStatus.CREATED, created.statusCode, created.body)
            assertEquals("no-store", created.headers.cacheControl)
            val user = body(created)["user"]
            val key = body(created)["apiKey"].asText()
            val id = user["id"].asLong()
            assertEquals(email, user["email"].asText())
            assertEquals("Участник", user["name"].asText())
            val profile = body(get("/api/users/$id", key))
            assertEquals(user, profile)
            assertEquals(HttpStatus.FORBIDDEN, get("/api/users", key).statusCode)
            assertEquals(HttpStatus.CONFLICT, request(HttpMethod.POST, "/api/users", """{"name":"Другой","email":"$email"}""").statusCode)

            val updated = request(HttpMethod.PUT, "/api/users/$id", """{"name":"Новое имя","email":"$email","version":1}""")
            assertEquals(HttpStatus.OK, updated.statusCode, updated.body)
            assertEquals("Новое имя", body(get("/api/users/$id", key))["name"].asText())
            assertEquals(
                HttpStatus.CONFLICT,
                request(HttpMethod.PUT, "/api/users/$id", """{"name":"Устарело","email":"$email","version":1}""").statusCode,
            )

            val rotated = request(HttpMethod.POST, "/api/users/$id/api-key/rotate")
            assertEquals(HttpStatus.OK, rotated.statusCode)
            val newKey = body(rotated)["apiKey"].asText()
            assertEquals(HttpStatus.UNAUTHORIZED, get("/api/users/$id", key).statusCode)
            assertEquals(HttpStatus.OK, get("/api/users/$id", newKey).statusCode)
        }

        @Test
        fun `user service outage and deadline leave protected writes unchanged`() {
            val slot = input(createRoom())
            val grpc = userContext.getBean(UserGrpcServer::class.java)
            grpc.stop()
            try {
                assertEquals(HttpStatus.SERVICE_UNAVAILABLE, createBooking(slot).statusCode)
                assertEquals(HttpStatus.OK, get("/api/rooms/${slot.roomId}/bookings?date=2030-01-02").statusCode)

                val slowServer =
                    NettyServerBuilder.forPort(grpc.port)
                        .sslContext(
                            GrpcSslContexts.forServer(tls.resolve("server.pem").toFile(), tls.resolve("server-key.pem").toFile())
                                .trustManager(tls.resolve("ca.pem").toFile()).clientAuth(ClientAuth.REQUIRE).build(),
                        )
                        .addService(
                            object : UserCatalogCoroutineImplBase() {
                                override suspend fun resolveActor(request: ResolveActorRequest): Actor {
                                    delay(5_000)
                                    return Actor.getDefaultInstance()
                                }
                            },
                        ).build().start()
                try {
                    await().atMost(Duration.ofSeconds(10)).untilAsserted {
                        assertEquals(HttpStatus.GATEWAY_TIMEOUT, createBooking(slot).statusCode)
                    }
                } finally {
                    slowServer.shutdownNow().awaitTermination(5, TimeUnit.SECONDS)
                }
                assertEquals(0, bookingCount())
            } finally {
                grpc.start()
                await().atMost(Duration.ofSeconds(10)).untilAsserted {
                    assertEquals(HttpStatus.OK, get("/api/users", ADMIN_KEY).statusCode)
                }
            }
        }

        @Test
        fun `legacy booking events without a user ID reach history`() {
            val roomId = createRoom()
            val bookingId =
                transactionTemplate.execute {
                    val legacy = transactions.create(input(roomId))
                    val payload =
                        jdbc.queryForObject(
                            "SELECT payload FROM booking_outbox WHERE booking_id = ?",
                            String::class.java,
                            legacy.id,
                        )
                    val event = json.readTree(payload)
                    (event["booking"] as ObjectNode).remove("userId")
                    jdbc.update("UPDATE booking_outbox SET payload = ? WHERE booking_id = ?", event.toString(), legacy.id)
                    legacy.id
                }!!
            assertTrue(body(get("/api/bookings/$bookingId"))["userId"].isNull)
            assertTrue(awaitHistory(bookingId, "CONFIRMED")["booking"]["userId"].isNull)
            assertEquals(HttpStatus.NO_CONTENT, delete("/api/bookings/$bookingId").statusCode)
        }

        private data class Participant(val id: Long, val key: String)

        private fun createParticipant(): Participant {
            val response = request(HttpMethod.POST, "/api/users", """{"name":"Участник","email":"${UUID.randomUUID()}@example.com"}""")
            assertEquals(HttpStatus.CREATED, response.statusCode, response.body)
            return body(response).let { Participant(it["user"]["id"].asLong(), it["apiKey"].asText()) }
        }

        private fun postRequest(
            input: BookingInput,
            apiKey: String?,
        ) = request(HttpMethod.POST, "/api/booking-requests", bookingBody(input), apiKey)

        private fun approve(
            id: Long,
            apiKey: String = ADMIN_KEY,
        ) = request(HttpMethod.POST, "/api/booking-requests/$id/approve", apiKey = apiKey)

        private fun pendingEvents(bookingId: Long): Int? =
            jdbc.queryForObject("SELECT count(*) FROM booking_outbox WHERE booking_id = ?", Int::class.java, bookingId)

        private fun awaitHistory(
            id: Long,
            status: String,
        ): JsonNode {
            var result: JsonNode? = null
            await().atMost(Duration.ofSeconds(15)).untilAsserted {
                result = body(get("/api/bookings/history"))["content"].find { it["booking"]["id"].asLong() == id }
                assertEquals(status, result?.get("status")?.asText())
            }
            return requireNotNull(result)
        }

        private fun race(
            first: () -> Int,
            second: () -> Int,
        ): List<Int> {
            val pool = Executors.newFixedThreadPool(2)
            val ready = CountDownLatch(2)
            val start = CountDownLatch(1)
            try {
                val futures =
                    listOf(first, second).map { action ->
                        pool.submit(
                            Callable {
                                ready.countDown()
                                check(start.await(10, TimeUnit.SECONDS))
                                action()
                            },
                        )
                    }
                check(ready.await(10, TimeUnit.SECONDS))
                start.countDown()
                return futures.map { it.get(20, TimeUnit.SECONDS) }
            } finally {
                pool.shutdownNow()
            }
        }

        private fun createRoom(): Long {
            val result = request(HttpMethod.POST, "/api/rooms", """{"name":"101","capacity":20,"description":"Проектор"}""")
            assertEquals(HttpStatus.CREATED, result.statusCode, result.body)
            assertNotNull(result.headers.location)
            return body(result)["id"].asLong()
        }

        private fun input(roomId: Long) =
            BookingInput(
                roomId,
                "Алексей",
                "Семинар",
                LocalDateTime.parse("2030-01-02T10:00:00"),
                LocalDateTime.parse("2030-01-02T11:00:00"),
            )

        private fun createBooking(input: BookingInput) = request(HttpMethod.POST, "/api/bookings", bookingBody(input))

        private fun bookingBody(input: BookingInput): String =
            json.writeValueAsString(BookingRequest(input.roomId, input.title, input.startTime, input.endTime))

        private fun bookingCount(): Int? = jdbc.queryForObject("SELECT count(*) FROM bookings", Int::class.java)

        private fun get(
            path: String,
            apiKey: String? = null,
        ): ResponseEntity<String> = request(HttpMethod.GET, path, apiKey = apiKey)

        private fun delete(
            path: String,
            apiKey: String = ADMIN_KEY,
        ) = request(HttpMethod.DELETE, path, apiKey = apiKey)

        private fun request(
            method: HttpMethod,
            path: String,
            body: String? = null,
            apiKey: String? = ADMIN_KEY,
        ): ResponseEntity<String> {
            val headers = HttpHeaders()
            if (body != null) headers.contentType = MediaType.APPLICATION_JSON
            if (apiKey != null) headers.setBearerAuth(apiKey)
            return http.exchange(path, method, HttpEntity(body, headers), String::class.java)
        }

        private fun body(response: ResponseEntity<String>): JsonNode = json.readTree(response.body)

        companion object {
            private const val ADMIN_KEY = "test-admin-8c4432fa-80fb-44f7-9c9a-b04c66ded771"

            @Container
            @JvmField
            val bookingDb = PostgreSQLContainer<Nothing>("postgres:17-alpine")

            @Container
            @JvmField
            val roomDb = PostgreSQLContainer<Nothing>("postgres:17-alpine")

            @Container
            @JvmField
            val userDb = PostgreSQLContainer<Nothing>("postgres:17-alpine")

            @Container
            @JvmField
            val kafka = KafkaContainer("apache/kafka:3.9.2")

            private lateinit var roomContext: ConfigurableApplicationContext
            private lateinit var userContext: ConfigurableApplicationContext
            private lateinit var tls: Path

            @DynamicPropertySource
            @JvmStatic
            fun services(registry: DynamicPropertyRegistry) {
                tls = Files.createTempDirectory("booking-integration-tls").resolve("certificates")
                val script = Path.of("../docker/prepare-user-security.sh").toAbsolutePath().normalize()
                check(ProcessBuilder("sh", script.toString(), tls.toString()).inheritIO().start().waitFor() == 0)
                roomContext =
                    SpringApplicationBuilder(RoomApplication::class.java)
                        .properties("spring.config.name=room-application")
                        .run(
                            "--spring.datasource.url=${roomDb.jdbcUrl}",
                            "--spring.datasource.username=${roomDb.username}",
                            "--spring.datasource.password=${roomDb.password}",
                            "--spring.autoconfigure.exclude=${R2dbcAutoConfiguration::class.java.name}",
                            "--app.grpc.port=0",
                        )
                userContext =
                    SpringApplicationBuilder(UserApplication::class.java)
                        .properties("spring.config.name=user-application")
                        .run(
                            "--spring.datasource.url=${userDb.jdbcUrl}",
                            "--spring.datasource.username=${userDb.username}",
                            "--spring.datasource.password=${userDb.password}",
                            "--spring.autoconfigure.exclude=${R2dbcAutoConfiguration::class.java.name}",
                            "--app.user.grpc-port=0",
                            "--app.user.tls.ca-file=$tls/ca.pem",
                            "--app.user.tls.certificate-file=$tls/server.pem",
                            "--app.user.tls.private-key-file=$tls/server-key.pem",
                            "--app.user.pepper-file=$tls/pepper",
                            "--app.user.bootstrap.api-key=$ADMIN_KEY",
                        )
                registry.add("spring.datasource.url", bookingDb::getJdbcUrl)
                registry.add("spring.datasource.username", bookingDb::getUsername)
                registry.add("spring.datasource.password", bookingDb::getPassword)
                registry.add("spring.kafka.bootstrap-servers", kafka::getBootstrapServers)
                registry.add("app.rooms.port") { roomContext.getBean(RoomGrpcServer::class.java).port }
                registry.add("app.users.port") { userContext.getBean(UserGrpcServer::class.java).port }
                registry.add("app.users.tls.ca-file") { "$tls/ca.pem" }
                registry.add("app.users.tls.certificate-file") { "$tls/booking.pem" }
                registry.add("app.users.tls.private-key-file") { "$tls/booking-key.pem" }
            }

            @AfterAll
            @JvmStatic
            fun closeServiceContexts() {
                if (::roomContext.isInitialized) roomContext.close()
                if (::userContext.isInitialized) userContext.close()
                if (::tls.isInitialized) tls.parent.toFile().deleteRecursively()
            }
        }
    }
