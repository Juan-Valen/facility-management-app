package fi.metropolia.facilitymanagement

import fi.metropolia.facilitymanagement.data.remote.retrofit.LocalHostDns
import okhttp3.Dns
import java.net.InetAddress
import java.net.UnknownHostException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class LocalHostDnsTest {
    private val v6 = InetAddress.getByName("fe80::1")
    private val v4 = InetAddress.getByName("192.168.0.10")
    private val asked = mutableListOf<String>()

    private fun dns(failures: Int) = LocalHostDns(attempts = 4, retryDelayMs = 0, system = Dns { host ->
        asked += host
        if (asked.size <= failures) throw UnknownHostException(host) else listOf(v6, v4)
    })

    @Test
    fun retriesLostLookupsPastTheNegativeCacheAndPrefersIpv4() {
        assertEquals(listOf(v4, v6), dns(failures = 2).lookup("mac.local"))
        assertEquals(listOf("mac.local", "Mac.local", "MAc.local"), asked) // a new cache key each time
    }

    @Test
    fun givesUpAfterAttempts() {
        assertFailsWith<UnknownHostException> { dns(failures = 99).lookup("mac.local") }
        assertEquals(4, asked.size)
    }

    @Test
    fun otherHostsAreAskedOnceUnchanged() {
        assertFailsWith<UnknownHostException> { dns(failures = 99).lookup("api.example.com") }
        assertEquals(listOf("api.example.com"), asked)
    }
}
