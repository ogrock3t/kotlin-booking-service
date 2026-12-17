package ru.booking.mobile

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import com.mohamedrejeb.calf.core.LocalPlatformContext
import com.mohamedrejeb.calf.io.readByteArray
import com.mohamedrejeb.calf.picker.FilePickerFileType
import com.mohamedrejeb.calf.picker.rememberFilePickerLauncher
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal expect fun normalizePhoto(bytes: ByteArray): ByteArray
internal expect fun photoBitmap(bytes: ByteArray): ImageBitmap

@Composable
internal fun PhotoGallery(model: BookingViewModel, room: Room) {
    val prepared = model.gallery?.takeIf { it.roomId == room.id }
    val photos = prepared?.photos.orEmpty()
    var working by remember(room.id) { mutableStateOf(false) }
    var localProblem by remember(room.id) { mutableStateOf<String?>(null) }
    val problem = localProblem ?: prepared?.problem
    var confirmDelete by remember(room.id) { mutableStateOf<RoomPhoto?>(null) }
    var fullscreen by rememberSaveable(room.id) { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val context = LocalPlatformContext.current
    val pager = rememberPagerState { photos.size }
    val admin = model.actor?.isAdmin == true
    val loadPhotos: suspend () -> Unit = { model.reloadGallery(room.id); Unit }
    val picker = rememberFilePickerLauncher(type = FilePickerFileType.Image, onResult = { files ->
        val file = files.firstOrNull()
        if (file != null && !working) scope.launch {
            working = true
            localProblem = null
            try {
                val bytes = withContext(Dispatchers.Default) {
                    val original = file.readByteArray(context)
                    if (original.size > 20 * 1024 * 1024) throw ApiFailure("Выберите фотографию меньше 20 МБ.")
                    normalizePhoto(original)
                }
                if (bytes.size > 2 * 1024 * 1024) throw ApiFailure("Не удалось сжать фото до 2 МБ.")
                model.uploadRoomPhoto(room.id, bytes)
                loadPhotos()
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { localProblem = (e as? ApiFailure)?.userMessage ?: "Не удалось прочитать или загрузить фотографию." }
            finally { working = false }
        }
    })
    if (photos.isNotEmpty()) {
        HorizontalPager(pager, Modifier.fillMaxWidth().height(210.dp)) { index ->
            RoomImage(model, room.id, photos[index], Modifier.fillMaxSize().clickable { fullscreen = true })
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween) {
            MutedText("Фото ${pager.currentPage.coerceAtMost(photos.lastIndex) + 1} из ${photos.size}")
            if (admin) ActionButton("Удалить фото", { confirmDelete = photos.getOrNull(pager.currentPage) },
                enabled = !working && !model.busy, style = ActionStyle.Destructive)
        }
    }
    if (admin) {
        ActionButton(if (working) "Загружаем…" else if (photos.size >= 5) "Добавлено 5 фотографий" else "Добавить фото",
            { picker.launch() }, Modifier.fillMaxWidth(), !working && !model.busy && photos.size < 5, ActionStyle.Secondary)
        if (photos.isEmpty()) MutedText("До 5 фотографий. Изображение автоматически уменьшим перед отправкой.")
    }
    problem?.let {
        Notice(it, true)
        ActionButton("Обновить фотографии", { scope.launch {
            working = true
            localProblem = null
            try { model.reloadGallery(room.id) }
            catch (e: CancellationException) { throw e }
            catch (e: ApiFailure) { localProblem = e.userMessage }
            finally { working = false }
        } }, enabled = !working, style = ActionStyle.Plain)
    }
    confirmDelete?.let { photo ->
        val delete = {
            confirmDelete = null
            scope.launch {
                working = true
                localProblem = null
                try { model.deleteRoomPhoto(room.id, photo.id); loadPhotos() }
                catch (e: CancellationException) { throw e }
                catch (e: Exception) { localProblem = (e as? ApiFailure)?.userMessage ?: "Не удалось удалить фото." }
                finally { working = false }
            }
            Unit
        }
        val apple = LocalAppleControls.current
        if (apple != null) apple.Confirm("Удалить фотографию?", "Она исчезнет из галереи аудитории.", "Удалить", destructive = true) {
            if (it == null) confirmDelete = null else delete()
        } else AlertDialog(onDismissRequest = { confirmDelete = null }, title = { Text("Удалить фотографию?") },
            text = { Text("Она исчезнет из галереи аудитории.") },
            confirmButton = { TextButton(delete) { Text("Удалить", color = colors.error) } },
            dismissButton = { TextButton({ confirmDelete = null }) { Text("Отмена") } })
    }
    if (fullscreen && photos.isNotEmpty()) {
        val apple = LocalAppleControls.current
        if (apple != null) apple.Photos(photos.map { model.address.trimEnd('/') + it.url },
            photos.map { model.gallery?.encodedImages?.get(it.id).orEmpty() },
            pager.currentPage.coerceAtMost(photos.lastIndex)) { fullscreen = false }
        else androidx.compose.ui.window.Dialog({ fullscreen = false }, properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)) {
            Box(Modifier.fillMaxSize().background(Color.Black).windowInsetsPadding(WindowInsets.safeDrawing)) {
                val fullPager = rememberPagerState(initialPage = pager.currentPage.coerceAtMost(photos.lastIndex)) { photos.size }
                HorizontalPager(fullPager, Modifier.fillMaxSize()) { index ->
                    RoomImage(model, room.id, photos[index], Modifier.fillMaxSize(), ContentScale.Fit, Color.Black)
                }
                TextButton({ fullscreen = false }, Modifier.align(Alignment.TopEnd),
                    colors = ButtonDefaults.textButtonColors(contentColor = Color.White)) { Text("Закрыть") }
            }
        }
    }
}

@Composable
private fun RoomImage(model: BookingViewModel, room: Long, photo: RoomPhoto, modifier: Modifier, scale: ContentScale = ContentScale.Crop, background: Color? = null) {
    val cached = model.cachedPhoto(room, photo.id)
    var image by remember(room, photo.id, cached) { mutableStateOf(cached) }
    var failed by remember(room, photo.id, cached) { mutableStateOf(cached == null) }
    var attempt by remember { mutableStateOf(0) }
    LaunchedEffect(room, photo.id, attempt) {
        if (image != null && attempt == 0) return@LaunchedEffect
        if (attempt == 0 && model.gallery?.roomId == room) return@LaunchedEffect
        failed = false
        try { image = withContext(Dispatchers.Default) { photoBitmap(model.roomPhoto(room, photo.id)) } }
        catch (e: CancellationException) { throw e }
        catch (_: Exception) { failed = true }
    }
    Box(modifier.background(background ?: colors.surfaceVariant), contentAlignment = Alignment.Center) {
        val bitmap = image
        if (bitmap != null) Image(bitmap, "Фотография аудитории", Modifier.fillMaxSize(), contentScale = scale)
        else if (failed) ActionButton("Повторить загрузку фото", { attempt++ }, style = ActionStyle.Plain)
        else {
            val apple = LocalAppleControls.current
            if (apple != null) apple.Spinner() else CircularProgressIndicator(Modifier.size(24.dp))
        }
    }
}
