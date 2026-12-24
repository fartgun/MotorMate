package uk.motormate.core

import java.time.LocalDate
import kotlin.math.roundToInt

/** One thing that happened to the oil. [percent] is the level afterwards: 0 is the minimum mark, 100 the maximum. */
data class OilPoint(
    val date: LocalDate, val miles: Int?, val percent: Int? = null, val addedMl: Int? = null, val change: Boolean = false, val id: String = "",
)

data class OilSummary(
    /** How much of the dipstick range goes in 1,000 miles. Null until there is enough to go on. */
    val percentPer1000: Double?,
    /** Only known when the dipstick range is known in litres. */
    val milesPerLitre: Int?,
    val overMiles: Int,
    val trend: String?,
    val lastLevel: OilPoint?,
    /** Where the oil probably is now, or null if there's nothing to work it out from. */
    val levelNow: Int?,
    val milesToMin: Int?,
    val minOn: LocalDate?,
    /** When to look at the dipstick: before the level could be low, never after. */
    val checkInMiles: Int?,
    val rangeMl: Int?,
    val rangeFrom: RangeFrom?,
    /** What to say when there's no prediction. */
    val missing: String?,
) {
    enum class RangeFrom(val label: String) { OWNER("the figure you gave"), TOP_UPS("your own top-ups") }

    val checkNow get() = checkInMiles != null && checkInMiles <= 0
}

/**
 * Works out how fast the oil goes down. A dipstick is a rough instrument, so nothing is claimed until
 * [MIN_MILES] have been covered between readings, and everything is rounded.
 */
object OilUse {
    const val MIN_MILES = 300

    /** Look again once the oil is expected to be a quarter of the way up. */
    const val CHECK_AT = 25

    private class Stretch(val miles: Int, val dropped: Double)

    fun summary(points: List<OilPoint>, today: LocalDate, milesNow: Int?, milesPerDay: Double?, ownerRangeMl: Int? = null): OilSummary {
        val sorted = points.sortedWith(compareBy({ it.date }, { it.miles ?: 0 }))
        val learned = learnRange(sorted)
        val range = ownerRangeMl?.takeIf { it > 0 } ?: learned
        val from = when (range) {
            null -> null
            ownerRangeMl -> OilSummary.RangeFrom.OWNER
            else -> OilSummary.RangeFrom.TOP_UPS
        }
        val stretches = stretches(sorted, range)
        val miles = stretches.sumOf { it.miles }
        val rate = if (miles < MIN_MILES) null else (stretches.sumOf { it.dropped } / miles).coerceAtLeast(0.0)

        val lastLevel = sorted.lastOrNull { it.percent != null }
        val touchedSince = lastLevel != null && sorted.drop(sorted.indexOf(lastLevel) + 1).any { it.change || it.addedMl != null }
        val start = lastLevel?.takeIf { !touchedSince && it.miles != null && milesNow != null && rate != null }
        val driven = start?.let { (milesNow!! - it.miles!!).coerceAtLeast(0) }
        val now = if (start == null) null else (start.percent!! - driven!! * rate!!)
        val toMin = if (now == null || rate!! <= 0.0) null else (now / rate).roundToInt().coerceAtLeast(0)
        return OilSummary(
            percentPer1000 = rate?.let { it * 1000 },
            milesPerLitre = if (rate == null || rate <= 0.0 || range == null) null else roundTo((100 / rate) * 1000 / range, 50),
            overMiles = miles,
            trend = trend(stretches),
            lastLevel = lastLevel,
            levelNow = now?.roundToInt(),
            milesToMin = toMin,
            minOn = if (toMin == null || milesPerDay == null || milesPerDay <= 0) null else today.plusDays((toMin / milesPerDay).toLong().coerceAtMost(3650)),
            checkInMiles = if (now == null || rate!! <= 0.0) null else ((now - CHECK_AT) / rate).roundToInt(),
            rangeMl = range,
            rangeFrom = from,
            missing = when {
                rate != null && start != null -> null
                lastLevel == null -> "Log a dipstick check and MotorMate can start working out how fast the oil goes down."
                touchedSince -> "The oil has been changed or topped up since the last dipstick check. Check it again to get a prediction."
                milesNow == null || lastLevel.miles == null -> "Add the odometer reading to your oil checks to get a prediction."
                else -> "Check it again after some more driving. It takes ${milesText(MIN_MILES)} between checks to get a prediction, and there are ${milesText(miles)} so far."
            },
        )
    }

    /** Pairs up neighbouring level readings. An oil change between them breaks the chain, because the new level isn't known. */
    private fun stretches(sorted: List<OilPoint>, range: Int?): List<Stretch> {
        val out = mutableListOf<Stretch>()
        var from: OilPoint? = null
        var added = 0
        for (p in sorted) {
            if (p.change) {
                from = null
                added = 0
            }
            p.addedMl?.let { added += it }
            if (p.percent == null) continue
            val start = from
            if (start?.miles != null && p.miles != null && p.miles > start.miles && (added == 0 || range != null)) {
                val put = if (added == 0) 0.0 else added * 100.0 / range!!
                out += Stretch(p.miles - start.miles, start.percent!! + put - p.percent)
            }
            from = p
            added = 0
        }
        return out
    }

    /**
     * A top-up with the level checked just before and just after says how much oil the dipstick range holds.
     * Small top-ups are ignored: a few millimetres' misreading would swamp them.
     */
    private fun learnRange(sorted: List<OilPoint>): Int? {
        val found = sorted.zipWithNext().mapNotNull { (a, b) ->
            val rise = (b.percent ?: return@mapNotNull null) - (a.percent ?: return@mapNotNull null)
            val sameTime = a.date == b.date || (a.miles != null && b.miles != null && b.miles - a.miles <= 20 && a.date.daysTo(b.date) <= 3)
            if (b.addedMl == null || b.change || !sameTime || rise < 25) null else b.addedMl * 100.0 / rise
        }
        return if (found.isEmpty()) null else roundTo(found.average(), 50)
    }

    private fun trend(stretches: List<Stretch>): String? {
        val last = stretches.lastOrNull() ?: return null
        val earlier = stretches.dropLast(1)
        val before = earlier.sumOf { it.miles }
        if (last.miles < MIN_MILES || before < MIN_MILES) return null
        val now = last.dropped / last.miles
        val then = earlier.sumOf { it.dropped } / before
        return when {
            then <= 0 && now <= 0 -> null
            now > then * 1.5 && (now - then) * 1000 >= 5 -> "Going down faster than before"
            now * 1.5 < then && (then - now) * 1000 >= 5 -> "Going down slower than before"
            else -> "About the same as before"
        }
    }

    private fun roundTo(value: Double, step: Int): Int = ((value / step).roundToInt() * step).coerceAtLeast(step)
}
