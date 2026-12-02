package fi.metropolia.facilitymanagement

import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf

interface IosBarcodeScanner {
    fun scan(reply: BarcodeReply)
}

class BarcodeReply internal constructor(
    private val found: (String) -> Unit,
    private val fallback: () -> Unit
) {
    fun complete(code: String?) {
        if (code.isNullOrBlank()) fallback() else found(code)
    }
}

internal val LocalBarcodeScanner = staticCompositionLocalOf<IosBarcodeScanner?> { null }

@Composable
internal actual fun rememberBarcodeScanner(onCode: (String) -> Unit, onUnavailable: () -> Unit): () -> Unit {
    val scanner = LocalBarcodeScanner.current
    return { scanner?.scan(BarcodeReply(onCode, onUnavailable)) ?: onUnavailable() }
}
