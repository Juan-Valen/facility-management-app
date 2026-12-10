package fi.metropolia.facilitymanagement

import fi.metropolia.facilitymanagement.data.NfcTag
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class NfcTagTest {
    @Test
    fun formatsUidAsUppercaseHexWithoutSeparators() {
        val ntag215 = byteArrayOf(0x04, 0xA2.toByte(), 0x3B, 0x1C, 0x5D, 0x6E, 0x80.toByte())
        assertEquals("04A23B1C5D6E80", NfcTag.formatUid(ntag215))
        assertEquals("00FF", NfcTag.formatUid(byteArrayOf(0, -1)))
        assertEquals("", NfcTag.formatUid(byteArrayOf()))
    }

    @Test
    fun normalizesTypedValues() {
        assertEquals("04A23B1C5D6E80", NfcTag.normalize(" 04:a2:3b-1c 5d6e80 "))
        assertEquals("AAAA", NfcTag.normalize("aaaa"))
        assertNull(NfcTag.normalize(""))
        assertNull(NfcTag.normalize("04A2;DROP"))
        assertNull(NfcTag.normalize("0".repeat(33)))
    }

    @Test
    fun recognisesRealUids() {
        assertTrue(NfcTag.isUid("04A23B1C5D6E80"))
        assertFalse(NfcTag.isUid("AAAA"))
        assertFalse(NfcTag.isUid("04A23B1C5D6E8")) // odd length
        assertFalse(NfcTag.isUid("GGGGGGGG"))
    }

    @Test
    fun readsDeepLinks() {
        assertEquals("04A23B1C5D6E80", NfcTag.fromDeepLink("weclean://nfc?tag=04a23b1c5d6e80"))
        assertEquals("04A23B1C5D6E80", NfcTag.fromDeepLink("weclean://nfc/?src=shortcut&tag=04%3AA2%3A3B%3A1C%3A5D%3A6E%3A80"))
        assertNull(NfcTag.fromDeepLink("weclean://nfc"))
        assertNull(NfcTag.fromDeepLink("weclean://chat?tag=04A2"))
        assertNull(NfcTag.fromDeepLink("https://evil.example/nfc?tag=04A2"))
        assertNull(NfcTag.fromDeepLink("weclean://nfc?tag=<script>"))
    }
}
