package ru.booking.room

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test
import ru.booking.shared.ValidationException
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import javax.imageio.ImageIO

class RoomPhotoValidationTest {
    @Test
    fun `accept JPEG and PNG by their actual content`() {
        for ((format, type) in listOf("jpeg" to "image/jpeg", "png" to "image/png")) {
            val bytes =
                ByteArrayOutputStream().use {
                    ImageIO.write(BufferedImage(20, 10, BufferedImage.TYPE_INT_RGB), format, it)
                    it.toByteArray()
                }
            assertEquals(type, validatePhoto(bytes))
        }
    }

    @Test
    fun `reject empty oversized and non image uploads`() {
        for (bytes in listOf(byteArrayOf(), ByteArray(2 * 1024 * 1024 + 1), "<svg></svg>".toByteArray())) {
            assertThrows(ValidationException::class.java) { validatePhoto(bytes) }
        }
    }
}
