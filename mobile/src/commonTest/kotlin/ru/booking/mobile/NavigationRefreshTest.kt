@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package ru.booking.mobile

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockEngineConfig
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.headersOf
import kotlinx.datetime.LocalDateTime
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.*
import kotlin.test.*

class NavigationRefreshTest {
    private val roomsJson = """[{"id":1,"name":"Аудитория","capacity":24,"description":"Доска"}]"""

    @Test fun changingTabsCancelsRefreshAndKeepsLoadedRooms() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val gate = CompletableDeferred<Unit>()
        var blockRooms = false
        val api = BookingApi(HttpClient(MockEngine(MockEngineConfig().apply {
            dispatcher = StandardTestDispatcher(testScheduler)
            addHandler { request ->
            val result = when (request.url.encodedPath) {
                "/api/auth/login" -> """{"actor":{"id":1,"name":"Admin","role":"ADMIN"},"token":"demo"}"""
                "/api/rooms" -> { if (blockRooms) gate.await(); roomsJson }
                else -> """{"content":[],"page":0,"hasNext":false}"""
            }
            respond(result, headers = headersOf(HttpHeaders.ContentType, "application/json"))
        } })))
        try {
            val model = BookingViewModel(api, "https://example.test", false) {}
            model.editLogin("admin"); model.editPassword("admin"); model.connect()
            advanceUntilIdle()
            val before = assertIs<Load.Data<List<Room>>>(model.rooms)
            blockRooms = true
            model.refresh(); runCurrent()
            assertTrue(model.refreshing)
            assertFalse(model.busy)
            assertEquals(before, model.rooms)
            model.openRequests()
            advanceUntilIdle()
            assertEquals(Screen.Requests, model.screen)
            assertIs<Load.Data<RequestPage>>(model.requests)
            assertFalse(model.refreshing)
            gate.complete(Unit)
            advanceUntilIdle()
            assertEquals(before, model.rooms)
            model.openRooms()
            assertEquals(Screen.Rooms, model.screen)
            assertIs<Load.Data<List<Room>>>(model.rooms)
            model.askToDisconnect()
            assertEquals(Confirmation.Logout, model.confirmation)
            model.dismissConfirmation()
            assertNotNull(model.actor)
            model.askToDisconnect(); model.confirm()
            assertNull(model.actor)
            assertEquals(Screen.Connection, model.screen)
        } finally { api.close(); Dispatchers.resetMain() }
    }

    @Test fun aNewDateCancelsTheOldRequestWithoutReplacingTheTimelineWithLoading() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val gate = CompletableDeferred<Unit>()
        val day = serverNow().date
        val stalled = day.plusDays(1)
        val latest = day.plusDays(2)
        val api = BookingApi(HttpClient(MockEngine(MockEngineConfig().apply {
            dispatcher = StandardTestDispatcher(testScheduler)
            addHandler { request ->
            val result = when (request.url.encodedPath) {
                "/api/auth/login" -> """{"actor":{"id":1,"name":"Admin","role":"ADMIN"},"token":"demo"}"""
                "/api/rooms" -> roomsJson
                else -> { if (request.url.parameters["date"] == stalled.toString()) gate.await(); "[]" }
            }
            respond(result, headers = headersOf(HttpHeaders.ContentType, "application/json"))
        } })))
        try {
            val model = BookingViewModel(api, "https://example.test", false) {}
            model.editLogin("admin"); model.editPassword("admin"); model.connect()
            advanceUntilIdle()
            val room = (model.rooms as Load.Data).value.single()
            model.openSchedule(room, day); advanceUntilIdle()
            model.changeDate(stalled); runCurrent()
            assertTrue(model.refreshing)
            assertIs<Load.Data<List<Booking>>>(model.schedule)
            assertEquals(day, model.loadedScheduleDate)
            assertFalse(model.scheduleReady)
            model.askToCancel(Booking(42, "Старая дата", "Admin",
                LocalDateTime(day, kotlinx.datetime.LocalTime(10, 0)),
                LocalDateTime(day, kotlinx.datetime.LocalTime(11, 0))))
            assertNull(model.confirmation)
            model.changeDate(latest); advanceUntilIdle()
            assertEquals(latest, model.loadedScheduleDate)
            assertTrue(model.scheduleReady)
            assertFalse(model.refreshing)
            gate.complete(Unit); advanceUntilIdle()
            assertEquals(latest, model.loadedScheduleDate)
        } finally { api.close(); Dispatchers.resetMain() }
    }
}
