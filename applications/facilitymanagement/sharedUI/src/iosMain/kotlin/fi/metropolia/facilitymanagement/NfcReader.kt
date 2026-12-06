package fi.metropolia.facilitymanagement

import androidx.compose.runtime.*

interface IosNfcReader {
    fun start(reply: NfcReply)
    fun stop()
}

class NfcReply internal constructor(private val result: (String?, String?) -> Unit) {
    fun finish(id: String?, message: String?) = result(id, message)
}

internal val LocalNfcReader = staticCompositionLocalOf<IosNfcReader?> { null }

@Composable
internal actual fun NfcReader(onResult: (String?, String?) -> Unit) {
    val reader = LocalNfcReader.current
    val result by rememberUpdatedState(onResult)
    DisposableEffect(reader) {
        if (reader == null) result(null, "NFC unavailable.") else reader.start(NfcReply { id, message -> result(id, message) })
        onDispose { reader?.stop() }
    }
}
