package fi.metropolia.facilitymanagement

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalContext
import com.google.mlkit.vision.codescanner.GmsBarcodeScanning

@Composable
internal actual fun rememberBarcodeScanner(onCode: (String) -> Unit, onProblem: (String) -> Unit): () -> Unit {
    val context = LocalContext.current
    val scanner = remember(context) { GmsBarcodeScanning.getClient(context) }
    val submit by rememberUpdatedState(onCode)
    val problem by rememberUpdatedState(onProblem)
    val messages by rememberUpdatedState(rememberScannerMessages())
    return remember(scanner) {
        var scanning = false
        {
            if (!scanning) {
                scanning = true
                scanner.startScan().addOnCompleteListener { task ->
                    scanning = false
                    if (!task.isCanceled) {
                        val code = if (task.isSuccessful) task.result.rawValue else null
                        if (code.isNullOrBlank()) problem(messages.cameraUnavailable) else submit(code)
                    }
                }
            }
        }
    }
}
