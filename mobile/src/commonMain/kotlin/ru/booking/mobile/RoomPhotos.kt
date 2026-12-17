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
    var photos by remember(room.id) { mutableStateOf<List<RoomPhoto>>(emptyList()) }
    var loading by remember(room.id) { mutableStateOf(true) }
    var working by remember(room.id) { mutableStateOf(false) }
    var problem by remember(room.id) { mutableStateOf<String?>(null) }
    var refresh by remember(room.id) { mutableStateOf(0) }
    var confirmDelete by remember(room.id) { mutableStateOf<RoomPhoto?>(null) }
    var fullscreen by rememberSaveable(room.id) { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val context = LocalPlatformContext.current
    val pager = rememberPagerState { photos.size }
    val admin = model.actor?.isAdmin == true
    LaunchedEffect(room.id, refresh) {
        loading = true
        try { photos = model.roomPhotos(room.id) }
        catch (e: CancellationException) { throw e }
        catch (e: Exception) { problem = (e as? ApiFailure)?.userMessage ?: "Не удалось загрузить фотографии." }
        finally { loading = false }
    }
    val picker = rememberFilePickerLauncher(type = FilePickerFileType.Image, onResult = { files ->
        val file = files.firstOrNull()
        if (file != null && !working) scope.launch {
            working = true
            problem = null
            try {
                val bytes = withContext(Dispatchers.Default) {
                    val original = file.readByteArray(context)
                    if (original.size > 20 * 1024 * 1024) throw ApiFailure("Выберите фотографию меньше 20 МБ.")
                    normalizePhoto(original)
                }
                if (bytes.size > 2 * 1024 * 1024) throw ApiFailure("Не удалось сжать фото до 2 МБ.")
                model.uploadRoomPhoto(room.id, bytes)
                refresh++
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { problem = (e as? ApiFailure)?.userMessage ?: "Не удалось прочитать или загрузить фотографию." }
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
            if (admin) TextButton({ confirmDelete = photos.getOrNull(pager.currentPage) }, enabled = !working && !model.busy) {
                Text("Удалить фото", color = colors.error)
            }
        }
    }
    if (admin) {
        OutlinedButton({ picker.launch() }, Modifier.fillMaxWidth(), enabled = !loading && !working && !model.busy && photos.size < 5) {
            Text(if (working) "Загружаем…" else if (photos.size >= 5) "Добавлено 5 фотографий" else "Добавить фото")
        }
        if (photos.isEmpty() && !loading) MutedText("До 5 фотографий. Изображение автоматически уменьшим перед отправкой.")
    }
    problem?.let {
        Notice(it, true)
        TextButton({ problem = null; refresh++ }, enabled = !working) { Text("Обновить фотографии") }
    }
    confirmDelete?.let { photo ->
        AlertDialog(onDismissRequest = { confirmDelete = null }, title = { Text("Удалить фотографию?") },
            text = { Text("Она исчезнет из галереи аудитории.") },
            confirmButton = { TextButton({
                confirmDelete = null
                scope.launch {
                    working = true
                    problem = null
                    try { model.deleteRoomPhoto(room.id, photo.id); refresh++ }
                    catch (e: CancellationException) { throw e }
                    catch (e: Exception) { problem = (e as? ApiFailure)?.userMessage ?: "Не удалось удалить фото." }
                    finally { working = false }
                }
            }) { Text("Удалить", color = colors.error) } },
            dismissButton = { TextButton({ confirmDelete = null }) { Text("Отмена") } })
    }
    if (fullscreen && photos.isNotEmpty()) {
        androidx.compose.ui.window.Dialog({ fullscreen = false }, properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)) {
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
    var image by remember(room, photo.id) { mutableStateOf<ImageBitmap?>(null) }
    var failed by remember(room, photo.id) { mutableStateOf(false) }
    var attempt by remember { mutableStateOf(0) }
    LaunchedEffect(room, photo.id, attempt) {
        failed = false
        try { image = withContext(Dispatchers.Default) { photoBitmap(model.roomPhoto(room, photo.id)) } }
        catch (e: CancellationException) { throw e }
        catch (_: Exception) { failed = true }
    }
    Box(modifier.background(background ?: colors.surfaceVariant), contentAlignment = Alignment.Center) {
        val bitmap = image
        if (bitmap != null) Image(bitmap, "Фотография аудитории", Modifier.fillMaxSize(), contentScale = scale)
        else if (failed) TextButton({ attempt++ }) { Text("Повторить загрузку фото") }
        else {
            val apple = LocalAppleControls.current
            if (apple != null) apple.Spinner() else CircularProgressIndicator(Modifier.size(24.dp))
        }
    }
}
