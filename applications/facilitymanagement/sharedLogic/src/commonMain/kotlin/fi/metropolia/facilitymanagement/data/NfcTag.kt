package fi.metropolia.facilitymanagement.data

/**
 * NFC key ring tags (NTAG215). The app only reads the tag's UID and shows it as
 * uppercase hex without separators, e.g. `04A23B1C5D6E80`.
 */
object NfcTag {
    /** Deep link used by the iOS Shortcuts "NFC" automation fallback: `weclean://nfc?tag=<UID>`. */
    const val DEEP_LINK_SCHEME = "weclean"
    const val DEEP_LINK_HOST = "nfc"

    private const val HEX = "0123456789ABCDEF"

    fun formatUid(bytes: ByteArray): String = buildString(bytes.size * 2) {
        for (b in bytes) {
            val v = b.toInt() and 0xFF
            append(HEX[v ushr 4])
            append(HEX[v and 0x0F])
        }
    }

    /**
     * Cleans a typed or linked tag value: removes spaces, ':' and '-', uppercases.
     * Returns null if it isn't 1–32 letters/digits (older tags in the database use values like "AAAA").
     */
    fun normalize(raw: String): String? {
        val cleaned = raw.trim().filterNot { it == ':' || it == '-' || it == ' ' }.uppercase()
        return cleaned.takeIf { it.length in 1..32 && it.all { c -> c in '0'..'9' || c in 'A'..'Z' } }
    }

    /** true for a real tag UID (4–16 hex bytes), which is what can be registered to a key set. */
    fun isUid(value: String): Boolean = value.length in 8..32 && value.length % 2 == 0 && value.all { it in HEX }

    /** The tag from `weclean://nfc?tag=04A23B1C5D6E80`, or null if [url] isn't such a link. */
    fun fromDeepLink(url: String): String? {
        val prefix = "$DEEP_LINK_SCHEME://$DEEP_LINK_HOST"
        if (!url.startsWith(prefix, ignoreCase = true)) return null
        val rest = url.substring(prefix.length).removePrefix("/")
        if (!rest.startsWith("?")) return null
        val value = rest.substring(1).split('&')
            .map { it.substringBefore('=') to it.substringAfter('=', "") }
            .firstOrNull { it.first == "tag" }?.second ?: return null
        return normalize(percentDecode(value))
    }

    private fun percentDecode(s: String): String {
        if ('%' !in s) return s
        val out = StringBuilder()
        var i = 0
        while (i < s.length) {
            val c = s[i]
            if (c == '%' && i + 2 < s.length) {
                val code = s.substring(i + 1, i + 3).toIntOrNull(16)
                if (code != null) {
                    out.append(code.toChar()); i += 3; continue
                }
            }
            out.append(c); i++
        }
        return out.toString()
    }
}
