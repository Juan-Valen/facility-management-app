package fi.metropolia.facilitymanagement

import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.w3c.dom.Element

/** Part 12: every English string has a Finnish one with the same placeholders, and the reverse. */
class StringsParityTest {
    private val res = File("src/commonMain/composeResources")

    /** Per-language formats: Finnish dates use day + month number instead of the month name. */
    private val formatKeys = setOf("date_short_format", "today_x_x")

    private fun elements(file: File, tag: String): Map<String, Element> {
        val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file)
        val nodes = doc.getElementsByTagName(tag)
        return (0 until nodes.length).map { nodes.item(it) as Element }.associateBy { it.getAttribute("name") }
    }

    private fun strings(dir: String) = elements(File(res, "$dir/strings.xml"), "string").mapValues { it.value.textContent }
    private fun placeholders(s: String) = Regex("""%(\d)\$[sd]""").findAll(s).map { it.groupValues[1].toInt() }.toSortedSet()

    @Test
    fun finnishHasEveryKeyAndNoExtra() {
        val en = strings("values")
        val fi = strings("values-fi")
        assertTrue(en.size > 300, "found ${en.size} English strings")
        assertEquals(emptySet(), en.keys - fi.keys, "missing in values-fi")
        assertEquals(emptySet(), fi.keys - en.keys, "only in values-fi")
    }

    @Test
    fun placeholdersMatch() {
        val en = strings("values")
        val fi = strings("values-fi")
        for ((key, english) in en) {
            val finnish = fi.getValue(key)
            if (key in formatKeys) {
                assertTrue(placeholders(finnish).all { it in 1..4 }, "$key: $finnish")
            } else {
                assertEquals(placeholders(english), placeholders(finnish), "placeholders differ for $key")
            }
            assertTrue(finnish.isNotBlank(), "$key is blank in Finnish")
        }
    }

    @Test
    fun arraysAndPluralsExistInBothLanguages() {
        for (dir in listOf("values", "values-fi")) {
            val arrays = elements(File(res, "$dir/arrays.xml"), "string-array")
            assertEquals(7, arrays.getValue("weekdays_short").getElementsByTagName("item").length, dir)
            assertEquals(7, arrays.getValue("weekday_initials").getElementsByTagName("item").length, dir)
            assertEquals(12, arrays.getValue("months_short").getElementsByTagName("item").length, dir)
            assertEquals(12, arrays.getValue("months_full").getElementsByTagName("item").length, dir)
            val plurals = elements(File(res, "$dir/plurals.xml"), "plurals")
            val items = plurals.getValue("unread_messages").getElementsByTagName("item")
            val quantities = (0 until items.length).map { (items.item(it) as Element).getAttribute("quantity") }
            assertTrue("one" in quantities && "other" in quantities, dir)
        }
    }

    @Test
    fun noHardCodedEnglishLeftInScreens() {
        // Text("Some words") in a composable bypasses the resources; ViewModels use UiText instead.
        val src = File("src/commonMain/kotlin/fi/metropolia/facilitymanagement")
        val offenders = src.listFiles()!!.filter { it.name.endsWith("Screen.kt") || it.name.endsWith("Dialog.kt") }
            .flatMap { f -> f.readLines().mapIndexedNotNull { i, line ->
                if (Regex("""Text\(\s*"[A-Z][a-z]+ [a-z]""").containsMatchIn(line)) "${f.name}:${i + 1}" else null
            } }
        assertEquals(emptyList(), offenders)
    }
}
