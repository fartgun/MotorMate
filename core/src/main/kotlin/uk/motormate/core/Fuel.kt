package uk.motormate.core

import java.time.LocalDate
import kotlin.math.abs
import kotlin.math.roundToInt

const val LITRES_PER_UK_GALLON = 4.54609

/** [miles] is only ever a typed reading. An estimate would just hand the average back as if it were a result. */
data class FillUp(
    val id: String, val date: LocalDate, val miles: Int?, val ml: Int, val pence: Int?, val full: Boolean = true, val missedBefore: Boolean = false,
)

/** From one brimmed tank to the next, with any part fills in between added in. */
data class Tank(val from: FillUp, val to: FillUp, val miles: Int, val ml: Int, val pence: Int?, val doubt: String? = null) {
    val mpg: Double get() = miles / (ml / 1000.0 / LITRES_PER_UK_GALLON)
}

data class FuelSummary(
    /** Oldest first. Ones with a [Tank.doubt] are shown but left out of every average. */
    val tanks: List<Tank>,
    val averageMpg: Double?,
    val pencePerLitre: Double?,
    val drop: Drop?,
    /** What's needed for a first mpg figure. */
    val missing: String?,
) {
    data class Drop(val tank: Tank, val usual: Double, val percent: Int)
}

object Fuel {
    /** Tanks vary by several percent on their own, from the pump clicking off early to a week of traffic. */
    const val DROP_PERCENT = 15
    const val TANKS_TO_COMPARE = 3

    fun summary(fills: List<FillUp>): FuelSummary {
        val sorted = fills.sortedWith(compareBy({ it.date }, { it.miles ?: 0 }))
        val tanks = doubt(tanks(sorted))
        val good = tanks.filter { it.doubt == null }
        val latest = tanks.lastOrNull()?.takeIf { it.doubt == null }
        val before = good.filter { it !== latest }.takeLast(8)
        val drop = if (latest == null || before.size < TANKS_TO_COMPARE) null else {
            val usual = mpg(before)!!
            val percent = ((1 - latest.mpg / usual) * 100).roundToInt()
            if (percent >= DROP_PERCENT) FuelSummary.Drop(latest, usual, percent) else null
        }
        val brimmed = sorted.filter { it.full && it.miles != null }
        return FuelSummary(
            tanks, mpg(good), sorted.lastOrNull { it.pence != null && it.ml > 0 }?.let { pencePerLitre(it) }, drop,
            missing = when {
                tanks.isNotEmpty() -> null
                sorted.isEmpty() -> "Log a fill-up to the top, with the odometer. The next one after that gives your first mpg."
                brimmed.isEmpty() -> "Fill to the top and type the odometer reading. That's the starting line for mpg."
                else -> "Next time, fill to the top again and type the odometer reading. That gives your first mpg."
            },
        )
    }

    fun pencePerLitre(f: FillUp): Double? = f.pence?.takeIf { f.ml > 0 }?.let { it * 1000.0 / f.ml }

    fun mpg(tanks: List<Tank>): Double? =
        if (tanks.isEmpty()) null else tanks.sumOf { it.miles } / (tanks.sumOf { it.ml } / 1000.0 / LITRES_PER_UK_GALLON)

    private fun tanks(sorted: List<FillUp>): List<Tank> {
        val out = mutableListOf<Tank>()
        var start: FillUp? = null
        var ml = 0
        var pence: Int? = 0
        for (f in sorted) {
            // A fill-up nobody logged means unknown litres, so start again from here.
            if (f.missedBefore) start = null
            ml += f.ml
            pence = if (pence == null || f.pence == null) null else pence + f.pence
            // Brimmed but with no reading: the litres still count, so carry on to the next brim that has one.
            if (!f.full || f.miles == null) continue
            val from = start
            if (from != null && f.miles > from.miles!! && ml > 0) out += Tank(from, f, f.miles - from.miles, ml, pence)
            start = f
            ml = 0
            pence = 0
        }
        return out
    }

    private fun doubt(tanks: List<Tank>): List<Tank> {
        val middle = tanks.map { it.mpg }.sorted().let { if (it.size < 3) null else it[it.size / 2] }
        return tanks.map { t ->
            val tooGood = t.mpg > 100 || (middle != null && t.mpg > middle * 1.6)
            val tooBad = t.mpg < 8 || (middle != null && t.mpg < middle * 0.45)
            t.copy(
                doubt = when {
                    tooGood -> "Too good to be true. Was a fill-up missed, or the tank not filled to the top?"
                    tooBad -> "Too low to be likely. Check the litres and the odometer reading."
                    else -> null
                },
            )
        }
    }
}

/** What was printed on a pump or receipt. [adds] means litres times price came to the total, so the reading can be trusted. */
data class PumpReading(val ml: Int?, val pence: Int?, val pencePerLitre: Double?, val adds: Boolean)

/**
 * Picks the litres, price and total out of text read from a photo. The three always multiply up, so
 * numbers that do are almost certainly the right ones, whatever order or layout they were printed in.
 */
object PumpText {
    private val NUMBER = Regex("""(?<![\d.])(\d{1,3})\s?[.,]\s?(\d{1,3})(?![\d.])""")

    private data class Found(val value: Double, val decimals: Int, val line: String)

    fun read(text: String): PumpReading {
        val found = text.lines().flatMap { line ->
            NUMBER.findAll(line).map { m -> Found("${m.groupValues[1]}.${m.groupValues[2]}".toDouble(), m.groupValues[2].length, line.lowercase()) }
        }
        val volumes = found.filter { it.value in 1.0..150.0 && it.decimals >= 2 }
        val totals = found.filter { it.value in 1.0..300.0 && it.decimals == 2 }
        val prices = found.mapNotNull { f ->
            when {
                f.value in 90.0..300.0 && f.decimals <= 2 -> f.value
                f.value in 0.9..3.0 && f.decimals == 3 -> f.value * 100
                else -> null
            }
        }
        var best: Triple<Double, Double, Double>? = null
        var closest = Double.MAX_VALUE
        for (v in volumes) for (p in prices) for (t in totals) {
            if (t === v) continue
            val error = abs(v.value * p / 100 - t.value)
            if (error <= maxOf(0.02, t.value * 0.002) && error < closest) {
                closest = error
                best = Triple(v.value, p, t.value)
            }
        }
        best?.let { (v, p, t) -> return PumpReading((v * 1000).roundToInt(), (t * 100).roundToInt(), p, true) }

        // No set that multiplies up, so only believe numbers that are labelled.
        val litres = volumes.filter { Regex("""lit|ltr|vol|\d\s?l\b""").containsMatchIn(it.line) && it.value > 3 }.distinctBy { it.value }.singleOrNull()
        val total = totals.filter { Regex("total|sale|amount|due|£").containsMatchIn(it.line) }.distinctBy { it.value }.let { all ->
            all.singleOrNull() ?: all.filter { "total" in it.line }.distinctBy { it.value }.singleOrNull()
        }
        return PumpReading(litres?.let { (it.value * 1000).roundToInt() }, total?.let { (it.value * 100).roundToInt() }, null, false)
    }
}
