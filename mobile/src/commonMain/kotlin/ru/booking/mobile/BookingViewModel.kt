package ru.booking.mobile

import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.ktor.http.Url
import kotlinx.coroutines.launch
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.CancellationException
import kotlinx.datetime.LocalDate

internal enum class Screen { Connection, Rooms, Schedule, Reservation, Requests, NewRoom, EditRoom, Profile }

internal sealed interface Load<out T> {
    data object Loading : Load<Nothing>
    data class Data<T>(val value: T) : Load<T>
    data class Error(val message: String) : Load<Nothing>
}

internal sealed interface Confirmation {
    data object Logout : Confirmation
    data class DeleteRoom(val room: Room) : Confirmation
    data class Cancel(val booking: Booking) : Confirmation
    data class CancelRequest(val request: ReservationRequest) : Confirmation
    data class Approve(val request: ReservationRequest) : Confirmation
}

internal class BookingViewModel(
    private val api: BookingApi,
    defaultAddress: String,
    private val allowHttp: Boolean,
    private val persistAddress: (String) -> Unit,
) : ViewModel() {
    var screen by mutableStateOf(Screen.Connection)
        private set
    var busy by mutableStateOf(false)
        private set

    var refreshing by mutableStateOf(false)
        private set
    var catalogRevision by mutableStateOf(0)
        private set
    var loadedScheduleDate by mutableStateOf<LocalDate?>(null)
        private set
    private val pages = PageLoader(api)
    var catalogBookings by mutableStateOf<Map<Long, Load<List<Booking>>>>(emptyMap())
        private set
    var gallery by mutableStateOf<GalleryPage?>(null)
        private set
    var intervalBookings by mutableStateOf<Map<LocalDate, Load<List<Booking>>>>(emptyMap())
        private set
    var selectedRequest by mutableStateOf<ReservationRequest?>(null)
        private set
    var pullRefreshing by mutableStateOf(false)
        private set
    private var requestedDate: LocalDate? = null
    private var readJob: Job? = null
    private var readGeneration = 0

    var address by mutableStateOf(defaultAddress)
        private set
    var login by mutableStateOf("")
        private set
    var password by mutableStateOf("")
        private set
    var loginError by mutableStateOf<String?>(null)
        private set
    var passwordError by mutableStateOf<String?>(null)
        private set
    var actor by mutableStateOf<Actor?>(null)
        private set

    var rooms by mutableStateOf<Load<List<Room>>>(Load.Loading)
        private set
    var schedule by mutableStateOf<Load<List<Booking>>>(Load.Loading)
        private set
    var requests by mutableStateOf<Load<RequestPage>>(Load.Loading)
        private set
    var room by mutableStateOf<Room?>(null)
        private set
    var date by mutableStateOf(serverNow().date)
        private set
    var requestPage by mutableStateOf(0)
        private set

    var draft by mutableStateOf<ReservationDraft?>(null)
        private set
    var showDraftErrors by mutableStateOf(false)
        private set
    var error by mutableStateOf<ApiFailure?>(null)
        private set
    var success by mutableStateOf<String?>(null)
        private set
    var confirmation by mutableStateOf<Confirmation?>(null)
        private set

    val scheduleReady get() = schedule is Load.Data && loadedScheduleDate == date

    val canGoBack get() = screen == Screen.Schedule || screen == Screen.Reservation || screen == Screen.NewRoom || screen == Screen.EditRoom

    fun saveAddress(value: String): String? {
        val base = value.trim().trimEnd('/')
        validateAddress(base)?.let { return it }
        persistAddress(base)
        address = base
        clearFeedback()
        return null
    }

    fun editLogin(value: String) {
        login = value
        loginError = null
        error = null
    }

    fun editPassword(value: String) {
        password = value
        passwordError = null
        error = null
    }

    fun connect() {
        if (busy) return
        val base = address
        if (validateAddress(base) != null) {
            error = ApiFailure("Укажи адрес сервера в настройках подключения.")
            return
        }
        val name = login.trim()
        val secret = password
        loginError = if (name.isEmpty()) "Введите логин." else null
        passwordError = if (secret.isEmpty()) "Введите пароль." else null
        if (loginError != null || passwordError != null) return
        perform {
            val session = api.signIn(base, name, secret)
            val prepared = coroutineScope {
                val catalog = async { pages.catalog() }
                val inbox = async { api.requests(0) }
                catalog.await() to inbox.await()
            }
            Snapshot.withMutableSnapshot {
                actor = session
                login = name
                password = ""
                rooms = Load.Data(prepared.first.rooms)
                catalogBookings = prepared.first.bookings
                requests = Load.Data(prepared.second)
                requestPage = 0
                screen = Screen.Rooms
            }
        }
    }

    fun askToDisconnect() {
        if (!busy) confirmation = Confirmation.Logout
    }

    private fun resetSession() {
        cancelRead()
        confirmation = null
        selectedRequest = null
        gallery = null
        catalogBookings = emptyMap()
        intervalBookings = emptyMap()
        api.signOut()
        actor = null
        rooms = Load.Loading
        schedule = Load.Loading
        requests = Load.Loading
        room = null
        resetDraft()
        clearFeedback()
        screen = Screen.Connection
    }

    fun checkRoomCreation() {
        if (busy) return
        screen = Screen.Rooms
        refresh()
    }

    fun openNewRoom() {
        if (busy || actor?.isAdmin != true) return
        cancelRead()
        clearFeedback()
        screen = Screen.NewRoom
    }

    fun createRoom(input: NewRoom) {
        if (busy || actor?.isAdmin != true) return
        perform {
            val created = api.createRoom(input)
            fetchRooms()
            room = created
            val day = serverNow().date
            val prepared = pages.schedule(created, day, null)
            publishSchedule(created, day, prepared)
            success = "Аудитория добавлена. Можно загрузить фотографии."
        }
    }

    fun openEditRoom() {
        if (busy || actor?.isAdmin != true || room == null) return
        cancelRead()
        clearFeedback()
        screen = Screen.EditRoom
    }

    fun updateRoom(input: NewRoom) {
        val selected = room ?: return
        if (busy || actor?.isAdmin != true) return
        perform {
            val edited = api.updateRoom(selected.id, input)
            val prepared = pages.schedule(edited, date, gallery)
            fetchRooms()
            publishSchedule(edited, date, prepared)
            success = "Изменения сохранены."
        }
    }

    fun askToDeleteRoom() {
        val selected = room ?: return
        if (!busy && actor?.isAdmin == true) confirmation = Confirmation.DeleteRoom(selected)
    }

    suspend fun roomPhotos(id: Long) = api.photos(id)
    suspend fun roomPhoto(id: Long, photo: Long) = api.photoBytes(id, photo)
    suspend fun uploadRoomPhoto(id: Long, bytes: ByteArray) {
        if (actor?.isAdmin != true || busy) throw ApiFailure("Действие сейчас недоступно.")
        api.uploadPhoto(id, bytes)
    }
    suspend fun deleteRoomPhoto(id: Long, photo: Long) {
        if (actor?.isAdmin != true || busy) throw ApiFailure("Действие сейчас недоступно.")
        api.deletePhoto(id, photo)
    }

    fun openRooms() {
        if (busy || actor == null || screen == Screen.Rooms) return
        cancelRead()
        clearFeedback()
        screen = Screen.Rooms
        read { fetchRooms() }
    }

    fun openProfile() {
        if (busy || actor == null) return
        cancelRead()
        clearFeedback()
        screen = Screen.Profile
    }

    fun openSchedule(selected: Room, selectedDate: LocalDate = serverNow().date) {
        if (busy || actor == null || selectedDate < serverNow().date) return
        read(targetDate = selectedDate) {
            val prepared = pages.schedule(selected, selectedDate, gallery)
            publishSchedule(selected, selectedDate, prepared)
        }
    }

    fun changeDate(value: LocalDate) {
        val current = room ?: return
        if (value != date || refreshing) openSchedule(current, value)
    }

    fun stepDate(offset: Int) { changeDate((requestedDate ?: date).plusDays(offset)) }

    fun openRequests(page: Int = requestPage, fromPull: Boolean = false) {
        if (busy || actor == null || page < 0) return
        val cached = (requests as? Load.Data)?.value?.takeIf { it.page == page }
        if (cached != null) {
            cancelRead()
            clearFeedback()
            screen = Screen.Requests
        }
        read(fromPull = fromPull) {
            val prepared = api.requests(page)
            Snapshot.withMutableSnapshot {
                requests = Load.Data(prepared)
                requestPage = page
                screen = Screen.Requests
            }
        }
    }

    fun refresh(fromPull: Boolean = false) {
        if (busy) return
        when (screen) {
            Screen.Rooms -> read(fromPull = fromPull) { fetchRooms() }
            Screen.Schedule -> room?.let { selected -> read(fromPull = fromPull) {
                val prepared = pages.schedule(selected, date, null)
                publishSchedule(selected, date, prepared)
            } }
            Screen.Requests -> openRequests(requestPage, fromPull)
            else -> Unit
        }
    }

    fun goBack() {
        if (busy) return
        when (screen) {
            Screen.Reservation -> {
                cancelRead()
                clearFeedback()
                screen = Screen.Schedule
            }
            Screen.EditRoom -> { clearFeedback(); screen = Screen.Schedule }
            Screen.NewRoom -> openRooms()
            Screen.Schedule -> openRooms()
            else -> Unit
        }
    }

    fun openReservation(slot: Slot? = null) {
        val selected = room ?: return
        if (busy || refreshing || !scheduleReady || date < serverNow().date) return
        var next = draft?.takeIf { it.room.id == selected.id && it.startDate == date } ?: ReservationDraft(selected, date)
        if (slot != null) next = next.at(date, slot)
        val preparedDraft = next
        read {
            val prepared = pages.reservation(preparedDraft)
            Snapshot.withMutableSnapshot {
                draft = preparedDraft
                intervalBookings = prepared
                showDraftErrors = false
                screen = Screen.Reservation
            }
        }
    }

    fun editDraft(update: (ReservationDraft) -> ReservationDraft) {
        if (busy || refreshing || error?.outcomeUnknown == true) return
        val previous = draft ?: return
        val next = update(previous)
        if (next.startDate != previous.startDate || next.endDate != previous.endDate) {
            read {
                val prepared = pages.reservation(next, intervalBookings)
                Snapshot.withMutableSnapshot { draft = next; intervalBookings = prepared }
            }
        } else {
            draft = next
            error = null
        }
    }

    fun submit() {
        val current = draft ?: return
        val session = actor ?: return
        if (busy || refreshing) return
        showDraftErrors = true
        val input = current.validate().input ?: return
        perform {
            api.submit(input, session.isAdmin)
            if (session.isAdmin) {
                val prepared = pages.schedule(current.room, current.startDate, gallery)
                Snapshot.withMutableSnapshot {
                    publishSchedule(current.room, current.startDate, prepared)
                    resetDraft()
                }
                success = "Бронь создана."
            } else {
                requestPage = 0
                val prepared = api.requests(0)
                Snapshot.withMutableSnapshot { requests = Load.Data(prepared); screen = Screen.Requests; resetDraft() }
                success = "Заявка отправлена и ждёт одобрения."
            }
        }
    }

    fun checkSubmission() {
        val current = draft ?: return
        if (actor?.isAdmin == true) openSchedule(current.room, current.startDate) else openRequests()
    }

    fun askToCancel(booking: Booking) {
        val session = actor ?: return
        if (!busy && !refreshing && scheduleReady && (session.isAdmin || session.id == booking.userId)) {
            confirmation = Confirmation.Cancel(booking)
        }
    }

    fun askToApprove(request: ReservationRequest) {
        if (!busy && actor?.isAdmin == true && request.status == RequestStatus.PENDING) {
            confirmation = Confirmation.Approve(request)
        }
    }

    fun askToCancelRequest(request: ReservationRequest) {
        if (!busy && canCancelRequest(request)) {
            confirmation = Confirmation.CancelRequest(request)
        }
    }

    fun canCancelRequest(request: ReservationRequest): Boolean = actor?.let {
        request.status != RequestStatus.CANCELLED && (it.isAdmin || it.id == request.userId)
    } == true

    fun openRequest(request: ReservationRequest) { if (!busy) selectedRequest = request }
    fun dismissRequest() { selectedRequest = null }

    suspend fun reloadGallery(id: Long): GalleryPage = pages.gallery(id).also { gallery = it }
    fun cachedPhoto(id: Long, photo: Long) = gallery?.takeIf { it.roomId == id }?.images?.get(photo)

    fun dismissConfirmation() {
        confirmation = null
    }

    fun confirm(reason: String? = null) {
        if (busy) return
        val action = confirmation ?: return
        confirmation = null
        selectedRequest = null
        if (action == Confirmation.Logout) { resetSession(); return }
        perform {
            when (action) {
                Confirmation.Logout -> Unit
                is Confirmation.DeleteRoom -> {
                    api.deleteRoom(action.room.id)
                    fetchRooms()
                    Snapshot.withMutableSnapshot {
                        room = null
                        resetDraft()
                        screen = Screen.Rooms
                    }
                    success = "Аудитория удалена."
                }
                is Confirmation.Cancel -> {
                    api.cancel(action.booking.id)
                    success = "Бронь отменена."
                    room?.let { fetchSchedule(it, date) }
                }
                is Confirmation.CancelRequest -> {
                    api.cancelRequest(action.request.id, reason?.trim()?.takeIf(String::isNotEmpty))
                    fetchRequests(requestPage)
                    success = "Заявка отменена."
                }
                is Confirmation.Approve -> {
                    api.approve(action.request.id)
                    fetchRequests(requestPage)
                    success = "Заявка одобрена. Бронь появилась в расписании."
                }
            }
        }
    }

    fun roomName(id: Long): String =
        (rooms as? Load.Data)?.value?.firstOrNull { it.id == id }?.name ?: "Помещение №$id"

    private fun perform(block: suspend () -> Unit) {
        if (busy) return
        cancelRead()
        busy = true
        clearFeedback()
        viewModelScope.launch {
            try {
                block()
            } catch (failure: CancellationException) {
                throw failure
            } catch (failure: ApiFailure) {
                if (failure.sessionExpired) resetSession()
                error = failure
            } finally {
                busy = false
            }
        }
    }

    private fun cancelRead() {
        readGeneration++
        readJob?.cancel()
        readJob = null
        refreshing = false
        pullRefreshing = false
        requestedDate = null
    }

    private fun read(fromPull: Boolean = false, targetDate: LocalDate? = null, block: suspend () -> Unit) {
        cancelRead()
        val generation = readGeneration
        refreshing = true
        pullRefreshing = fromPull
        requestedDate = targetDate
        clearFeedback()
        readJob = viewModelScope.launch {
            try {
                block()
            } catch (failure: CancellationException) {
                throw failure
            } catch (failure: ApiFailure) {
                if (failure.sessionExpired) resetSession()
                error = failure
            } finally {
                if (generation == readGeneration) {
                    refreshing = false
                    pullRefreshing = false
                    requestedDate = null
                }
            }
        }
    }

    private suspend fun fetchRooms() {
        val prepared = pages.catalog()
        Snapshot.withMutableSnapshot {
            rooms = Load.Data(prepared.rooms)
            catalogBookings = prepared.bookings
            catalogRevision++
        }
    }

    private suspend fun fetchSchedule(selected: Room, selectedDate: LocalDate) {
        publishSchedule(selected, selectedDate, pages.schedule(selected, selectedDate, gallery))
    }

    private fun publishSchedule(selected: Room, selectedDate: LocalDate, prepared: SchedulePage) {
        Snapshot.withMutableSnapshot {
            room = selected
            date = selectedDate
            schedule = Load.Data(prepared.bookings)
            loadedScheduleDate = selectedDate
            gallery = prepared.gallery
            screen = Screen.Schedule
        }
    }

    private suspend fun fetchRequests(page: Int) {
        requests = load(requests) { api.requests(page) }
    }

    private suspend fun <T> load(previous: Load<T>, fetch: suspend () -> T): Load<T> =
        try {
            Load.Data(fetch())
        } catch (failure: CancellationException) {
            throw failure
        } catch (failure: ApiFailure) {
            if (failure.sessionExpired) throw failure
            if (previous is Load.Data) { error = failure; previous } else Load.Error(failure.userMessage)
        }

    private fun clearFeedback() {
        error = null
        success = null
    }

    private fun resetDraft() {
        draft = null
        showDraftErrors = false
    }

    private fun validateAddress(value: String): String? {
        val url = runCatching { Url(value) }.getOrNull()
        return when {
            !value.startsWith("http://") && !value.startsWith("https://") -> "Введите адрес с https:// или http://."
            !allowHttp && !value.startsWith("https://") -> "Введите адрес с https://."
            url == null || url.host.isBlank() || url.user != null || url.password != null ||
                value.any { it.isWhitespace() || it in "?#" } -> "Проверьте адрес сервера."
            else -> null
        }
    }

    override fun onCleared() {
        api.close()
    }
}
