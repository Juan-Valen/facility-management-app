package fi.metropolia.facilitymanagement

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import fi.metropolia.facilitymanagement.data.Dates
import fi.metropolia.facilitymanagement.resources.*
import org.jetbrains.compose.resources.stringArrayResource
import org.jetbrains.compose.resources.stringResource

/**
 * Day and month names in the user's language (part 12). [shortFormat] is the per-language pattern for a short
 * date: %1$s weekday, %2$s month name, %3$s day, %4$s month number ("Mon, Nov 24" / "ma 24.11.").
 * English defaults so code outside composition (and tests) still gets readable labels.
 */
@Immutable
internal data class DateLabels(
    val weekdays: List<String> = listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun"),
    val months: List<String> = listOf("Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec"),
    val shortFormat: String = "%1\$s, %2\$s %3\$s",
    val monthsFull: List<String> = listOf(
        "January", "February", "March", "April", "May", "June", "July", "August", "September", "October", "November", "December",
    ),
) {
    /** "December 2026" / "Joulukuu 2026" for any date in the month. */
    fun monthTitle(iso: String): String = "${monthsFull[iso.substring(5, 7).toInt() - 1]} ${iso.substring(0, 4)}"

    fun weekday(iso: String): String = weekdays[Dates.isoDayOfWeek(Dates.epochOf(iso)) - 1]
    fun month(iso: String): String = months[Dates.fromEpochDay(Dates.epochOf(iso)).month - 1]

    fun shortLabel(iso: String): String {
        val d = Dates.fromEpochDay(Dates.epochOf(iso))
        return format(shortFormat, weekday(iso), months[d.month - 1], d.day.toString(), d.month.toString())
    }

    companion object {
        /** Fills %1$s … %9$s. */
        fun format(pattern: String, vararg args: String): String =
            Regex("""%(\d)\$[sd]""").replace(pattern) { m -> args.getOrNull(m.groupValues[1].toInt() - 1) ?: m.value }
    }
}

@Composable
internal fun rememberDateLabels(): DateLabels {
    val weekdays = stringArrayResource(Res.array.weekdays_short)
    val months = stringArrayResource(Res.array.months_short)
    val format = stringResource(Res.string.date_short_format)
    val monthsFull = stringArrayResource(Res.array.months_full)
    return remember(weekdays, months, format, monthsFull) {
        if (weekdays.size == 7 && months.size == 12 && monthsFull.size == 12) DateLabels(weekdays, months, format, monthsFull) else DateLabels()
    }
}

/** "Mon, Nov 24" / "ma 24.11." */
@Composable
internal fun localShortLabel(iso: String): String = rememberDateLabels().shortLabel(iso)

@Composable
internal fun localWeekday(iso: String): String = rememberDateLabels().weekday(iso)
