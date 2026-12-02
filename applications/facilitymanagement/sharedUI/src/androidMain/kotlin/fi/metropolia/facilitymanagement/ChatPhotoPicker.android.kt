package fi.metropolia.facilitymanagement

import android.content.ActivityNotFoundException
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import kotlin.math.max

private const val MAX_SIDE = 1600
private const val JPEG_QUALITY = 80

/** Gallery: system photo picker (no permission needed). Camera: the camera app writes to a private cache file. */
@Composable
internal actual fun rememberPhotoPicker(onPhoto: (ByteArray) -> Unit, onError: (String) -> Unit): (PhotoSource) -> Unit {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val deliver by rememberUpdatedState(onPhoto)
    val fail by rememberUpdatedState(onError)
    // Survives the activity being recreated while the camera app is open.
    var cameraUri by rememberSaveable { mutableStateOf<String?>(null) }

    fun process(uri: Uri, deleteAfter: Boolean) {
        scope.launch {
            val jpeg = withContext(Dispatchers.IO) {
                runCatching { compressPhoto(context, uri) }.getOrNull()
                    .also { if (deleteAfter) runCatching { context.contentResolver.delete(uri, null, null) } }
            }
            if (jpeg != null) deliver(jpeg) else fail("Couldn't open that photo")
        }
    }

    val gallery = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) process(uri, deleteAfter = false)
    }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { saved ->
        val uri = cameraUri?.let(Uri::parse) ?: return@rememberLauncherForActivityResult
        cameraUri = null
        if (saved) process(uri, deleteAfter = true) else runCatching { context.contentResolver.delete(uri, null, null) }
    }

    return remember(gallery, camera, context) {
        { source: PhotoSource ->
            try {
                when (source) {
                    PhotoSource.Gallery -> gallery.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                    PhotoSource.Camera -> {
                        val uri = newCameraUri(context)
                        cameraUri = uri.toString()
                        camera.launch(uri)
                    }
                }
            } catch (e: ActivityNotFoundException) {
                fail(if (source == PhotoSource.Camera) "No camera app found" else "No photo picker found")
            }
        }
    }
}

/** Matches the FileProvider declared in androidApp's manifest (res/xml/chat_photo_paths.xml). */
private fun newCameraUri(context: Context): Uri {
    val dir = File(context.cacheDir, "chat_photos").apply { mkdirs() }
    val file = File.createTempFile("photo_", ".jpg", dir)
    return FileProvider.getUriForFile(context, "${context.packageName}.chatphotos", file)
}

/**
 * Decodes at a reduced size, turns the photo upright (EXIF orientation), scales it to [MAX_SIDE]
 * and re-encodes as JPEG. Re-encoding drops all EXIF metadata, including GPS location.
 */
private fun compressPhoto(context: Context, uri: Uri): ByteArray {
    val resolver = context.contentResolver
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    resolver.openInputStream(uri).use { BitmapFactory.decodeStream(requireNotNull(it), null, bounds) }
    require(bounds.outWidth > 0 && bounds.outHeight > 0) { "Not an image" }

    var sample = 1
    while (max(bounds.outWidth, bounds.outHeight) / (sample * 2) >= MAX_SIDE) sample *= 2
    val decoded = resolver.openInputStream(uri).use {
        BitmapFactory.decodeStream(requireNotNull(it), null, BitmapFactory.Options().apply { inSampleSize = sample })
    } ?: error("Not an image")

    val rotation = runCatching {
        resolver.openInputStream(uri).use { stream ->
            when (ExifInterface(requireNotNull(stream)).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
                ExifInterface.ORIENTATION_ROTATE_90 -> 90f
                ExifInterface.ORIENTATION_ROTATE_180 -> 180f
                ExifInterface.ORIENTATION_ROTATE_270 -> 270f
                else -> 0f
            }
        }
    }.getOrDefault(0f)

    val scale = MAX_SIDE.toFloat() / max(decoded.width, decoded.height)
    val matrix = Matrix().apply {
        if (scale < 1f) postScale(scale, scale)
        if (rotation != 0f) postRotate(rotation)
    }
    val upright = if (matrix.isIdentity) decoded else Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, matrix, true)
    return ByteArrayOutputStream().use { out ->
        upright.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, out)
        if (upright !== decoded) upright.recycle()
        decoded.recycle()
        out.toByteArray()
    }
}
