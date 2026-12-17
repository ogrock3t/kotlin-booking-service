package ru.booking.mobile

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.ktor.http.Url
import kotlinx.coroutines.launch
import kotlinx.coroutines.Job
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.datetime.LocalDate

internal enum class Screen { Connection, Rooms, Schedule, Reservation, Requests, NewRoom, EditRoom }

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
            actor = api.signIn(base, name, secret)
            login = name
            password = ""
            screen = Screen.Rooms
            fetchRooms()
        }
    }

    fun askToDisconnect() {
        if (!busy) confirmation = Confirmation.Logout
    }

    private fun resetSession() {
        cancelRead()
        confirmation = null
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
            date = serverNow().date
            screen = Screen.Schedule
            fetchSchedule(created, date)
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
            room = api.updateRoom(selected.id, input)
            fetchRooms()
            screen = Screen.Schedule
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
        if (rooms !is Load.Data) refresh()
    }

    fun openSchedule(selected: Room, selectedDate: LocalDate = serverNow().date) {
        if (busy || actor == null) return
        if (selectedDate < serverNow().date) return
        if (room?.id != selected.id) { schedule = Load.Loading; loadedScheduleDate = null }
        room = selected
        date = selectedDate
        screen = Screen.Schedule
        read { fetchSchedule(selected, selectedDate) }
    }

    fun changeDate(value: LocalDate) {
        val current = room ?: return
        if (value != date) openSchedule(current, value)
    }

    fun openRequests(page: Int = 0) {
        if (busy || actor == null || page < 0) return
        screen = Screen.Requests
        if (page != requestPage) requests = Load.Loading
        requestPage = page
        read { fetchRequests(page) }
    }

    fun refresh() {
        if (busy) return
        when (screen) {
            Screen.Rooms -> read { fetchRooms() }
            Screen.Schedule -> room?.let { selected -> read { fetchSchedule(selected, date) } }
            Screen.Requests -> openRequests(requestPage)
            else -> Unit
        }
    }

    fun goBack() {
        if (busy) return
        when (screen) {
            Screen.Reservation -> {
                clearFeedback()
                screen = Screen.Schedule
            }
            Screen.EditRoom -> { clearFeedback(); screen = Screen.Schedule }
            Screen.NewRoom -> openRooms()
            Screen.Schedule -> openRooms()
            else -> Unit
        }
    }

    private val previewLimit = Semaphore(3)

    suspend fun preview(roomId: Long, day: LocalDate): Load<List<Booking>> =
        previewLimit.withPermit {
            try {
                Load.Data(api.schedule(roomId, day))
            } catch (failure: ApiFailure) {
                Load.Error(failure.userMessage)
            }
        }

    fun openReservation(slot: Slot? = null) {
        val selected = room ?: return
        if (busy || refreshing || !scheduleReady || date < serverNow().date) return
        if (draft?.room?.id != selected.id || draft?.startDate != date) {
            resetDraft()
            draft = ReservationDraft(selected, date)
        }
        if (slot != null) draft = draft?.at(date, slot)
        clearFeedback()
        screen = Screen.Reservation
    }

    fun editDraft(update: (ReservationDraft) -> ReservationDraft) {
        if (busy || error?.outcomeUnknown == true) return
        draft = draft?.let(update)
        error = null
    }

    fun submit() {
        val current = draft ?: return
        val session = actor ?: return
        if (busy) return
        showDraftErrors = true
        val input = current.validate().input ?: return
        perform {
            api.submit(input, session.isAdmin)
            resetDraft()
            if (session.isAdmin) {
                date = current.startDate
                screen = Screen.Schedule
                success = "Бронь создана."
                fetchSchedule(current.room, date)
            } else {
                requestPage = 0
                screen = Screen.Requests
                success = "Заявка отправлена и ждёт одобрения."
                fetchRequests(requestPage)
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
        if (!busy && actor?.isAdmin == true && request.status != RequestStatus.CANCELLED) {
            confirmation = Confirmation.CancelRequest(request)
        }
    }

    fun dismissConfirmation() {
        confirmation = null
    }

    fun confirm(reason: String? = null) {
        if (busy) return
        val action = confirmation ?: return
        confirmation = null
        if (action == Confirmation.Logout) { resetSession(); return }
        perform {
            when (action) {
                Confirmation.Logout -> Unit
                is Confirmation.DeleteRoom -> {
                    api.deleteRoom(action.room.id)
                    room = null
                    resetDraft()
                    screen = Screen.Rooms
                    fetchRooms()
                    success = "Аудитория удалена."
                }
                is Confirmation.Cancel -> {
                    api.cancel(action.booking.id)
                    success = "Бронь отменена."
                    room?.let { fetchSchedule(it, date) }
                }
                is Confirmation.CancelRequest -> {
                    api.cancelRequest(action.request.id, reason?.trim()?.takeIf(String::isNotEmpty))
                    success = "Заявка отменена."
                    fetchRequests(requestPage)
                }
                is Confirmation.Approve -> {
                    api.approve(action.request.id)
                    success = "Заявка одобрена. Бронь появилась в расписании."
                    fetchRequests(requestPage)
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
    }

    private fun read(block: suspend () -> Unit) {
        cancelRead()
        val generation = readGeneration
        refreshing = true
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
                if (generation == readGeneration) refreshing = false
            }
        }
    }

    private suspend fun fetchRooms() {
        rooms = load(rooms) { api.rooms() }
        catalogRevision++
    }

    private suspend fun fetchSchedule(selected: Room, selectedDate: LocalDate) {
        schedule = load(schedule) { api.schedule(selected.id, selectedDate) }
        if (schedule is Load.Data && error == null) loadedScheduleDate = selectedDate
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
