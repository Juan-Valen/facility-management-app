package fi.metropolia.facilitymanagement

import fi.metropolia.facilitymanagement.resources.*
import org.jetbrains.compose.resources.stringResource
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import fi.metropolia.facilitymanagement.data.NfcTag
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.usePinned
import platform.CoreNFC.NFCPollingISO14443
import platform.CoreNFC.NFCPollingISO15693
import platform.CoreNFC.NFCReaderSessionInvalidationErrorFirstNDEFTagRead
import platform.CoreNFC.NFCReaderSessionInvalidationErrorUserCanceled
import platform.CoreNFC.NFCTagProtocol
import platform.CoreNFC.NFCTagReaderSession
import platform.CoreNFC.NFCTagReaderSessionDelegateProtocol
import platform.Foundation.NSData
import platform.Foundation.NSError
import platform.darwin.NSObject
import platform.darwin.dispatch_async
import platform.darwin.dispatch_get_main_queue
import platform.posix.memcpy

/**
 * CoreNFC tag reader (ISO 14443 for NTAG/MiFare, ISO 15693). Needs the
 * "com.apple.developer.nfc.readersession.formats" entitlement, which a free Apple team can't sign:
 * without it the session ends with an error and the user is told to use the Shortcuts fallback
 * (weclean://nfc?tag=<UID>). See iosApp/iosApp/NFC.entitlements.example.
 */
@Composable
internal actual fun rememberNfcScanner(onTag: (String) -> Unit, onProblem: (String) -> Unit): () -> Unit {
    val deliver by rememberUpdatedState(onTag)
    val problem by rememberUpdatedState(onProblem)
    val texts = NfcSheetTexts(
        stringResource(Res.string.nfc_ios_hold_near), stringResource(Res.string.nfc_ios_unsupported_tag), stringResource(Res.string.nfc_ios_read),
    )
    val reader = remember { IosNfcReader() }
    reader.texts = texts
    DisposableEffect(reader) { onDispose { reader.stop() } }
    return remember(reader) {
        {
            if (!NFCTagReaderSession.readingAvailable) problem(NFC_UNAVAILABLE)
            else reader.start(onTag = { deliver(it) }, onProblem = { problem(it) })
        }
    }
}

@Composable
internal actual fun rememberOpenNfcSettings(): (() -> Unit)? = null

private class IosNfcReader {
    private var session: NFCTagReaderSession? = null
    private var delegate: TagDelegate? = null // CoreNFC keeps the delegate weakly
    var texts = NfcSheetTexts()

    fun start(onTag: (String) -> Unit, onProblem: (String) -> Unit) {
        stop()
        val d = TagDelegate(onTag, onProblem, texts)
        val s = NFCTagReaderSession(pollingOption = NFCPollingISO14443 or NFCPollingISO15693, delegate = d, queue = null)
        s.alertMessage = texts.hold
        delegate = d
        session = s
        s.beginSession()
    }

    fun stop() {
        session?.invalidateSession()
        session = null
        delegate = null
    }
}

private class TagDelegate(
    private val onTag: (String) -> Unit,
    private val onProblem: (String) -> Unit,
    private val texts: NfcSheetTexts,
) : NSObject(), NFCTagReaderSessionDelegateProtocol {
    private var done = false

    override fun tagReaderSessionDidBecomeActive(session: NFCTagReaderSession) = Unit

    override fun tagReaderSession(session: NFCTagReaderSession, didInvalidateWithError: NSError) {
        if (done) return
        done = true
        val code = didInvalidateWithError.code
        if (code == NFCReaderSessionInvalidationErrorUserCanceled || code == NFCReaderSessionInvalidationErrorFirstNDEFTagRead) return
        // Missing entitlement (free Apple team) and similar setup errors: explain the fallback.
        val message = if (didInvalidateWithError.localizedDescription.contains("entitlement", ignoreCase = true)) NFC_NOT_ALLOWED
        else NFC_READ_FAILED
        onMain { onProblem(message) }
    }

    override fun tagReaderSession(session: NFCTagReaderSession, didDetectTags: List<*>) {
        val tag = didDetectTags.firstOrNull() as? NFCTagProtocol ?: return
        session.connectToTag(tag) { error ->
            if (error != null) {
                session.restartPolling()
                return@connectToTag
            }
            val id = tag.asNFCMiFareTag()?.identifier ?: tag.asNFCISO15693Tag()?.identifier
            if (id == null || id.length.toInt() == 0) {
                session.invalidateSessionWithErrorMessage(texts.unsupported)
                return@connectToTag
            }
            done = true
            session.alertMessage = texts.read
            session.invalidateSession()
            val uid = NfcTag.formatUid(id.toByteArray())
            onMain { onTag(uid) }
        }
    }
}

/** Texts on the system NFC sheet, in the user's language. */
private data class NfcSheetTexts(
    val hold: String = "Hold the top of your iPhone near the key ring tag.",
    val unsupported: String = "This tag type isn't supported.",
    val read: String = "Key ring read.",
)

private fun onMain(block: () -> Unit) = dispatch_async(dispatch_get_main_queue()) { block() }

@OptIn(ExperimentalForeignApi::class)
private fun NSData.toByteArray(): ByteArray {
    val size = length.toInt()
    val out = ByteArray(size)
    if (size > 0) out.usePinned { memcpy(it.addressOf(0), bytes, length) }
    return out
}
