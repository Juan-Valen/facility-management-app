package fi.metropolia.facilitymanagement

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.nfc.NfcAdapter
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext

private tailrec fun Context.activity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.activity()
    else -> null
}

@Composable
internal actual fun NfcReader(onResult: (String?, String?) -> Unit) {
    val context = LocalContext.current
    val result by rememberUpdatedState(onResult)
    DisposableEffect(context) {
        val activity = context.activity()
        val adapter = NfcAdapter.getDefaultAdapter(context)
        var active = true
        var enabled = false
        if (activity == null || adapter?.isEnabled != true) {
            result(null, "Enable NFC on a supported device.")
        } else {
            val flags = NfcAdapter.FLAG_READER_NFC_A or NfcAdapter.FLAG_READER_NFC_B or
                NfcAdapter.FLAG_READER_NFC_V or NfcAdapter.FLAG_READER_SKIP_NDEF_CHECK
            try {
                adapter.enableReaderMode(activity, { tag ->
                    val bytes = tag.id ?: byteArrayOf()
                    // Android reports ISO 15693 identifiers least-significant byte first.
                    val ordered = if ("android.nfc.tech.NfcV" in tag.techList) bytes.reversedArray() else bytes
                    val uid = ordered.joinToString("") { "%02X".format(it) }
                    activity.runOnUiThread {
                        if (active) {
                            active = false
                            if (uid.isEmpty()) result(null, "Tag has no identifier.") else result(uid, null)
                        }
                    }
                }, flags, null)
                enabled = true
            } catch (e: IllegalStateException) {
                result(null, "NFC is unavailable. Try again.")
            }
        }
        onDispose {
            active = false
            if (enabled && activity != null) adapter?.disableReaderMode(activity)
        }
    }
}
