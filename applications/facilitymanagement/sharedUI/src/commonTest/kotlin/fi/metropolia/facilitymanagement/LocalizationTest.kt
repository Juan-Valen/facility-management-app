package fi.metropolia.facilitymanagement

import fi.metropolia.facilitymanagement.resources.*
import kotlin.test.Test
import kotlin.test.assertEquals

class LocalizationTest {
    private val finnish = DateLabels(
        weekdays = listOf("ma", "ti", "ke", "to", "pe", "la", "su"),
        months = listOf("tammi", "helmi", "maalis", "huhti", "touko", "kesä", "heinä", "elo", "syys", "loka", "marras", "joulu"),
        shortFormat = "%1\$s %3\$s.%4\$s.",
    )

    @Test
    fun englishShortLabel() {
        assertEquals("Mon, Nov 24", DateLabels().shortLabel("2025-11-24"))
        assertEquals("Sun", DateLabels().weekday("2025-11-30"))
    }

    @Test
    fun finnishShortLabelUsesDayDotMonth() {
        assertEquals("ma 24.11.", finnish.shortLabel("2025-11-24"))
        assertEquals("su", finnish.weekday("2025-11-30"))
        assertEquals("marras", finnish.month("2025-11-24"))
        assertEquals("November 2025", DateLabels().monthTitle("2025-11-24"))
    }

    @Test
    fun formatFillsNumberedArguments() {
        assertEquals("b a", DateLabels.format("%2\$s %1\$s", "a", "b"))
        assertEquals("x %3\$s", DateLabels.format("x %3\$s", "a"))
    }

    @Test
    fun chatDayLabelsUseTheGivenLanguage() {
        val labels = ChatLabels(today = "Tänään", yesterday = "Eilen", dates = finnish)
        val day = 24L * 60 * 60 * 1000
        val now = 20_000L * day + 12 * 60 * 60 * 1000
        assertEquals("Tänään", ChatTime.dayLabel(now, now, labels))
        assertEquals("Eilen", ChatTime.dayLabel(now - day, now, labels))
    }

    @Test
    fun uiTextKeepsKeyAndArguments() {
        val t = text(Res.string.order_placed_x_x, "O-1", 3)
        assertEquals(UiText.Res(Res.string.order_placed_x_x, listOf("O-1", 3)), t)
        assertEquals("order_placed_x_x", (t as UiText.Res).key)
        assertEquals(UiText.Raw("boom"), reason(IllegalStateException("boom")))
        assertEquals(text(Res.string.try_again), reason(IllegalStateException("")))
        assertEquals(text(Res.string.action_failed), null.messageOr(text(Res.string.action_failed)))
    }
}
