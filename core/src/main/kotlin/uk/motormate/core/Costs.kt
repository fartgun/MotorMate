package uk.motormate.core

import java.time.LocalDate

/** [until] is set for things that cover a stretch of time, such as a year's insurance, so only the part used up is counted. */
data class CostItem(val date: LocalDate, val type: EntryType, val pence: Int, val until: LocalDate? = null)

enum class CostKind(val label: String) {
    FUEL("Fuel"),
    UPKEEP("Servicing and parts"),
    INSURANCE("Insurance"),
    TAX("Tax"),
    MOT("MOT"),
    MODS("Mods"),
    OTHER("Other"),
    VALUE("Lost value"),
}

/** Bought for [paid] on [on], and reckoned to be worth [now] on [asOf]. */
data class CarValue(val paid: Int, val on: LocalDate, val now: Int, val asOf: LocalDate)

data class CostLine(val kind: CostKind, val pence: Int, val perMonth: Int?, val perMile: Double?)

data class TrueCost(
    val from: LocalDate,
    val days: Long,
    /** Miles since the first odometer reading in the period, which is all that can be known. */
    val miles: Int?,
    val lines: List<CostLine>,
    val total: Int,
    val perMonth: Int?,
    val pencePerMile: Double?,
    val milesFrom: LocalDate?,
)

object Costs {
    /** Below this, one tank of fuel would swamp the answer. */
    const val MIN_MILES = 250
    const val MIN_DAYS = 28L
    private const val DAYS_IN_MONTH = 365.25 / 12

    fun spentLast30Days(today: LocalDate, items: List<CostItem>): Int =
        items.filter { it.type != EntryType.PURCHASE && it.date <= today && it.date > today.minusDays(30) }.sumOf { it.pence }

    /**
     * What the car has really cost up to [today], over [lastDays] or for as long as it has been owned.
     * The purchase price is never counted. What the car has lost in value is, when that's known.
     */
    fun trueCost(today: LocalDate, items: List<CostItem>, readings: List<Reading>, value: CarValue? = null, lastDays: Long? = null): TrueCost? {
        val running = items.filter { it.type != EntryType.PURCHASE && it.date <= today }
        val bought = items.filter { it.type == EntryType.PURCHASE }.minOfOrNull { it.date } ?: value?.on
        val first = listOfNotNull(running.minOfOrNull { it.date }, bought).minOrNull() ?: return null
        if (running.isEmpty() && value == null) return null
        val from = lastDays?.let { maxOf(first, today.minusDays(it - 1)) } ?: first

        // Miles are only known from the first reading on, so only costs from then on are divided by them.
        val milesFrom = readings.filter { it.date <= today }.minOfOrNull { it.date }?.let { maxOf(it, from) }
        val miles = milesFrom?.let { (Odometer.estimate(today, readings)!!.miles - Odometer.estimate(it, readings)!!.miles).coerceAtLeast(0) }
        val days = from.daysTo(today) + 1

        fun sums(start: LocalDate): Map<CostKind, Double> {
            val out = running.groupBy { kind(it.type) }.mapValues { (_, list) -> list.sumOf { used(it, start, today) } }.toMutableMap()
            if (value != null) out[CostKind.VALUE] = lost(value, start, today)
            return out
        }
        val all = sums(from)
        val divided = milesFrom?.let(::sums)
        val enoughMiles = miles != null && miles >= MIN_MILES
        val enoughDays = days >= MIN_DAYS
        fun perMonth(pence: Double) = if (enoughDays) (pence / days * DAYS_IN_MONTH).toInt() else null
        val lines = CostKind.entries.mapNotNull { k ->
            val pence = all[k] ?: return@mapNotNull null
            if (pence.toInt() == 0) null
            else CostLine(k, pence.toInt(), perMonth(pence), if (enoughMiles) divided!!.getValue(k) / miles!! else null)
        }.sortedByDescending { it.pence }
        return TrueCost(
            from, days, miles, lines, all.values.sum().toInt(), perMonth(all.values.sum()),
            if (enoughMiles) divided!!.values.sum() / miles!! else null, milesFrom,
        )
    }

    private fun kind(type: EntryType) = when (type) {
        EntryType.FUEL -> CostKind.FUEL
        EntryType.SERVICE, EntryType.PART_FITTED, EntryType.PART_REMOVED, EntryType.OIL, EntryType.FAULT, EntryType.SYMPTOM -> CostKind.UPKEEP
        EntryType.INSURANCE -> CostKind.INSURANCE
        EntryType.TAX -> CostKind.TAX
        EntryType.MOT -> CostKind.MOT
        EntryType.MOD -> CostKind.MODS
        else -> CostKind.OTHER
    }

    /** How much of a cost falls between [start] and [end], both days included. */
    private fun used(c: CostItem, start: LocalDate, end: LocalDate): Double {
        val until = c.until?.takeIf { it > c.date } ?: return if (c.date in start..end) c.pence.toDouble() else 0.0
        val whole = c.date.daysTo(until) + 1
        val a = maxOf(c.date, start)
        val b = minOf(until, end)
        return if (b < a) 0.0 else c.pence.toDouble() * (a.daysTo(b) + 1) / whole
    }

    /** Lost value spread evenly over the time owned. Real cars drop faster early on, but one figure can't show that. */
    private fun lost(v: CarValue, start: LocalDate, end: LocalDate): Double {
        val owned = v.on.daysTo(v.asOf).coerceAtLeast(1)
        val counted = maxOf(start, v.on).daysTo(minOf(end, v.asOf)).coerceAtLeast(0)
        return (v.paid - v.now).toDouble() * counted / owned
    }
}
