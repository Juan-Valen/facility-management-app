package fi.metropolia.facilitymanagement

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.nfc.NfcAdapter
import android.provider.Settings
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalContext
import fi.metropolia.facilitymanagement.data.NfcTag

private const val READER_FLAGS =
    NfcAdapter.FLAG_READER_NFC_A or NfcAdapter.FLAG_READER_NFC_V or NfcAdapter.FLAG_READER_SKIP_NDEF_CHECK

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

/** Reader mode while scanning: the UID only (no NDEF read), then reader mode is switched off again. */
@Composable
internal actual fun rememberNfcScanner(onTag: (String) -> Unit, onProblem: (String) -> Unit): () -> Unit {
    val context = LocalContext.current
    val activity = remember(context) { context.findActivity() }
    val adapter = remember(context) { NfcAdapter.getDefaultAdapter(context) }
    val deliver by rememberUpdatedState(onTag)
    val problem by rememberUpdatedState(onProblem)

    DisposableEffect(activity, adapter) {
        onDispose { if (activity != null) runCatching { adapter?.disableReaderMode(activity) } }
    }
    return remember(activity, adapter) {
        {
            when {
                adapter == null || activity == null -> problem(NFC_UNAVAILABLE)
                !adapter.isEnabled -> problem(NFC_DISABLED)
                else -> adapter.enableReaderMode(activity, { tag ->
                    // Called on a binder thread: read the id here, update the UI on the main thread.
                    val uid = tag.id?.let(NfcTag::formatUid).orEmpty()
                    activity.runOnUiThread {
                        runCatching { adapter.disableReaderMode(activity) }
                        if (uid.isEmpty()) problem(NFC_READ_FAILED) else deliver(uid)
                    }
                }, READER_FLAGS, null)
            }
        }
    }
}

@Composable
internal actual fun rememberOpenNfcSettings(): (() -> Unit)? {
    val context = LocalContext.current
    return remember(context) {
        {
            try {
                context.startActivity(Intent(Settings.ACTION_NFC_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            } catch (_: ActivityNotFoundException) {
                context.startActivity(Intent(Settings.ACTION_WIRELESS_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
        }
    }
}
