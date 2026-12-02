package fi.metropolia.facilitymanagement

import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf

interface IosBarcodeScanner {
    fun scan(reply: BarcodeReply)
}

class BarcodeReply internal constructor(
    private val found: (String) -> Unit,
    private val problem: (String) -> Unit,
) {
    /** [code] = the scanned value; null = the camera scanner couldn't be used. */
    fun complete(code: String?) {
        if (code.isNullOrBlank()) problem(CAMERA_UNAVAILABLE) else found(code)
    }

    /** A photo was picked but no barcode could be read from it. */
    fun noBarcodeInPhoto() = problem(NO_BARCODE_IN_PHOTO)

    /** The user closed the scanner (or camera access is off and Settings was offered): do nothing. */
    fun cancel() = Unit
}

internal val LocalBarcodeScanner = staticCompositionLocalOf<IosBarcodeScanner?> { null }

@Composable
internal actual fun rememberBarcodeScanner(onCode: (String) -> Unit, onProblem: (String) -> Unit): () -> Unit {
    val scanner = LocalBarcodeScanner.current
    return { scanner?.scan(BarcodeReply(onCode, onProblem)) ?: onProblem(CAMERA_UNAVAILABLE) }
}
