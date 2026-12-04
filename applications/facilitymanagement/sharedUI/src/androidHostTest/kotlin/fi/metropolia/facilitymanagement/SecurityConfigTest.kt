package fi.metropolia.facilitymanagement

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Part 14 guards on the shipped configuration (runs on the JVM, reads the source tree):
 * release builds are HTTPS-only and keep app data out of backups, and no code logs tokens.
 */
class SecurityConfigTest {
    private val app = File("../androidApp/src")

    @Test
    fun releaseNetworkConfigIsHttpsOnly() {
        val release = File(app, "main/res/xml/network_security_config.xml").readText()
        assertTrue("""cleartextTrafficPermitted="false"""" in release)
        assertFalse("""cleartextTrafficPermitted="true"""" in release, "release config allows plain HTTP")
        assertFalse("<domain-config" in release, "release config has HTTP exceptions")
        // Plain HTTP for the local dev server lives only in the debug source set.
        assertTrue(File(app, "debug/res/xml/network_security_config.xml").exists())
    }

    @Test
    fun appDataIsNotBackedUp() {
        val manifest = File(app, "main/AndroidManifest.xml").readText()
        assertTrue("""android:allowBackup="false"""" in manifest)
        assertTrue("""android:dataExtractionRules="@xml/data_extraction_rules"""" in manifest)
        assertFalse("usesCleartextTraffic=\"true\"" in manifest)
    }

    @Test
    fun noLogLineMentionsATokenValue() {
        val roots = listOf(File("src"), File("../sharedLogic/src"), File("../androidApp/src"))
        val logCall = Regex("""(Log\.[diwev]|println|NSLog|slog\.|print)\(""")
        val offenders = roots.flatMap { root ->
            root.walkTopDown().filter { it.isFile && it.extension == "kt" && "Test" !in it.name }.flatMap { f ->
                f.readLines().mapIndexedNotNull { i, line ->
                    // A log call that interpolates something named token/bearer/accessToken.
                    if (logCall.containsMatchIn(line) && Regex("""\$\{?\w*([Tt]oken|[Bb]earer)""").containsMatchIn(line)) {
                        "${f.path}:${i + 1}"
                    } else null
                }
            }.toList()
        }
        assertEquals(emptyList(), offenders)
    }
}
