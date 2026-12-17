package ru.booking.mobile

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val bookingColors = lightColorScheme(
    primary = Color(0xFF08634F),
    onPrimary = Color.White,
    secondary = Color(0xFF376456), onSecondary = Color.White,
    secondaryContainer = Color(0xFFDCECE5), onSecondaryContainer = Color(0xFF103E31),
    surfaceContainer = Color(0xFFF2F6F4), surfaceContainerHigh = Color(0xFFF0F5F2),
    surfaceContainerHighest = Color(0xFFE6EDE9), surfaceContainerLow = Color(0xFFF7FAF8),
    primaryContainer = Color(0xFFDCECE5),
    onPrimaryContainer = Color(0xFF133C31),
    background = Color(0xFFF3F6F4),
    onBackground = Color(0xFF17302B),
    surface = Color.White,
    onSurface = Color(0xFF17302B),
    onSurfaceVariant = Color(0xFF526660),
    surfaceVariant = Color(0xFFE6EDE9),
    outline = Color(0xFF71847B),
    outlineVariant = Color(0xFFCEDAD3),
    error = Color(0xFF9B3531),
    errorContainer = Color(0xFFFFE4E0),
    onErrorContainer = Color(0xFF641E1D),
)

private val nightColors = darkColorScheme(
    primary = Color(0xFF85DEC0), onPrimary = Color(0xFF00382D),
    secondary = Color(0xFFA8D6C6), onSecondary = Color(0xFF00382D),
    secondaryContainer = Color(0xFF164D40), onSecondaryContainer = Color(0xFFB7F6DF),
    surfaceContainer = Color(0xFF1B2622), surfaceContainerHigh = Color(0xFF25352F),
    surfaceContainerHighest = Color(0xFF30423B), surfaceContainerLow = Color(0xFF15201C),
    primaryContainer = Color(0xFF164D40), onPrimaryContainer = Color(0xFFB7F6DF),
    background = Color(0xFF101714), onBackground = Color(0xFFE7F1EC),
    surface = Color(0xFF1B2622), onSurface = Color(0xFFE7F1EC),
    surfaceVariant = Color(0xFF293933), onSurfaceVariant = Color(0xFFB4C7BD),
    outlineVariant = Color(0xFF3B5047), outline = Color(0xFF88A197),
)

private val type = Typography().let {
    it.copy(
        headlineMedium = it.headlineMedium.copy(fontSize = 30.sp, letterSpacing = (-0.8).sp, fontWeight = FontWeight.Bold),
        titleLarge = it.titleLarge.copy(fontSize = 20.sp, lineHeight = 25.sp, letterSpacing = (-0.35).sp, fontWeight = FontWeight.SemiBold),
        labelLarge = it.labelLarge.copy(fontSize = 15.sp, fontWeight = FontWeight.SemiBold),
    )
}

private val appleType = type.copy(
    headlineMedium = type.headlineMedium.copy(fontSize = 34.sp, lineHeight = 41.sp, letterSpacing = 0.sp),
    titleMedium = type.titleMedium.copy(fontSize = 17.sp, lineHeight = 22.sp),
    bodyLarge = type.bodyLarge.copy(fontSize = 17.sp, lineHeight = 22.sp),
    bodyMedium = type.bodyMedium.copy(fontSize = 15.sp, lineHeight = 20.sp),
    bodySmall = type.bodySmall.copy(fontSize = 13.sp, lineHeight = 18.sp),
    labelLarge = type.labelLarge.copy(fontSize = 15.sp, lineHeight = 20.sp),
)

internal val panelShape = RoundedCornerShape(20.dp)
internal val colors @Composable get() = MaterialTheme.colorScheme

internal const val APP_TITLE = "Сервис бронирования"

