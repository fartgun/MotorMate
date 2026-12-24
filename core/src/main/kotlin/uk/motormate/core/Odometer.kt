package uk.motormate.core

import java.time.LocalDate
import java.time.temporal.ChronoUnit
import kotlin.math.roundToInt

/** A mileage someone actually read off the dashboard. Estimates are never stored as readings. */
data class Reading(val entryId: String, val date: LocalDate, val miles: Int)

data class Estimate(val miles: Int, val basis: Basis) {
    /** An upper limit isn't close enough to count miles with: a year could have passed. */
    val usable get() = basis != Basis.AT_MOST

    enum class Basis(val explanation: String) {
        SAME_DAY("from a reading taken the same day"),
        BETWEEN("worked out from the readings either side"),
        PROJECTED("worked out from recent driving"),
        AT_LEAST("the last reading, so the real figure may be higher"),
        AT_MOST("the first reading, so the real figure may be lower"),
    }
}

sealed interface ReadingCheck {
    data object Fine : ReadingCheck
    data class GoesBackwards(val conflict: Reading, val message: String) : ReadingCheck
    data class BigJump(val conflict: Reading, val message: String) : ReadingCheck
}

object Odometer {
    /** How far back to look when working out recent daily mileage. */
    private const val RECENT_DAYS = 90L

    /** Two readings a day or two apart say little about a normal week. */
    private const val MIN_SPAN_DAYS = 7L

    /** Further than a car can sensibly go in a day, so more likely a typing slip. */
    const val MAX_MILES_PER_DAY = 700

    /**
     * The mileage on [date], or null if there are no readings at all.
     * Between two readings it assumes even driving, which is the honest best guess.
     */
    fun estimate(date: LocalDate, readings: List<Reading>): Estimate? {
        if (readings.isEmpty()) return null
        readings.filter { it.date == date }.maxOfOrNull { it.miles }?.let { return Estimate(it, Estimate.Basis.SAME_DAY) }

        val before = readings.filter { it.date < date }.maxWithOrNull(compareBy({ it.date }, { it.miles }))
        val after = readings.filter { it.date > date }.minWithOrNull(compareBy({ it.date }, { it.miles }))
        return when {
            before != null && after != null -> {
                val share = before.date.daysTo(date).toDouble() / before.date.daysTo(after.date)
                Estimate((before.miles + (after.miles - before.miles) * share).roundToInt(), Estimate.Basis.BETWEEN)
            }
            before != null -> {
                val perDay = milesPerDay(readings)
                if (perDay == null) Estimate(before.miles, Estimate.Basis.AT_LEAST)
                else Estimate(before.miles + (perDay * before.date.daysTo(date)).roundToInt(), Estimate.Basis.PROJECTED)
            }
            else -> Estimate(after!!.miles, Estimate.Basis.AT_MOST)
        }
    }

    /** Average daily miles over the most recent stretch of readings, or null if there isn't enough to go on. */
    fun milesPerDay(readings: List<Reading>): Double? {
        val last = readings.maxWithOrNull(compareBy({ it.date }, { it.miles })) ?: return null
        val candidates = readings.filter { it.date.daysTo(last.date) >= MIN_SPAN_DAYS }
        val first = candidates.filter { it.date.daysTo(last.date) <= RECENT_DAYS }.minByOrNull { it.date }
            ?: candidates.maxByOrNull { it.date }
            ?: return null
        val miles = last.miles - first.miles
        return if (miles < 0) null else miles.toDouble() / first.date.daysTo(last.date)
    }

    /** Questions a new reading before it is saved. Readings on the same day are not compared: their order isn't known. */
    fun check(miles: Int, date: LocalDate, others: List<Reading>): ReadingCheck {
        val before = others.filter { it.date < date }.maxByOrNull { it.miles }
        if (before != null && miles < before.miles) {
            return ReadingCheck.GoesBackwards(before, "That's lower than ${before.miles.grouped()} on ${before.date.uk()}.")
        }
        val after = others.filter { it.date > date }.minByOrNull { it.miles }
        if (after != null && miles > after.miles) {
            return ReadingCheck.GoesBackwards(after, "That's higher than ${after.miles.grouped()} on ${after.date.uk()}, which is later.")
        }
        val previous = others.filter { it.date <= date }.maxWithOrNull(compareBy({ it.date }, { it.miles }))
        if (previous != null) {
            val days = previous.date.daysTo(date).coerceAtLeast(1)
            val gap = miles - previous.miles
            if (gap > MAX_MILES_PER_DAY * days) {
                return ReadingCheck.BigJump(
                    previous,
                    "That's ${milesText(gap)} more than on ${previous.date.uk()}, ${if (days == 1L) "within a day" else "in ${daysText(days)}"}.",
                )
            }
        }
        return ReadingCheck.Fine
    }
}

internal fun LocalDate.daysTo(other: LocalDate): Long = ChronoUnit.DAYS.between(this, other)
