package fi.metropolia.facilitymanagement

import androidx.compose.runtime.Composable

/**
 * Returns a function that starts one NFC scan. [onTag] gets the tag's UID (uppercase hex without
 * separators, see NfcTag.formatUid); the reader stops after one read and when this leaves the screen.
 * [onProblem] gets one of the NFC_* messages below (or a platform message) when scanning can't start.
 */
@Composable
internal expect fun rememberNfcScanner(onTag: (String) -> Unit, onProblem: (String) -> Unit): () -> Unit

/** Opens the system NFC settings, or null if the platform has no such screen (iOS). */
@Composable
internal expect fun rememberOpenNfcSettings(): (() -> Unit)?

internal const val NFC_UNAVAILABLE = "This device has no NFC reader. Type the tag below instead."
internal const val NFC_DISABLED = "NFC is turned off. Turn it on in Settings to scan key rings."
internal const val NFC_NOT_ALLOWED =
    "This build can't read NFC (it needs the NFC capability from a paid Apple account). " +
        "Use the Shortcuts NFC automation or type the tag below."
internal const val NFC_READ_FAILED = "Couldn't read the tag. Hold the phone still on the key ring and try again."
