package fi.metropolia.facilitymanagement

import fi.metropolia.facilitymanagement.resources.*
import org.jetbrains.compose.resources.stringResource
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import fi.metropolia.facilitymanagement.data.Dates
import fi.metropolia.facilitymanagement.data.DayValue
import fi.metropolia.facilitymanagement.data.NamedQuantity

// Small hand-made charts for the dashboard. Single series each: no legend (the card title names it), one
// validated hue (WeColors.Chart), thin bars with 4 dp rounded ends on the baseline, a recessive baseline,
// values labelled selectively (the largest and today's; tap any bar for its value), and the whole series
// readable by TalkBack / VoiceOver as one sentence. Text stays in text colors, never the bar color.

/** Bar per day (oldest → today). [unit] e.g. "tasks". */
@Composable
internal fun DayBarChart(days: List<DayValue>, unit: String, title: String, modifier: Modifier = Modifier) {
    var selected by remember(days) { mutableStateOf<Int?>(null) }
    val dateLabels = rememberDateLabels()
    val max = (days.maxOfOrNull { it.value } ?: 0).coerceAtLeast(1)
    val peak = days.indices.maxByOrNull { days[it].value }?.takeIf { days[it].value > 0 }
    val summary = "$title: " + days.joinToString { "${dateLabels.weekday(it.date)} ${it.value}" } + " $unit"
    val chartColor = WeColors.Chart
    val baseline = WeColors.Border

    Column(modifier.fillMaxWidth().clearAndSetSemantics { contentDescription = summary }) {
        Row(Modifier.fillMaxWidth().height(132.dp), verticalAlignment = Alignment.Bottom) {
            days.forEachIndexed { i, d ->
                val isToday = i == days.lastIndex
                val labelled = i == selected || i == peak || isToday
                Column(
                    Modifier.weight(1f).fillMaxHeight().clickable { selected = if (selected == i) null else i },
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Bottom,
                ) {
                    Text(
                        if (labelled) "${d.value}" else "", color = WeColors.Ink, fontSize = 11.sp,
                        fontWeight = if (i == selected) FontWeight.Bold else FontWeight.Normal,
                    )
                    val fraction = d.value.toFloat() / max
                    Canvas(Modifier.width(18.dp).height((104 * fraction).coerceAtLeast(if (d.value > 0) 3f else 0f).dp)) {
                        drawTopRoundedBar(chartColor)
                    }
                }
            }
        }
        Canvas(Modifier.fillMaxWidth().height(1.dp)) { drawRect(baseline) }
        Row(Modifier.fillMaxWidth().padding(top = 4.dp)) {
            days.forEachIndexed { i, d ->
                Text(
                    if (i == days.lastIndex) stringResource(Res.string.today) else dateLabels.weekday(d.date),
                    color = if (i == days.lastIndex) WeColors.Ink else WeColors.Muted, fontSize = 11.sp,
                    fontWeight = if (i == days.lastIndex) FontWeight.SemiBold else FontWeight.Normal,
                    textAlign = TextAlign.Center, modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

/** Rounded top, square bottom: the data end is rounded, the baseline end isn't. */
private fun DrawScope.drawTopRoundedBar(color: androidx.compose.ui.graphics.Color) {
    val r = minOf(4.dp.toPx(), size.width / 2, size.height)
    val path = Path().apply {
        addRoundRect(androidx.compose.ui.geometry.RoundRect(0f, 0f, size.width, size.height,
            topLeftCornerRadius = CornerRadius(r, r), topRightCornerRadius = CornerRadius(r, r)))
    }
    drawPath(path, color)
}

/** Ranked horizontal bars ("most used"): name, bar, value at the bar's end. */
@Composable
internal fun RankedBars(items: List<NamedQuantity>, unit: String, modifier: Modifier = Modifier) {
    val max = (items.maxOfOrNull { it.quantity } ?: 0).coerceAtLeast(1)
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        items.forEach { item ->
            Column(Modifier.fillMaxWidth().clearAndSetSemantics { contentDescription = "${item.name}: ${item.quantity} $unit" }) {
                Text(item.name, color = WeColors.Ink, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(4.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.weight(1f).height(10.dp)) {
                        Box(
                            Modifier.fillMaxWidth(item.quantity.toFloat() / max).fillMaxHeight()
                                .clip(RoundedCornerShape(topEnd = 4.dp, bottomEnd = 4.dp)).background(WeColors.Chart)
                        )
                    }
                    Text("${item.quantity}", color = WeColors.Ink, fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
                        textAlign = TextAlign.End, modifier = Modifier.width(40.dp))
                }
            }
        }
    }
}

/** The same numbers as a plain table (the charts' "table view"). */
@Composable
internal fun ValueTable(rows: List<Pair<String, String>>, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth()) {
        rows.forEach { (label, value) ->
            Row(Modifier.fillMaxWidth().heightIn(min = 32.dp).semantics(mergeDescendants = true) {}, verticalAlignment = Alignment.CenterVertically) {
                Text(label, color = WeColors.Muted, fontSize = 13.sp, modifier = Modifier.weight(1f))
                Text(value, color = WeColors.Ink, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

