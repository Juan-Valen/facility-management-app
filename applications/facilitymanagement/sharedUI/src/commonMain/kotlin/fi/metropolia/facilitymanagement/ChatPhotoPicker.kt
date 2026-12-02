package fi.metropolia.facilitymanagement

import androidx.compose.runtime.Composable

enum class PhotoSource { Camera, Gallery }

/**
 * Returns a launcher for the platform camera / photo picker.
 * [onPhoto] receives a JPEG of at most 1600 px with metadata (e.g. GPS location) removed.
 * Cancelling calls nothing; [onError] gets a message to show when the photo can't be used.
 */
@Composable
internal expect fun rememberPhotoPicker(onPhoto: (ByteArray) -> Unit, onError: (String) -> Unit): (PhotoSource) -> Unit