@Composable
internal fun BookingApp(model: BookingViewModel) {
    MaterialTheme(colorScheme = if (isSystemInDarkTheme()) nightColors else bookingColors, typography = if (LocalAppleControls.current != null) appleType else type) {
        Surface(color = MaterialTheme.colorScheme.background) {
            Column(
                Modifier.fillMaxSize()
                    .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
                    .imePadding(),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                if (model.actor != null) {
                    AppBar(model)
                }
                val keyboardVisible = WindowInsets.ime.getBottom(LocalDensity.current) > 0
                val hasTabs = model.screen == Screen.Rooms || model.screen == Screen.Requests || model.screen == Screen.Profile
                if (model.busy) {
                    val apple = LocalAppleControls.current
                    if (apple == null) LinearProgressIndicator(Modifier.fillMaxWidth())
                    else if (model.screen == Screen.Connection) apple.Spinner()
                }
                val catalogState = key(model.actor?.id) { androidx.compose.runtime.saveable.rememberSaveableStateHolder() }
                key(model.screen) {
                    PageContainer(model, Modifier.weight(1f).widthIn(max = 620.dp).fillMaxWidth()) {
                        Column(
                            Modifier.fillMaxSize()
                                .verticalScroll(rememberScrollState())
                                .padding(horizontal = 18.dp, vertical = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(14.dp),
                        ) {
                            when (model.screen) {
                                Screen.NewRoom, Screen.EditRoom -> NewRoomScreen(model)
                                Screen.Connection -> ConnectionScreen(model)
                                Screen.Rooms -> catalogState.SaveableStateProvider("catalog") { RoomsScreen(model) }
                                Screen.Schedule -> ScheduleScreen(model)
                                Screen.Reservation -> ReservationScreen(model)
                                Screen.Requests -> RequestsScreen(model)
                                Screen.Profile -> ProfileScreen(model)
                            }
                        }
                    }
                }
                if (hasTabs && !keyboardVisible) {
                    AppNavigation(model)
                } else if (!keyboardVisible) {
                    Spacer(Modifier.windowInsetsBottomHeight(WindowInsets.safeDrawing))
                }
            }
        }
        val apple = LocalAppleControls.current
        model.selectedRequest?.let { request ->
            if (apple != null) apple.RequestDetails(model.present(request), { action ->
                model.dismissRequest()
                if (action == "approve") model.askToApprove(request) else if (action == "cancel") model.askToCancelRequest(request)
            }, model::dismissRequest)
        }
        model.confirmation?.let { ConfirmationDialog(it, model) }
    }
}

private val Screen.refreshable: Boolean
    get() = this == Screen.Rooms || this == Screen.Requests || this == Screen.Schedule

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
private fun PageContainer(model: BookingViewModel, modifier: Modifier, content: @Composable () -> Unit) {
    if (!model.screen.refreshable) {
        Box(modifier) { content() }
        return
    }
    val state = rememberPullToRefreshState()
    val apple = LocalAppleControls.current
    PullToRefreshBox(
        isRefreshing = if (apple == null) model.refreshing else model.pullRefreshing,
        onRefresh = { if (!model.busy && !model.refreshing) model.refresh(fromPull = true) },
        modifier = modifier,
        state = state,
        indicator = {
            if (apple == null) {
                PullToRefreshDefaults.Indicator(state, model.refreshing, Modifier.align(Alignment.TopCenter))
            } else if (model.pullRefreshing || state.distanceFraction > 0.1f) {
                Box(Modifier.align(Alignment.TopCenter)) { apple.Spinner() }
            }
        },
    ) {
        val shift = if (apple != null && !model.refreshing) (state.distanceFraction.coerceIn(0f, 1f) * 44).dp else 0.dp
        Box(Modifier.offset(y = shift)) { content() }
    }
}

@Composable
private fun AppBar(model: BookingViewModel) {
    val apple = LocalAppleControls.current
    if (apple != null) {
        Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)) {
            if (!model.canGoBack) {
                Text(APP_TITLE, Modifier.align(Alignment.Center).padding(horizontal = 50.dp),
                    style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center)
            }
            if (model.canGoBack) {
                apple.Icon("chevron.left", "Назад", !model.busy, model::goBack)
            }
        }
        return
    }
    Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        if (model.canGoBack) {
            IconButton(model::goBack, enabled = !model.busy) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Назад") }
        }
        Text(APP_TITLE, Modifier.weight(1f).padding(start = 10.dp), style = type.titleMedium)
        TextButton(model::askToDisconnect, enabled = !model.busy) { Text("Выйти") }
    }
}

@Composable
private fun AppNavigation(model: BookingViewModel) {
    val apple = LocalAppleControls.current
    if (apple != null) {
        apple.Tabs(model)
        return
    }
    NavigationBar(containerColor = colors.background, tonalElevation = 0.dp, windowInsets = WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom)) {
        NavigationBarItem(
            model.screen == Screen.Rooms, model::openRooms, { Icon(Icons.Default.Home, null) },
            label = { Text("Помещения") }, enabled = !model.busy,
        )
        NavigationBarItem(
            model.screen == Screen.Requests, { if (model.screen != Screen.Requests) model.openRequests() },
            { Icon(Icons.AutoMirrored.Filled.List, null) }, label = { Text("Заявки") }, enabled = !model.busy,
        )
        NavigationBarItem(model.screen == Screen.Profile, model::openProfile, { Icon(Icons.Default.Person, null) },
            label = { Text("Профиль") }, enabled = !model.busy)

    }
}

@Composable
internal fun PageTitle(title: String, supportingText: String? = null) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
        if (supportingText != null) MutedText(supportingText)
    }
}

