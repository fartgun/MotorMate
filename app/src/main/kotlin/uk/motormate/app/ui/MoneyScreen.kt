package uk.motormate.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import uk.motormate.app.domain.CarView
import uk.motormate.core.CostKind
import uk.motormate.core.Costs
import uk.motormate.core.EntryType
import uk.motormate.core.FuelSummary
import uk.motormate.core.Tank
import uk.motormate.core.TrueCost
import uk.motormate.core.litres
import uk.motormate.core.milesText
import uk.motormate.core.parsePounds
import uk.motormate.core.pounds
import uk.motormate.core.uk
import java.util.Locale
import kotlin.math.max

private enum class Period(val label: String, val days: Long?) { ALL("Since you've had it", null), YEAR("Last 12 months", 365), QUARTER("Last 3 months", 91) }

fun perMileText(pence: Double): String = String.format(Locale.UK, "%.1fp", pence)
private fun mpgText(mpg: Double) = String.format(Locale.UK, "%.1f mpg", mpg)

@Composable
fun MoneyScreen(model: AppViewModel, car: CarView, go: (String) -> Unit, back: () -> Unit) {
    var period by rememberSaveable { mutableStateOf(Period.ALL) }
    Page("What it costs", back) {
        Choice(Period.entries, period, { it.label }) { period = it }
        val cost = car.trueCost(period.days)
        if (cost == null) Faded("No costs logged yet. Add a price to a fill-up, part, job, MOT, tax or insurance and it counts here.") else CostTable(cost, car)

        Heading("Fuel")
        val f = car.fuel
        if (f.averageMpg != null) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                Figure(mpgText(f.averageMpg!!), "average")
                f.pencePerLitre?.let { Figure(perMileText(it), "a litre, last time") }
            }
        }
        f.drop?.let { DropWarning(car, it, go) }
        if (f.tanks.size > 1) MpgChart(f.tanks.takeLast(12), f.averageMpg)
        f.missing?.let { Faded(it) }
        Column {
            f.tanks.asReversed().take(12).forEach { t ->
                LineItem(
                    "${milesText(t.miles)} on ${litres(t.ml)}", t.doubt ?: "Up to ${t.to.date.uk()}", { go(Routes.entry(t.to.id)) },
                    trailing = String.format(Locale.UK, "%.1f mpg", t.mpg),
                )
                Rule()
            }
        }
        BigButton("Log a fill-up") { go(Routes.add(EntryType.FUEL)) }
        QuietButton("Find cheaper fuel nearby") { go(Routes.PRICES) }

        val work = car.workMiles(30)
        val perMile = car.trueCost()?.pencePerMile
        if (work > 0) {
            Heading("Work miles")
            Text(
                "You drove ${milesText(work)} for work in the last 30 days." +
                    if (perMile != null) " At ${perMileText(perMile)} a mile, that cost the car about ${pounds((work * perMile).toInt())}." else "",
            )
            Faded("Whether the pay covers it is a question for your work app. Give it this cost per mile.")
        }

        Heading("What it's worth")
        Worth(model, car, go)
    }
}

@Composable
private fun CostTable(c: TrueCost, car: CarView) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        c.pencePerMile?.let { Figure(perMileText(it), "a mile") }
        c.perMonth?.let { Figure(pounds(it), "a month") }
        Figure(pounds(c.total), "since ${c.from.uk()}")
    }
    Column {
        CostRow("", "Total", "A month", "A mile", head = true)
        c.lines.forEach { l ->
            CostRow(l.kind.label, pounds(l.pence), l.perMonth?.let(::pounds) ?: "-", l.perMile?.let(::perMileText) ?: "-")
            Rule()
        }
    }
    val notes = listOfNotNull(
        "What you paid for the car isn't counted" + if (car.value == null) ". Add what it's worth below to count the value it has lost." else ", but the value it has lost is.",
        if (c.lines.any { it.kind == CostKind.INSURANCE || it.kind == CostKind.TAX || it.kind == CostKind.MOT }) "Insurance, tax and MOT count day by day over the time they cover." else null,
        when {
            c.miles == null -> "Cost per mile needs an odometer reading."
            c.pencePerMile == null -> "Cost per mile appears after ${milesText(Costs.MIN_MILES)}. There are ${milesText(c.miles!!)} so far."
            c.milesFrom != null && c.milesFrom!! > c.from -> "Cost per mile covers ${milesText(c.miles!!)} since ${c.milesFrom!!.uk()}, your first odometer reading."
            else -> "Over about ${milesText(c.miles!!)}."
        },
        if (c.perMonth == null) "Cost per month appears after four weeks." else null,
    )
    Faded(notes.joinToString(" "))
}

