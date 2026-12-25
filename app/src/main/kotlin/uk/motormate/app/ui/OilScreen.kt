package uk.motormate.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import uk.motormate.app.domain.CarView
import uk.motormate.core.EntryType
import uk.motormate.core.OilPoint
import uk.motormate.core.grouped
import uk.motormate.core.litres
import uk.motormate.core.milesText
import uk.motormate.core.parseLitres
import uk.motormate.core.uk
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

@Composable
fun OilFigures(car: CarView) {
    val o = car.oilUse
    val rate = o.percentPer1000
    Column {
        o.lastLevel?.let { Fact("Last checked", "${CarView.oilLevelText(it.percent!!)}, ${it.date.uk()}") }
        if (rate != null) {
            Fact(
                "Uses",
                when {
                    rate < 3 -> "Nothing you could measure over ${milesText(o.overMiles)}"
                    o.milesPerLitre != null -> "About a litre every ${o.milesPerLitre!!.grouped()} miles"
                    else -> "About ${rate.roundToInt()}% of the dipstick range every 1,000 miles"
                },
            )
            o.trend?.let { Fact("Lately", it) }
        }
        val left = o.milesToMin
        if (left != null && rate != null && rate >= 3) {
            Fact("At minimum", if (left == 0) "It could be there already" else "In about ${milesText(round(left))}" + o.minOn?.let { ", around ${it.uk()}" }.orEmpty())
            Fact("Check it", if (o.checkNow) "Now" else "Within ${milesText(round(o.checkInMiles!!))}")
        }
    }
    if (o.checkNow) Warning("Check the oil before you next drive far. This is worked out from past checks, so only the dipstick knows for sure.")
    o.missing?.let { Faded(it) }
}

/** A prediction to the nearest mile would claim more than a dipstick can tell. */
private fun round(miles: Int) = if (miles < 100) miles else miles / 50 * 50

@Composable
fun OilScreen(model: AppViewModel, car: CarView, go: (String) -> Unit, back: () -> Unit) {
    var range by rememberSaveable { mutableStateOf(car.vehicle.oilRangeMl?.let { (it / 1000.0).toBigDecimal().stripTrailingZeros().toPlainString() }.orEmpty()) }
    var error by rememberSaveable { mutableStateOf<String?>(null) }
    Page("Oil", back) {
        OilFigures(car)
        BigButton("Check or top up") { go(Routes.add(EntryType.OIL)) }
        val levels = car.oilPoints.filter { it.miles != null }
        if (levels.count { it.percent != null } >= 2) {
            Heading("Level over the miles")
            OilChart(levels)
        }
        Heading("Litres")
        val o = car.oilUse
        Text(
            if (o.rangeMl == null) "To give oil use in litres, MotorMate needs to know how much oil sits between the two marks on your dipstick."
            else "Using ${litres(o.rangeMl!!)} between the marks, from ${o.rangeFrom!!.label}.",
        )
        Faded("Your handbook may give it. Or check the level, top up, and check again: MotorMate works it out from that.")
        Input("Oil between the marks (optional)", range, { range = it; error = null }, error = error, keyboard = KeyboardType.Decimal, suffix = "litres")
        QuietButton("Save this figure") {
            val ml = range.ifBlank { null }?.let(::parseLitres)
            if (range.isNotBlank() && (ml == null || ml !in 100..5000)) error = "An amount in litres, such as 1.0."
            else model.act("Saved") { model.garage.save(car.vehicle.copy(oilRangeMl = ml)) }
        }
        Heading("Oil history")
        Column { car.entries.filter { it.oil != null || it.service?.oilChange == true }.forEach { e -> LedgerRow(car, e) { go(Routes.entry(e.entry.id)) } } }
    }
}

@Composable
private fun OilChart(points: List<OilPoint>) {
    val p = LocalPalette.current
    val measurer = rememberTextMeasurer()
    val label = MaterialTheme.typography.labelSmall.copy(color = p.faded)
    val levels = points.filter { it.percent != null }
    val said = levels.joinToString(". ") { "${it.miles!!.grouped()} miles: ${CarView.oilLevelText(it.percent!!)}" }
    Canvas(Modifier.fillMaxWidth().height(200.dp).semantics { contentDescription = said }) {
        val left = 40.dp.toPx()
        val foot = 22.dp.toPx()
        val low = min(-10, levels.minOf { it.percent!! })
        val high = max(110, levels.maxOf { it.percent!! })
        val from = points.minOf { it.miles!! }
        val to = max(from + 1, points.maxOf { it.miles!! })
        val edge = 8.dp.toPx()
        fun x(miles: Int) = left + edge + (size.width - left - edge * 2) * (miles - from) / (to - from)
        fun y(percent: Int) = (size.height - foot) * (high - percent) / (high - low)
        listOf(100 to "MAX", 0 to "MIN").forEach { (percent, name) ->
            drawLine(if (percent == 0) p.margin else p.rule, Offset(left, y(percent)), Offset(size.width, y(percent)), 1.5.dp.toPx())
            val t = measurer.measure(name, label)
            drawText(t, topLeft = Offset(0f, y(percent) - t.size.height / 2f))
        }
        points.filter { it.change }.forEach { c ->
            drawLine(p.faded, Offset(x(c.miles!!), 0f), Offset(x(c.miles!!), size.height - foot), 1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 8f)))
            val t = measurer.measure("change", label)
            drawText(t, topLeft = Offset((x(c.miles!!) + 4.dp.toPx()).coerceAtMost(size.width - t.size.width), 0f))
        }
        // The line breaks at an oil change or a top-up, because the level jumps there.
        var path: Path? = null
        points.forEach { o ->
            if (o.change || o.addedMl != null) path = null
            if (o.percent == null) return@forEach
            val at = Offset(x(o.miles!!), y(o.percent!!))
            val line = path
            if (line == null) path = Path().apply { moveTo(at.x, at.y) }
            else {
                line.lineTo(at.x, at.y)
                drawPath(line, p.needle, style = Stroke(3.dp.toPx()))
            }
        }
        levels.forEach { drawCircle(p.needle, 5.dp.toPx(), Offset(x(it.miles!!), y(it.percent!!))) }
        val start = measurer.measure(from.grouped(), label)
        val end = measurer.measure("${to.grouped()} miles", label)
        drawText(start, topLeft = Offset(left, size.height - start.size.height))
        drawText(end, topLeft = Offset(size.width - end.size.width, size.height - end.size.height))
    }
}