@Composable
internal fun MutedText(text: String) {
    Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
internal fun Panel(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    val shape = panelShape
    Column(
        modifier.fillMaxWidth()
            .background(MaterialTheme.colorScheme.surface, shape)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        content = { CompositionLocalProvider(LocalNativeSurface provides MaterialTheme.colorScheme.surface) { content() } },
    )
}

@Composable
internal fun Notice(message: String, isError: Boolean = false) {
    val colors = MaterialTheme.colorScheme
    Surface(
        Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite },
        shape = RoundedCornerShape(12.dp),
        color = if (isError) colors.errorContainer else colors.primaryContainer,
        contentColor = if (isError) colors.onErrorContainer else colors.onPrimaryContainer,
    ) {
        Text(message, Modifier.padding(14.dp), style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
internal fun Feedback(model: BookingViewModel) {
    model.success?.let { Notice(it) }
    model.error?.let { failure ->
        val help = when {
            !failure.outcomeUnknown -> ""
            model.screen == Screen.Reservation -> " Результат неизвестен. Проверьте записи перед повторной отправкой."
            else -> " Результат неизвестен. Обновите список перед повторным действием."
        }
        Notice(failure.userMessage + help, isError = true)
    }
}

@Composable
internal fun <T> ContentState(
    data: Load<T>,
    loadingText: String,
    retry: () -> Unit,
    content: @Composable (T) -> Unit,
) {
    when (data) {
        Load.Loading -> Panel { MutedText(loadingText) }
        is Load.Error -> {
            Notice(data.message, isError = true)
            ActionButton("Повторить загрузку", retry, style = ActionStyle.Plain)
        }
        is Load.Data -> content(data.value)
    }
}

@Composable
private fun ConfirmationDialog(action: Confirmation, model: BookingViewModel) {
    var reason by rememberSaveable { mutableStateOf("") }
    val title = when (action) {
        Confirmation.Logout -> "Выйти из аккаунта?"
        is Confirmation.DeleteRoom -> "Удалить аудиторию?"
        is Confirmation.CancelRequest -> "Отменить заявку?"
        is Confirmation.Cancel -> "Отменить бронь?"
        is Confirmation.Approve -> "Одобрить заявку?"
    }
    val body = when (action) {
        Confirmation.Logout -> "Для продолжения потребуется снова ввести логин и пароль."
        is Confirmation.DeleteRoom -> "«${action.room.name}» и её фотографии будут удалены. Аудиторию с бронированиями удалить нельзя."
        is Confirmation.CancelRequest -> if (action.request.status == RequestStatus.APPROVED) {
            "Связанная бронь исчезнет из расписания."
        } else {
            "Заявку больше нельзя будет одобрить."
        }
        is Confirmation.Cancel -> "После отмены интервал «${action.booking.title}» освободится в расписании."
        is Confirmation.Approve -> "В расписании появится бронь «${action.request.title}» на имя автора заявки."
    }
    val apple = LocalAppleControls.current
    if (apple != null) {
        val label = when (action) {
            Confirmation.Logout -> "Выйти"
            is Confirmation.DeleteRoom -> "Удалить аудиторию"
            is Confirmation.Cancel -> "Отменить бронь"
            is Confirmation.CancelRequest -> "Отменить заявку"
            is Confirmation.Approve -> "Одобрить"
        }
        apple.Confirm(title, body, label, destructive = action !is Confirmation.Approve,
            reason = action is Confirmation.CancelRequest) { result ->
            if (result == null) model.dismissConfirmation() else model.confirm(result)
        }
        return
    }
    AlertDialog(
        onDismissRequest = model::dismissConfirmation,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(body)
                if (action is Confirmation.CancelRequest) {
                    OutlinedTextField(
                        value = reason,
                        onValueChange = { reason = it },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("Причина (необязательно)") },
                        maxLines = 4,
                        isError = reason.trim().length > 500,
                        supportingText = { Text("${reason.trim().length}/500") },
                    )
                }
            }
        },
        confirmButton = {
            Button(onClick = { model.confirm(reason) }, enabled = reason.trim().length <= 500) {
                Text(
                    when (action) {
                        Confirmation.Logout -> "Выйти"
                        is Confirmation.DeleteRoom -> "Удалить аудиторию"
                        is Confirmation.Cancel -> "Отменить бронь"
                        is Confirmation.CancelRequest -> "Отменить заявку"
                        is Confirmation.Approve -> "Одобрить"
                    },
                )
            }
        },
        dismissButton = {
            TextButton(onClick = model::dismissConfirmation) { Text("Назад") }
        },
    )
}

@Composable
private fun ProfileScreen(model: BookingViewModel) {
    val actor = model.actor ?: return
    PageTitle("Профиль")
    val role = if (actor.isAdmin) "Администратор" else "Участник"
    val apple = LocalAppleControls.current
    if (apple != null) apple.Profile(actor.name, role, model::askToDisconnect)
    else Panel {
        Text(actor.name, style = MaterialTheme.typography.titleLarge)
        MutedText(role)
        ActionButton("Выйти из аккаунта", model::askToDisconnect, enabled = !model.busy, style = ActionStyle.Destructive)
    }
}
