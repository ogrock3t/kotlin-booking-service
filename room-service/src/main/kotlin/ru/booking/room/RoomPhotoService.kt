package ru.booking.room

import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import ru.booking.shared.NotFoundException
import ru.booking.shared.ValidationException
import java.io.ByteArrayInputStream
import javax.imageio.ImageIO

data class StoredRoomPhoto(val id: Long, val contentType: String, val content: ByteArray = byteArrayOf())

@Service
class RoomPhotoService(private val jdbc: JdbcTemplate) {
    fun list(roomId: Long): List<StoredRoomPhoto> {
        requireRoom(roomId)
        return jdbc.query(
            "SELECT id, content_type FROM room_photos WHERE room_id = ? ORDER BY id",
            { rs, _ -> StoredRoomPhoto(rs.getLong(1), rs.getString(2)) },
            roomId,
        )
    }

    fun get(
        roomId: Long,
        id: Long,
    ): StoredRoomPhoto =
        jdbc.query(
            "SELECT id, content_type, content FROM room_photos WHERE room_id = ? AND id = ?",
            { rs, _ -> StoredRoomPhoto(rs.getLong(1), rs.getString(2), rs.getBytes(3)) }, roomId, id,
        )
            .firstOrNull() ?: throw NotFoundException("Photo not found")

    @Transactional
    fun upload(
        roomId: Long,
        bytes: ByteArray,
    ): StoredRoomPhoto {
        val type = validatePhoto(bytes)
        val ids = jdbc.queryForList("SELECT id FROM rooms WHERE id = ? FOR UPDATE", Long::class.java, roomId)
        if (ids.isEmpty()) throw NotFoundException("Room not found")
        if ((jdbc.queryForObject("SELECT count(*) FROM room_photos WHERE room_id = ?", Long::class.java, roomId) ?: 0) >= 5) {
            throw ValidationException("Можно добавить не более 5 фотографий. Удалите одну из существующих.")
        }
        val id =
            jdbc.queryForObject(
                "INSERT INTO room_photos(room_id, content_type, content) VALUES (?, ?, ?) RETURNING id",
                Long::class.java,
                roomId,
                type,
                bytes,
            )!!
        return StoredRoomPhoto(id, type)
    }

    fun delete(
        roomId: Long,
        id: Long,
    ) {
        if (jdbc.update("DELETE FROM room_photos WHERE room_id = ? AND id = ?", roomId, id) == 0) {
            throw NotFoundException("Photo not found")
        }
    }

    private fun requireRoom(id: Long) {
        if (jdbc.queryForList(
                "SELECT id FROM rooms WHERE id = ?",
                Long::class.java,
                id,
            ).isEmpty()
        ) {
            throw NotFoundException("Room not found")
        }
    }
}

internal fun validatePhoto(bytes: ByteArray): String {
    if (bytes.isEmpty() || bytes.size > 2 * 1024 * 1024) throw ValidationException("Фото должно быть не больше 2 МБ.")
    ImageIO.createImageInputStream(ByteArrayInputStream(bytes)).use { input ->
        if (input == null) throw ValidationException("Не удалось прочитать изображение.")
        val readers = ImageIO.getImageReaders(input)
        if (!readers.hasNext()) throw ValidationException("Выберите изображение JPEG или PNG.")
        val reader = readers.next()
        try {
            reader.input = input
            val type =
                when (reader.formatName.lowercase()) {
                    "jpeg", "jpg" -> "image/jpeg"
                    "png" -> "image/png"
                    else -> throw ValidationException("Выберите изображение JPEG или PNG.")
                }
            val width = reader.getWidth(0)
            val height = reader.getHeight(0)
            if (width <= 0 || height <= 0 || width.toLong() * height > 20_000_000) {
                throw ValidationException(
                    "Слишком большое разрешение фотографии.",
                )
            }
            if (reader.read(0) == null) throw ValidationException("Изображение повреждено.")
            return type
        } catch (e: java.io.IOException) {
            throw ValidationException("Изображение повреждено.")
        } finally {
            reader.dispose()
        }
    }
}
