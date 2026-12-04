package fi.metropolia.facilitymanagement

import fi.metropolia.facilitymanagement.resources.*
import org.jetbrains.compose.resources.stringResource
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.staticCompositionLocalOf
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.usePinned
import platform.Foundation.NSData
import platform.posix.memcpy

/** Implemented in Swift (ContentView.swift → ChatPhotoPicker): PHPicker for the gallery, UIImagePickerController for the camera. */
interface IosPhotoPicker {
    fun pick(camera: Boolean, reply: PhotoReply)
}

class PhotoReply internal constructor(
    private val found: (ByteArray) -> Unit,
    private val failed: () -> Unit,
) {
    /** [jpeg]: the resized JPEG, or null if the photo couldn't be read. */
    fun complete(jpeg: NSData?) {
        val bytes = jpeg?.toByteArray()
        if (bytes == null || bytes.isEmpty()) failed() else found(bytes)
    }

    /** The user closed the picker without choosing. */
    fun cancel() = Unit
}

internal val LocalPhotoPicker = staticCompositionLocalOf<IosPhotoPicker?> { null }

@Composable
internal actual fun rememberPhotoPicker(onPhoto: (ByteArray) -> Unit, onError: (String) -> Unit): (PhotoSource) -> Unit {
    val picker = LocalPhotoPicker.current
    val deliver by rememberUpdatedState(onPhoto)
    val fail by rememberUpdatedState(onError)
    val unavailable = stringResource(Res.string.photos_not_available)
    val openFailed = stringResource(Res.string.couldn_t_open_that_photo)
    return remember(picker, unavailable, openFailed) {
        { source: PhotoSource ->
            if (picker == null) fail(unavailable)
            else picker.pick(source == PhotoSource.Camera, PhotoReply({ deliver(it) }, { fail(openFailed) }))
        }
    }
}

@OptIn(ExperimentalForeignApi::class)
private fun NSData.toByteArray(): ByteArray {
    val size = length.toInt()
    val out = ByteArray(size)
    if (size > 0) out.usePinned { memcpy(it.addressOf(0), bytes, length) }
    return out
}
