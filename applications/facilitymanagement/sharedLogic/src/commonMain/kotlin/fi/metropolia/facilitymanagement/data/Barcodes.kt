package fi.metropolia.facilitymanagement.data

/** One form for barcodes, so the same product matches whatever the scanner or user typed. */
object Barcodes {
    /**
     * Digits-only codes: spaces and dashes are removed, and a 12-digit UPC-A gets a leading 0
     * (the same product as the 13-digit EAN-13). Anything with letters (a product ID such as
     * "prd-7702") is only trimmed and upper-cased.
     */
    fun normalize(raw: String): String {
        val trimmed = raw.trim()
        val compact = trimmed.filterNot { it == ' ' || it == '-' }
        if (compact.isEmpty() || !compact.all { it in '0'..'9' }) return trimmed.uppercase()
        return if (compact.length == 12) "0$compact" else compact
    }

    fun same(a: String, b: String): Boolean = normalize(a) == normalize(b)
}
