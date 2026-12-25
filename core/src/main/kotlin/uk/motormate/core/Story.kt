package uk.motormate.core

import java.time.LocalDate

/**
 * A timeline entry reduced to what the joining-up rules need. [miles] is the typed reading or the
 * estimate; [milesEstimated] says which, so the wording can be honest about it.
 */
data class Moment(
    val id: String,
    val type: EntryType,
    val date: LocalDate,
    val order: Long = 0,
    val miles: Int? = null,
    val milesEstimated: Boolean = false,
    val title: String = "",
    val system: CarSystem? = null,
    val code: String? = null,
    val faultAction: FaultAction? = null,
    val oilAction: OilAction? = null,
    val oilPercent: Int? = null,
    val isOilChange: Boolean = false,
    val jobId: String? = null,
    val partId: String? = null,
    val danger: DangerSign? = null,
    val resolved: Boolean = false,
    /** Ties together entries about the same noise or symptom. */
    val seriesId: String? = null,
    val dateApprox: Boolean = false,
)

val STORY_ORDER: Comparator<Moment> = compareBy({ it.date }, { it.order }, { it.id })

val Moment.changesTheCar
    get() = type in setOf(EntryType.SERVICE, EntryType.PART_FITTED, EntryType.PART_REMOVED, EntryType.MOD)

data class Connection(val otherId: String, val text: String)

/**
 * Works out how entries relate to each other. Nothing here is saved, so correcting a date or mileage
 * corrects every connection that depended on it.
 */
object Story {
    fun connections(entry: Moment, all: List<Moment>): List<Connection> {
        val sorted = all.sortedWith(STORY_ORDER)
        val at = sorted.indexOfFirst { it.id == entry.id }
        if (at < 0) return emptyList()
        val before = sorted.subList(0, at).asReversed()
        val after = sorted.subList(at + 1, sorted.size)
        val out = mutableListOf<Connection>()
        fun add(other: Moment?, text: (Moment) -> String) {
            if (other != null && out.none { it.otherId == other.id }) out += Connection(other.id, text(other))
        }

        when (entry.type) {
            EntryType.FAULT -> {
                val same = before.filter { it.code == entry.code }
                val last = same.firstOrNull()
                if (entry.faultAction == FaultAction.SEEN) {
                    if (last?.faultAction == FaultAction.CLEARED) add(last) { "Came back ${gap(it, entry)} after it was cleared" }
                    else add(last) { "Also seen ${gap(it, entry)} earlier" }
                } else {
                    add(same.firstOrNull { it.faultAction == FaultAction.SEEN }) { "Seen ${gap(it, entry)} before being cleared" }
                    add(after.firstOrNull { it.code == entry.code && it.faultAction == FaultAction.SEEN }) { "Came back ${gap(entry, it)} later" }
                }
                add(before.firstOrNull { it.isOilChange }) { "Last oil change, ${gap(it, entry)} before" }
                add(before.firstOrNull { it.oilAction != null }) { "Last oil check or top-up, ${gap(it, entry)} before" }
                add(before.firstOrNull { it.changesTheCar && !it.isOilChange }) { "Last work on the car, ${gap(it, entry)} before" }
            }
            EntryType.SERVICE -> {
                if (entry.jobId != null) {
                    add(before.firstOrNull { it.jobId == entry.jobId }) { "Previously done ${gap(it, entry)} earlier" }
                    add(after.firstOrNull { it.jobId == entry.jobId }) { "Next done ${gap(entry, it)} later" }
                }
                add(after.firstOrNull { it.type == EntryType.FAULT }) { "${it.code} ${it.faultAction?.label?.lowercase()} ${gap(entry, it)} later" }
            }
            EntryType.OIL -> {
                add(before.firstOrNull { it.isOilChange }) { "Last oil change, ${gap(it, entry)} before" }
                add(before.firstOrNull { it.oilAction != null }) { "Previous oil check or top-up, ${gap(it, entry)} before" }
            }
            EntryType.PART_FITTED ->
                add(after.firstOrNull { it.type == EntryType.PART_REMOVED && it.partId == entry.partId }) { "Came off ${gap(entry, it)} later" }
            EntryType.PART_REMOVED ->
                add(before.firstOrNull { it.type == EntryType.PART_FITTED && it.partId == entry.partId }) { "Fitted ${gap(it, entry)} earlier" }
            EntryType.SYMPTOM -> {
                if (entry.seriesId != null) {
                    add(before.firstOrNull { it.seriesId == entry.seriesId }) { "Noticed before, ${gap(it, entry)} earlier" }
                    add(after.firstOrNull { it.seriesId == entry.seriesId }) { "Noticed again ${gap(entry, it)} later" }
                }
                add(before.firstOrNull { it.changesTheCar }) { "Last work on the car, ${gap(it, entry)} before" }
                add(before.firstOrNull { it.type == EntryType.FAULT }) { "${it.code} ${it.faultAction?.label?.lowercase()} ${gap(it, entry)} before" }
            }
            EntryType.FUEL -> add(before.firstOrNull { it.type == EntryType.FUEL }) { "Previous fill-up, ${gap(it, entry)} before" }
            EntryType.MOT, EntryType.TAX, EntryType.INSURANCE ->
                add(before.firstOrNull { it.type == entry.type }) { "Previous ${entry.type.label}, ${gap(it, entry)} before" }
            else -> Unit
        }
        return out
    }

    /** "89 miles", or "about 90 miles" when either end is an estimate, or days when there's no mileage. */
    fun gap(from: Moment, to: Moment): String {
        if (from.miles != null && to.miles != null && to.miles >= from.miles) {
            val miles = to.miles - from.miles
            if (!from.milesEstimated && !to.milesEstimated) return milesText(miles)
            if (miles > 0) return "about ${milesText(miles)}"
        }
        val days = from.date.daysTo(to.date)
        return when {
            days == 0L -> "the same day"
            from.dateApprox || to.dateApprox -> "about ${daysText(days)}"
            else -> daysText(days)
        }
    }

    /** Symptoms nobody has marked as sorted. The same one logged several times counts once, by its latest entry. */
    fun openSymptoms(all: List<Moment>): List<Moment> = all.filter { it.type == EntryType.SYMPTOM }
        .sortedWith(STORY_ORDER).groupBy { it.seriesId ?: it.id }.values.map { it.last() }.filter { !it.resolved }

    /** Codes whose latest entry is "seen", so nobody has cleared them since. */
    fun openCodes(all: List<Moment>): List<Moment> = all.filter { it.type == EntryType.FAULT && it.code != null }
        .sortedWith(STORY_ORDER).groupBy { it.code }.values.map { it.last() }
        .filter { it.faultAction == FaultAction.SEEN }
}
