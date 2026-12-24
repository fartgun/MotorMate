package uk.motormate.core

import java.time.LocalDate

data class CostItem(val date: LocalDate, val type: EntryType, val pence: Int)

data class CostSummary(
    val last30Days: Int,
    val total: Int,
    /** Running costs only: the price of the car is left out. Null until there are enough miles to be meaningful. */
    val pencePerMile: Double?,
    val miles: Int?,
    val since: LocalDate?,
)

object Costs {
    /** Below this, one tank of fuel would swamp the answer. */
    const val MIN_MILES = 250

    fun summary(today: LocalDate, items: List<CostItem>, readings: List<Reading>): CostSummary {
        val running = items.filter { it.type != EntryType.PURCHASE && it.date <= today }
        val since = running.minOfOrNull { it.date }
        // Miles are only known from the first reading on, so only costs from then on are divided by them.
        val from = readings.minOfOrNull { it.date }?.let { first -> since?.let { maxOf(it, first) } }
        val miles = if (from == null || from > today) null else {
            (Odometer.estimate(today, readings)!!.miles - Odometer.estimate(from, readings)!!.miles).coerceAtLeast(0)
        }
        val total = running.sumOf { it.pence }
        return CostSummary(
            last30Days = running.filter { it.date > today.minusDays(30) }.sumOf { it.pence },
            total = total,
            pencePerMile = miles?.takeIf { it >= MIN_MILES }?.let { m -> running.filter { it.date >= from!! }.sumOf { it.pence }.toDouble() / m },
            miles = miles,
            since = since,
        )
    }
}
