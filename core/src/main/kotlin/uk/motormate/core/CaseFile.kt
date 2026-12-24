package uk.motormate.core

import java.time.LocalDate

/** How far a code got after being cleared. [seen] is null while it hasn't come back. */
data class Round(
    val cleared: Moment,
    val seen: Moment?,
    val gap: Gap,
    /** Work on the car since the code was last seen, which is what this round puts to the test. */
    val work: List<Moment>,
)

/** A stretch between two moments, honest about how well it is known. */
data class Gap(val miles: Int?, val estimated: Boolean, val days: Long) {
    fun text(): String = when {
        miles != null && !estimated -> milesText(miles)
        miles != null && miles > 0 -> "about ${milesText(miles)}"
        days == 0L -> "the same day"
        else -> daysText(days)
    }
}

enum class CaseState(val label: String) { OPEN("Still there"), WATCHING("Cleared, watching") }

/** Everything known about one fault code on one car. */
data class CaseFile(
    val code: String,
    val state: CaseState,
    val firstSeen: Moment?,
    val lastSeen: Moment?,
    val timesSeen: Int,
    val timesCleared: Int,
    val rounds: List<Round>,
    /** Work done since the last sighting or clearing, not yet tested by a round. */
    val untested: List<Moment>,
    /** The last dipstick reading before each sighting, where there was one. */
    val oilBefore: List<Pair<Moment, Moment>>,
) {
    val finished get() = rounds.filter { it.seen != null }

    /** Compares the newest result with the one before, in facts only. It never says a fix worked. */
    fun comparison(): String? {
        val open = rounds.lastOrNull()?.takeIf { it.seen == null }
        val done = finished
        if (open != null) {
            val best = done.maxByOrNull { it.gap.miles ?: -1 }?.gap?.takeIf { it.miles != null }
            return when {
                best == null || open.gap.miles == null -> "Not back yet, after ${open.gap.text()}."
                open.gap.miles > best.miles!! -> "Not back yet, after ${open.gap.text()}. That's further than it has ever got before (${best.text()})."
                else -> "Not back yet, after ${open.gap.text()}. It has gone ${best.text()} before and still come back, so it's too soon to tell."
            }
        }
        val last = done.lastOrNull() ?: return null
        val previous = done.dropLast(1).lastOrNull() ?: return "It came back after ${last.gap.text()}. One return isn't enough to compare yet."
        val a = previous.gap.miles
        val b = last.gap.miles
        val change = when {
            a == null || b == null -> ""
            b >= a * 2 -> " It lasted a lot longer this time."
            b * 2 <= a -> " It came back a lot sooner this time."
            else -> " Not much different."
        }
        return "It came back after ${last.gap.text()}, against ${previous.gap.text()} the time before.$change"
    }
}

object CaseFiles {
    /** One case per code, the ones still showing first, then the most recent. */
    fun all(moments: List<Moment>, now: Moment): List<CaseFile> =
        moments.mapNotNull { it.code }.distinct().map { of(it, moments, now) }
            .sortedWith(compareBy<CaseFile> { it.state.ordinal }.thenByDescending { (it.lastSeen ?: it.rounds.last().cleared).date })

    /** [now] stands for the car today: its date and mileage. */
    fun of(code: String, moments: List<Moment>, now: Moment): CaseFile {
        val sorted = moments.sortedWith(STORY_ORDER)
        val mine = sorted.filter { it.code == code }
        val seen = mine.filter { it.faultAction == FaultAction.SEEN }
        val rounds = mutableListOf<Round>()
        var since = 0
        mine.forEachIndexed { i, m ->
            val next = mine.getOrNull(i + 1)
            // Clearing it twice in a row is one round, counted from the later one.
            if (m.faultAction != FaultAction.CLEARED || next?.faultAction == FaultAction.CLEARED) return@forEachIndexed
            val from = mine.take(i).lastOrNull { it.faultAction == FaultAction.SEEN }?.let(sorted::indexOf) ?: since
            val to = next?.let(sorted::indexOf) ?: sorted.size
            rounds += Round(m, next, between(m, next ?: now), sorted.subList(from, to).filter { it.isWork })
            since = to
        }
        val open = mine.lastOrNull()?.faultAction == FaultAction.SEEN
        return CaseFile(
            code = code,
            state = if (open) CaseState.OPEN else CaseState.WATCHING,
            firstSeen = seen.firstOrNull(),
            lastSeen = seen.lastOrNull(),
            timesSeen = seen.size,
            timesCleared = mine.count { it.faultAction == FaultAction.CLEARED },
            rounds = rounds,
            untested = if (!open) emptyList() else sorted.drop(sorted.indexOf(mine.last()) + 1).filter { it.isWork },
            oilBefore = seen.mapNotNull { s ->
                val before = sorted.take(sorted.indexOf(s)).lastOrNull { it.oilPercent != null || it.isOilChange }
                before?.takeIf { it.oilPercent != null }?.let { s to it }
            },
        )
    }

    fun between(from: Moment, to: Moment): Gap {
        val miles = if (from.miles != null && to.miles != null && to.miles >= from.miles) to.miles - from.miles else null
        return Gap(miles, from.milesEstimated || to.milesEstimated, from.date.daysTo(to.date))
    }

    private val Moment.isWork get() = changesTheCar || oilAction == OilAction.TOP_UP

    fun today(date: LocalDate, miles: Int?, estimated: Boolean) =
        Moment("", EntryType.NOTE, date, Long.MAX_VALUE, miles, estimated)
}

/** Rough order of cost and trouble, so the cheap and easy checks come first. */
enum class Effort(val label: String) {
    LOOK("Just look or listen"),
    TOOLS("Basic tools"),
    PARTS("Needs a part"),
    GARAGE("Garage job"),
}

enum class Verdict(val label: String) { POSSIBLE("Still possible"), RULED_OUT("Ruled out"), CONFIRMED("Confirmed") }

/** Something worth checking for a code, taken from a published source and never presented as a diagnosis. */
data class SuggestedCause(val name: String, val test: String, val effort: Effort, val source: String)

object KnownCauses {
    private const val IQ = "Toyota 1NR-FE engine section, 2012 Scion iQ repair manual, P0016 checks"

    private val BY_CODE = mapOf(
        "P0016" to listOf(
            SuggestedCause(
                "Another fault code behind it", "Read every stored code, not just this one, and deal with the others first.", Effort.LOOK, IQ,
            ),
            SuggestedCause(
                "Low or dirty engine oil", "Check the dipstick on level ground. The camshaft timing is moved by engine oil pressure.", Effort.LOOK,
                "Toyota 1NZ-FXE engine manual, page ES-70: the oil control valve regulates the oil pressure supplied to the timing controller",
            ),
            SuggestedCause(
                "Camshaft timing oil control valve sticking", "Test that the valve moves, and take it out to look for sludge.", Effort.TOOLS, IQ,
            ),
            SuggestedCause(
                "Timing chain stretched or jumped a tooth", "Check that the timing marks line up.", Effort.GARAGE, IQ,
            ),
            SuggestedCause(
                "Camshaft timing gear faulty", "Inspect the timing gear on the intake camshaft.", Effort.GARAGE, IQ,
            ),
        ),
    )

    fun of(code: String): List<SuggestedCause> = BY_CODE[code].orEmpty()
}
