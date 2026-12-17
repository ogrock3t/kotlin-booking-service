@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class, kotlinx.cinterop.BetaInteropApi::class)
package ru.booking.mobile

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import kotlinx.cinterop.*
import org.jetbrains.skia.Image
import platform.Foundation.*
import platform.UIKit.*
import platform.CoreGraphics.*
import platform.posix.memcpy

internal actual fun photoBitmap(bytes: ByteArray): ImageBitmap = Image.makeFromEncoded(bytes).toComposeImageBitmap()

internal actual fun normalizePhoto(bytes: ByteArray): ByteArray {
    require(bytes.isNotEmpty())
    val data = bytes.usePinned { NSData.create(bytes = it.addressOf(0), length = bytes.size.toULong()) }
    val image = requireNotNull(UIImage.imageWithData(data))
    val (width, height) = image.size.useContents { width to height }
    require(width > 0 && height > 0)
    val ratio = minOf(1.0, 1600.0 / maxOf(width, height))
    val size = CGSizeMake(width * ratio, height * ratio)
    UIGraphicsBeginImageContextWithOptions(size, true, 1.0)
    val resized = try {
        image.drawInRect(CGRectMake(0.0, 0.0, width * ratio, height * ratio))
        requireNotNull(UIGraphicsGetImageFromCurrentImageContext())
    } finally { UIGraphicsEndImageContext() }
    val jpeg = requireNotNull(UIImageJPEGRepresentation(resized, 0.82))
    return ByteArray(jpeg.length.toInt()).apply { usePinned { memcpy(it.addressOf(0), jpeg.bytes, jpeg.length) } }
}