@Composable
private fun CostRow(a: String, b: String, c: String, d: String, head: Boolean = false) = Row(Modifier.fillMaxWidth().padding(vertical = if (head) 2.dp else 9.dp)) {
    val style = if (head) MaterialTheme.typography.bodySmall else MaterialTheme.typography.bodyMedium
    Text(a, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
    listOf(b, c, d).forEach { Text(it, Modifier.width(80.dp), style = style, color = if (head) LocalPalette.current.faded else LocalPalette.current.ink, textAlign = TextAlign.End) }
}

@Composable
private fun DropWarning(car: CarView, d: FuelSummary.Drop, go: (String) -> Unit) {
    val clues = car.fuelClues(d.tank)
    Warning("The last tank did ${mpgText(d.tank.mpg)}, ${d.percent}% below your usual ${mpgText(d.usual)}.") {
        if (clues.isEmpty()) Faded("Nothing on the timeline stands out. Check the tyre pressures, and see whether the next tank is the same.")
        else {
            Faded("Worth a look, from the same time. One of these may have nothing to do with it.")
            clues.take(4).forEach { m -> LineItem(m.title, m.date.uk(), { go(Routes.entry(m.id)) }) }
        }
    }
}

@Composable
private fun MpgChart(tanks: List<Tank>, average: Double?) {
    val p = LocalPalette.current
    val measurer = rememberTextMeasurer()
    val label = MaterialTheme.typography.labelSmall.copy(color = p.faded)
    val said = "Miles per gallon, oldest first: " + tanks.joinToString(", ") { String.format(Locale.UK, "%.0f", it.mpg) + if (it.doubt != null) " (doubtful)" else "" }
    Canvas(Modifier.fillMaxWidth().height(170.dp).semantics { contentDescription = said }) {
        val foot = 20.dp.toPx()
        val head = 18.dp.toPx()
        // A doubtful tank can be absurdly high, so it doesn't get to set the scale.
        val top = max(tanks.filter { it.doubt == null }.maxOfOrNull { it.mpg } ?: 1.0, average ?: 1.0) * 1.1
        val slot = size.width / tanks.size
        val wide = (slot * .62f).coerceAtMost(48.dp.toPx())
        fun y(mpg: Double) = (size.height - foot) - ((size.height - foot - head) * (mpg / top).coerceAtMost(1.0)).toFloat()
        tanks.forEachIndexed { i, t ->
            val left = slot * i + (slot - wide) / 2
            val box = Size(wide, size.height - foot - y(t.mpg))
            if (t.doubt == null) drawRoundRect(p.needle, Offset(left, y(t.mpg)), box, CornerRadius(3.dp.toPx()))
            else drawRoundRect(p.faded, Offset(left, y(t.mpg)), box, CornerRadius(3.dp.toPx()), style = Stroke(1.5.dp.toPx()))
            val value = measurer.measure(String.format(Locale.UK, "%.0f", t.mpg), label)
            drawText(value, topLeft = Offset(left + (wide - value.size.width) / 2, y(t.mpg) - value.size.height))
            if (tanks.size <= 7) {
                val day = measurer.measure("${t.to.date.dayOfMonth}/${t.to.date.monthValue}", label)
                drawText(day, topLeft = Offset(left + (wide - day.size.width) / 2, size.height - day.size.height))
            }
        }
        if (average != null) drawLine(p.ink, Offset(0f, y(average)), Offset(size.width, y(average)), 1.5.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f)))
    }
    Faded("The dashed line is your average.", style = MaterialTheme.typography.bodySmall)
}

@Composable
private fun Worth(model: AppViewModel, car: CarView, go: (String) -> Unit) {
    val v = car.vehicle
    var worth by rememberSaveable { mutableStateOf(v.valuePence?.let { (it / 100).toString() }.orEmpty()) }
    var error by rememberSaveable { mutableStateOf<String?>(null) }
    val bought = car.entries.lastOrNull { it.entry.type == EntryType.PURCHASE }
    if (bought?.entry?.costPence == null) {
        Faded("Log when you bought the car and what you paid, and MotorMate can count the value it loses.")
        QuietButton(if (bought == null) "Add the purchase" else "Add what you paid") { go(bought?.let { Routes.edit(it.entry.id) } ?: Routes.add(EntryType.PURCHASE)) }
    }
    v.valueOn?.let { on -> Text("You put it at ${pounds(v.valuePence ?: 0)} on ${on.uk()}.") }
    Input("Worth now", worth, { worth = it; error = null }, error = error, hint = "Look at what similar cars are selling for. Update it now and then.", keyboard = KeyboardType.Decimal, suffix = "£")
    QuietButton("Save this value") {
        val pence = worth.ifBlank { null }?.let(::parsePounds)
        if (worth.isNotBlank() && pence == null) error = "An amount in pounds, such as 1200."
        else model.act("Saved") { model.garage.save(v.copy(valuePence = pence, valueOn = if (pence == null) null else car.today)) }
    }
}
