package uk.motormate.core

import java.time.LocalDate
import kotlin.math.roundToInt

/**
 * When a job repeats. [workMilePercent] lets delivery miles count as harder than normal ones:
 * 150 means each work mile uses up 1.5 miles of the interval. It is the owner's own number,
 * because there is no published figure for it, so 100 (no adjustment) is the default.
 */
data class IntervalRule(val everyMiles: Int? = null, val everyMonths: Int? = null, val workMilePercent: Int = 100) {
    val repeats get() = everyMiles != null || everyMonths != null

    fun describe(): String {
        val every = listOfNotNull(everyMiles?.let(::milesText), everyMonths?.let { if (it == 1) "month" else "$it months" })
        if (every.isEmpty()) return "One-off job"
        val base = "Every " + every.joinToString(" or ") + if (every.size > 1) ", whichever comes first" else ""
        return if (workMilePercent == 100 || everyMiles == null) base else "$base. Work miles count as $workMilePercent%"
    }
}

data class LastDone(val date: LocalDate, val miles: Int?)

/** Where the car is now. [workMilesSince] is how many of the miles since the job was last done were for work. */
data class Usage(val today: LocalDate, val miles: Int?, val milesPerDay: Double?, val workMilesSince: Int = 0)

data class Due(
    val state: State,
    val reason: String,
    /** 1.0 is exactly due. Bigger is more urgent. Used only for ranking, never shown as a score. */
    val urgency: Double,
    val milesLeft: Int? = null,
    val daysLeft: Long? = null,
) {
    enum class State { OVERDUE, SOON, OK, NO_HISTORY, PLANNED }
}

object Intervals {
    const val SOON_MILES = 500
    const val SOON_DAYS = 30L

    fun due(rule: IntervalRule, last: LastDone?, usage: Usage, byDate: LocalDate? = null, byMiles: Int? = null): Due {
        if (byDate != null || byMiles != null) return fixed(byDate, byMiles, usage)
        if (!rule.repeats) {
            return if (last == null) Due(Due.State.PLANNED, "Planned, with no deadline set", 0.5)
            else Due(Due.State.PLANNED, "Last done ${last.date.uk()}. Set an interval to get a countdown", 0.4)
        }
        if (last == null) return Due(Due.State.NO_HISTORY, "No record of when this was last done", 0.85)

        val limits = mutableListOf<Limit>()
        if (rule.everyMiles != null && last.miles != null && usage.miles != null) {
            val driven = (usage.miles - last.miles).coerceAtLeast(0)
            val extra = usage.workMilesSince.coerceIn(0, driven) * (rule.workMilePercent - 100) / 100.0
            val used = (driven + extra).roundToInt()
            val left = rule.everyMiles - used
            val counted = if (used == driven) milesText(driven) else "${milesText(driven)}, counted as ${used.grouped()} because of work miles,"
            limits += Limit(used.toDouble() / rule.everyMiles, miles = left, detail = "$counted since it was last done")
        }
        if (rule.everyMonths != null) {
            val dueOn = last.date.plusMonths(rule.everyMonths.toLong())
            val whole = last.date.daysTo(dueOn).coerceAtLeast(1)
            limits += Limit(
                last.date.daysTo(usage.today).toDouble() / whole,
                days = usage.today.daysTo(dueOn),
                detail = "last done ${last.date.uk()}",
            )
        }
        if (limits.isEmpty()) return Due(Due.State.NO_HISTORY, "Needs a mileage to work out when it's due", 0.8)
        return pick(limits)
    }

    private fun fixed(byDate: LocalDate?, byMiles: Int?, usage: Usage): Due {
        val limits = mutableListOf<Limit>()
        if (byDate != null) {
            val left = usage.today.daysTo(byDate)
            limits += Limit(1.0 - left / 365.0, days = left, detail = "due ${byDate.uk()}")
        }
        if (byMiles != null && usage.miles != null) {
            val left = byMiles - usage.miles
            limits += Limit(1.0 - left / 10_000.0, miles = left, detail = "due at ${milesText(byMiles)}")
        }
        if (limits.isEmpty()) return Due(Due.State.NO_HISTORY, "Needs a mileage to work out when it's due", 0.8)
        return pick(limits)
    }

    private class Limit(val used: Double, val miles: Int? = null, val days: Long? = null, val detail: String) {
        val overdue get() = (miles != null && miles < 0) || (days != null && days < 0)
        val soon get() = (miles != null && miles <= SOON_MILES) || (days != null && days <= SOON_DAYS)
        val headline
            get() = when {
                miles != null && miles < 0 -> "Overdue by ${milesText(-miles)}"
                days != null && days < 0 -> "Overdue by ${daysText(-days)}"
                miles == 0 || days == 0L -> "Due now"
                miles != null -> "Due in ${milesText(miles)}"
                else -> "Due in ${daysText(days!!)}"
            }
    }

    private fun pick(limits: List<Limit>): Due {
        val worst = limits.maxBy { it.used }
        val state = when {
            limits.any { it.overdue } -> Due.State.OVERDUE
            limits.any { it.soon } -> Due.State.SOON
            else -> Due.State.OK
        }
        return Due(
            state, "${worst.headline}: ${worst.detail}", worst.used,
            milesLeft = limits.firstNotNullOfOrNull { it.miles },
            daysLeft = limits.firstNotNullOfOrNull { it.days },
        )
    }
}

object Renewals {
    val THRESHOLDS = listOf(3, 14, 30)

    /** The reminder to send today, or null. Only the closest one is sent, so a late start doesn't fire three at once. */
    fun reminderDue(expires: LocalDate, today: LocalDate, alreadySent: Set<Int>): Int? {
        val left = today.daysTo(expires)
        if (left < 0) return null
        val threshold = THRESHOLDS.firstOrNull { left <= it } ?: return null
        return threshold.takeIf { sent -> alreadySent.none { it <= sent } }
    }
}
