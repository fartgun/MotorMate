package uk.motormate.app.domain

import uk.motormate.app.data.Cause
import uk.motormate.app.data.CodeNote
import uk.motormate.app.data.Entry
import uk.motormate.app.data.FullEntry
import uk.motormate.app.data.Job
import uk.motormate.app.data.Link
import uk.motormate.app.data.Mod
import uk.motormate.app.data.ModBatch
import uk.motormate.app.data.ModPart
import uk.motormate.app.data.MotItem
import uk.motormate.app.data.Part
import uk.motormate.app.data.Spec
import uk.motormate.app.data.Vehicle
import uk.motormate.core.CarSystem
import uk.motormate.core.CaseFile
import uk.motormate.core.CaseFiles
import uk.motormate.core.Connection
import uk.motormate.core.CostItem
import uk.motormate.core.CarValue
import uk.motormate.core.FillUp
import uk.motormate.core.Fuel
import uk.motormate.core.FuelSummary
import uk.motormate.core.Tank
import uk.motormate.core.TrueCost
import uk.motormate.core.Costs
import uk.motormate.core.Due
import uk.motormate.core.EntryType
import uk.motormate.core.Estimate
import uk.motormate.core.FaultCodes
import uk.motormate.core.Health
import uk.motormate.core.IntervalRule
import uk.motormate.core.Intervals
import uk.motormate.core.JobDue
import uk.motormate.core.KnownCauses
import uk.motormate.core.LastDone
import uk.motormate.core.BuildPlan
import uk.motormate.core.ModStatus
import uk.motormate.core.Moment
import uk.motormate.core.SharedWork
import uk.motormate.core.MotText
import uk.motormate.core.OilAction
import uk.motormate.core.OilPoint
import uk.motormate.core.OilSummary
import uk.motormate.core.OilUse
import uk.motormate.core.Odometer
import uk.motormate.core.Reading
import uk.motormate.core.Status
import uk.motormate.core.STORY_ORDER
import uk.motormate.core.Story
import uk.motormate.core.SystemHealth
import uk.motormate.core.Usage
import uk.motormate.core.changesTheCar
import uk.motormate.core.daysText
import uk.motormate.core.milesText
import uk.motormate.core.uk
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import java.util.UUID
import kotlin.math.roundToInt

/** Everything stored about one car, exactly as saved. */
data class CarData(
    val vehicle: Vehicle,
    val entries: List<FullEntry> = emptyList(),
    val parts: List<Part> = emptyList(),
    val jobs: List<Job> = emptyList(),
    val specs: List<Spec> = emptyList(),
    val links: List<Link> = emptyList(),
    val codeNotes: List<CodeNote> = emptyList(),
    val causes: List<Cause> = emptyList(),
    val batches: List<ModBatch> = emptyList(),
    val mods: List<Mod> = emptyList(),
    val modParts: List<ModPart> = emptyList(),
)

/** A mileage to show: typed, or an estimate that must be displayed as one. */
data class ShownMiles(val miles: Int, val basis: Estimate.Basis? = null) {
    val estimated get() = basis != null
    val atMost get() = basis == Estimate.Basis.AT_MOST
    val atLeast get() = basis == Estimate.Basis.AT_LEAST

    /** Good enough to count miles with. */
    val usable get() = !atMost
}

data class NextUp(val title: String, val reason: String, val urgency: Double, val target: Target) {
    sealed interface Target {
        data class OpenJob(val id: String) : Target
        data class OpenEntry(val id: String) : Target
        data class OpenCase(val code: String) : Target
        data object OpenMoney : Target
        data object OpenMot : Target
        data class OpenMod(val id: String) : Target
        data object LogOil : Target
    }
}

data class Renewal(val type: EntryType, val entryId: String, val expires: LocalDate, val daysLeft: Long)

/** One thing testers noted, on every date it came up, newest first. */
data class MotStory(val item: MotItem, val dates: List<LocalDate>, val onLatest: Boolean, val job: Job?) {
    val repeats get() = dates.size > 1
    val open get() = job != null && !job.finished
}

data class PartLife(
    val part: Part,
    val fitted: FullEntry?,
    val removed: FullEntry?,
    val miles: Int?,
    val milesEstimated: Boolean,
    val days: Long?,
    /** Only once the part is off: until then the answer keeps improving. */
    val pencePerMile: Double?,
)

/**
 * One car's data joined up. It is rebuilt from scratch whenever anything changes, so there are no
 * stored conclusions that could go stale. Plain Kotlin, no Android, so it can be tested quickly.
 */
class CarView(val data: CarData, val today: LocalDate, private val oilCheckEveryDays: Int = 14) {
    val vehicle = data.vehicle

    /** Newest first. */
    val entries: List<FullEntry> = data.entries.sortedWith(compareByDescending<FullEntry> { it.entry.date }.thenByDescending { it.entry.createdAt })
    private val byId = entries.associateBy { it.entry.id }
    private val partById = data.parts.associateBy { it.id }

    val readings: List<Reading> = entries.filter { !it.entry.odometerSuspect }.flatMap { e ->
        listOfNotNull(e.entry.odometer, e.shift?.odometerStart).map { Reading(e.entry.id, e.entry.date, it) }
    }

    val now: ShownMiles? = shown(null, today)

    val moments: List<Moment> = entries.map(::moment)
    private val momentById = moments.associateBy { it.id }

    val jobs: List<JobDue> = data.jobs.filter { !it.finished }.map { JobDue(it.id, it.name, it.system, dueFor(it)) }
        .sortedByDescending { it.due.urgency }

    val oilPoints: List<OilPoint> = entries.reversed().filter { it.oil != null || it.service?.oilChange == true }.map { e ->
        OilPoint(e.entry.date, milesFor(e)?.takeIf { it.usable }?.miles, e.oil?.levelPercent, e.oil?.addedMl, e.service?.oilChange == true, e.entry.id)
    }
    val oilUse: OilSummary =
        OilUse.summary(oilPoints, today, now?.takeIf { it.usable }?.miles, Odometer.milesPerDay(readings), vehicle.oilRangeMl)

    private val nowMoment = CaseFiles.today(today, now?.takeIf { it.usable }?.miles, now?.estimated == true)
    val cases: List<CaseFile> = CaseFiles.all(moments, nowMoment)

    val health: List<SystemHealth> = Health.of(today, moments, jobs, oilCheckEveryDays, oilUse)

    val renewals: List<Renewal> = listOf(EntryType.MOT, EntryType.TAX, EntryType.INSURANCE).mapNotNull { type ->
        entries.firstOrNull { it.entry.type == type && it.renewal?.expiresOn != null }?.let {
            val expires = it.renewal!!.expiresOn!!
            Renewal(type, it.entry.id, expires, ChronoUnit.DAYS.between(today, expires))
        }
    }

    private val costItems = entries.mapNotNull { e -> e.entry.costPence?.let { CostItem(e.entry.date, e.entry.type, it, e.renewal?.expiresOn) } }
    val spentLast30Days: Int = Costs.spentLast30Days(today, costItems)

    /** What was paid for the car against what it's worth, when both are known. */
    val value: CarValue? = entries.lastOrNull { it.entry.type == EntryType.PURCHASE }?.let { bought ->
        val paid = bought.entry.costPence
        val worth = vehicle.valuePence
        val asOf = vehicle.valueOn
        if (paid == null || worth == null || asOf == null || asOf < bought.entry.date) null else CarValue(paid, bought.entry.date, worth, asOf)
    }

    /** Over the last so many days, or for as long as the car has been owned. */
    fun trueCost(lastDays: Long? = null): TrueCost? = Costs.trueCost(today, costItems, readings, value, lastDays)

    val fuel: FuelSummary = Fuel.summary(
        entries.filter { it.fuel != null }.map { e ->
            FillUp(e.entry.id, e.entry.date, e.entry.odometer?.takeIf { !e.entry.odometerSuspect }, e.fuel!!.ml, e.entry.costPence, e.fuel.fullTank, e.fuel.missedPrevious)
        },
    )

    /** Things on the timeline that could go with a drop in mpg. Offered as places to look, never as the reason. */
    fun fuelClues(tank: Tank): List<Moment> {
        val during = moments.filter { it.date >= tank.from.date && it.date <= tank.to.date }
        val open = Story.openCodes(moments).filter { it.date <= tank.to.date }
        return (open + during.filter { it.code != null || it.type == EntryType.SYMPTOM || it.changesTheCar || (it.oilPercent ?: 100) <= 0 })
            .distinctBy { it.id }.sortedWith(STORY_ORDER)
    }

    /** Every MOT, newest first. A pass comes before a fail on the same day, because the retest was later. */
    val mots: List<FullEntry> = entries.filter { it.entry.type == EntryType.MOT }
        .sortedWith(compareByDescending<FullEntry> { it.entry.date }.thenByDescending { it.renewal?.passed == true }.thenByDescending { it.entry.createdAt })

    /** What testers have said, grouped by wording, most recent first. */
    val motFindings: List<MotStory> = mots.flatMap { m -> m.motItems.map { it to m.entry } }.groupBy { MotText.key(it.first.text) }.values.map { said ->
        MotStory(said.first().first, said.map { it.second.date }.distinct(), said.any { it.second.id == mots.first().entry.id }, said.firstNotNullOfOrNull { data.jobs.firstOrNull { j -> j.id == it.first.jobId } })
    }

    fun mod(id: String?): Mod? = data.mods.firstOrNull { it.id == id }
    fun partsOf(mod: Mod): List<ModPart> = data.modParts.filter { it.modId == mod.id }
    fun priceOf(mod: Mod): Int = partsOf(mod).sumOf { it.pricePence ?: 0 }

    /** Mods still to do that need the same things taken off. */
    val sharedWork: List<SharedWork> = BuildPlan.shared(data.mods.filter { it.status != ModStatus.FITTED }.map(Mod::planned))

    /** Fitted, but the insurer hasn't been told. */
    val untoldMods: List<Mod> = data.mods.filter { it.status == ModStatus.FITTED && it.insurerToldOn == null }

    /** Miles driven for work in the last [days], from imported or typed shifts. */
    fun workMiles(days: Long): Int = entries.filter { it.shift != null && it.entry.date > today.minusDays(days) }.sumOf { it.shift!!.milesTenths } / 10

    val nextUp: List<NextUp> = buildNextUp()

    fun entry(id: String): FullEntry? = byId[id]
    fun part(id: String?): Part? = partById[id]
    fun job(id: String?): Job? = data.jobs.firstOrNull { it.id == id }

    fun milesFor(entry: FullEntry): ShownMiles? = shown(entry.entry.odometer?.takeIf { !entry.entry.odometerSuspect }, entry.entry.date)

    fun milesOn(date: LocalDate): ShownMiles? = shown(null, date)

    fun connections(entryId: String): List<Connection> {
        val manual = data.links.mapNotNull { link ->
            val other = when (entryId) {
                link.fromId -> link.toId
                link.toId -> link.fromId
                else -> null
            }
            other?.let { Connection(it, link.note.ifBlank { "Linked by you" }) }
        }
        val automatic = momentById[entryId]?.let { Story.connections(it, moments) }.orEmpty()
        return manual + automatic.filter { a -> manual.none { it.otherId == a.otherId } }
    }

    /** Saved causes, plus the published ones for this code that haven't been looked at yet. Cheapest check first. */
    fun causesOf(code: String): List<Cause> {
        val saved = data.causes.filter { it.code == code }
        val rest = KnownCauses.of(code).map { c ->
            // The same id every time, so ticking it on two phones doesn't make two of it.
            val id = UUID.nameUUIDFromBytes("${vehicle.id}/$code/${c.name}".toByteArray()).toString()
            Cause(id, vehicle.id, code, c.name, c.test, c.effort, c.source)
        }.filter { c -> saved.none { it.id == c.id } }
        return (saved + rest).sortedWith(compareBy<Cause> { it.effort.ordinal }.thenBy { it.createdAt == 0L }.thenBy { it.name })
    }

    /** Each symptom with every time it was logged, oldest first. The ones still open come first. */
    val symptoms: List<List<FullEntry>> = entries.filter { it.symptom != null }.groupBy { it.symptom!!.seriesId ?: it.entry.id }.values
        .map { it.reversed() }.sortedWith(compareBy<List<FullEntry>> { it.last().symptom!!.resolvedOn != null }.thenByDescending { it.last().entry.date })

    fun workBetween(from: Entry, to: Entry): List<Moment> =
        moments.filter { it.changesTheCar && it.date >= from.date && it.date <= to.date && it.id != from.id && it.id != to.id }.sortedWith(STORY_ORDER)

    fun seriesOf(e: FullEntry): List<FullEntry> = symptoms.firstOrNull { s -> s.any { it.entry.id == e.entry.id } }.orEmpty()

    fun meaningOf(code: String): Pair<String, String>? =
        FaultCodes.checkedMeaning(code)?.let { it.meaning to it.source } ?: data.codeNotes.firstOrNull { it.code == code }?.let { it.meaning to it.source }

    fun titleOf(e: FullEntry): String {
        val typed = e.entry.title
        return when (e.entry.type) {
            EntryType.FAULT -> e.fault?.let { "${it.code} ${it.action.label.lowercase()}" } ?: "Fault code"
            EntryType.OIL -> when (e.oil?.action) {
                OilAction.TOP_UP -> "Oil topped up"
                else -> e.oil?.levelPercent?.let(::oilLevelText) ?: "Oil checked"
            }
            EntryType.PART_FITTED -> "${part(e.partEvent?.partId)?.name ?: typed.ifBlank { "Part" }} fitted"
            EntryType.PART_REMOVED -> "${part(e.partEvent?.partId)?.name ?: typed.ifBlank { "Part" }} removed"
            EntryType.SHIFT -> e.shift?.let { "Work shift, ${it.employer}" } ?: "Work shift"
            EntryType.MOT -> when (e.renewal?.passed) {
                true -> "MOT passed"
                false -> "MOT failed"
                null -> "MOT"
            }
            else -> typed.ifBlank { e.entry.type.label }
        }
    }

    fun lifeOf(part: Part): PartLife {
        val events = entries.filter { it.partEvent?.partId == part.id }
        val fitted = events.firstOrNull { it.entry.type == EntryType.PART_FITTED }
        val removed = events.firstOrNull { it.entry.type == EntryType.PART_REMOVED }
        val end = removed?.entry?.date ?: today
        val from = fitted?.let(::milesFor)?.takeIf { it.usable }
        val to = (if (removed != null) milesFor(removed) else now)?.takeIf { it.usable }
        val miles = if (from != null && to != null) (to.miles - from.miles).takeIf { it >= 0 } else null
        return PartLife(
            part, fitted, removed, miles,
            milesEstimated = from?.estimated == true || to?.estimated == true,
            days = fitted?.let { ChronoUnit.DAYS.between(it.entry.date, end) },
            pencePerMile = if (removed != null && miles != null && miles > 0) part.pricePence?.let { it.toDouble() / miles } else null,
        )
    }

    fun ruleOf(job: Job) = IntervalRule(job.everyMiles, job.everyMonths, job.workMilePercent)

    fun lastDone(job: Job): FullEntry? = entries.firstOrNull { it.service?.jobId == job.id }

    /** Codes logged before, most recent first, for one-tap entry. */
    val recentCodes: List<String> = entries.mapNotNull { it.fault?.code }.distinct().take(4)

    private fun dueFor(job: Job): Due {
        val last = lastDone(job)
        val lastMiles = last?.let(::milesFor)?.takeIf { it.usable }?.miles
        val workMiles = if (last == null) 0 else entries.filter { it.shift != null && it.entry.date > last.entry.date }.sumOf { it.shift!!.milesTenths } / 10
        return Intervals.due(
            ruleOf(job), last?.let { LastDone(it.entry.date, lastMiles) },
            Usage(today, now?.miles, Odometer.milesPerDay(readings), workMiles), job.dueOn, job.dueMiles,
        )
    }

    private fun shown(typed: Int?, date: LocalDate): ShownMiles? {
        if (typed != null) return ShownMiles(typed)
        val e = Odometer.estimate(date, readings) ?: return null
        return ShownMiles(e.miles, e.basis)
    }

    private fun moment(e: FullEntry): Moment {
        val miles = milesFor(e)?.takeIf { it.usable }
        return Moment(
            id = e.entry.id, type = e.entry.type, date = e.entry.date, order = e.entry.createdAt,
            miles = miles?.miles, milesEstimated = miles?.estimated == true, title = titleOf(e),
            system = e.service?.system ?: e.symptom?.system ?: part(e.partEvent?.partId)?.system
                ?: e.fault?.let { FaultCodes.system(it.code) } ?: if (e.oil != null) CarSystem.OIL else null,
            code = e.fault?.code, faultAction = e.fault?.action,
            oilAction = e.oil?.action, oilPercent = e.oil?.levelPercent, isOilChange = e.service?.oilChange == true,
            jobId = e.service?.jobId, partId = e.partEvent?.partId,
            danger = e.symptom?.danger, resolved = e.symptom?.resolvedOn != null,
            seriesId = e.symptom?.let { it.seriesId ?: e.entry.id }, dateApprox = e.entry.dateApprox,
        )
    }

    private fun buildNextUp(): List<NextUp> {
        val out = mutableListOf<NextUp>()
        Story.openSymptoms(moments).filter { it.danger != null }.forEach {
            out += NextUp(it.danger!!.label, it.danger!!.advice, 100.0, NextUp.Target.OpenEntry(it.id))
        }
        val oil = health.first { it.system == CarSystem.OIL }
        if (oil.status == Status.STOP) out += NextUp("Top up the oil", oil.reasons.first(), 50.0, NextUp.Target.LogOil)
        else oil.reasons.firstOrNull { it.startsWith("Oil not checked") || it.startsWith("No oil check") || it.startsWith("Oil is probably") }
            ?.let { out += NextUp("Check the oil", it, 1.5, NextUp.Target.LogOil) }
        Story.openCodes(moments).forEach { m ->
            val why = Story.connections(m, moments).firstOrNull { c -> momentById[c.otherId]?.code == m.code }?.text
            out += NextUp("Look into ${m.code}", why ?: "Seen ${m.date.uk()}", 1.4, NextUp.Target.OpenCase(m.code!!))
        }
        fuel.drop?.takeIf { it.tank.to.date >= today.minusDays(30) }?.let {
            out += NextUp("Look into the mpg", "The last tank did ${it.tank.mpg.roundToInt()} mpg, ${it.percent}% below the usual ${it.usual.roundToInt()}", 1.2, NextUp.Target.OpenMoney)
        }
        renewals.filter { it.daysLeft <= 60 }.forEach {
            val reason = if (it.daysLeft < 0) "Ran out ${it.expires.uk()}" else "Runs out in ${daysText(it.daysLeft)}, on ${it.expires.uk()}"
            val target = if (it.type == EntryType.MOT) NextUp.Target.OpenMot else NextUp.Target.OpenEntry(it.entryId)
            out += NextUp("Renew ${it.type.inSentence}", reason, if (it.daysLeft < 0) 40.0 else 2.0 - it.daysLeft / 40.0, target)
        }
        untoldMods.forEach { out += NextUp("Tell your insurer: ${it.name}", "It's fitted, and not telling them can make the policy invalid", 3.0, NextUp.Target.OpenMod(it.id)) }
        jobs.filter { it.due.state != Due.State.OK }.forEach {
            out += NextUp(it.name, it.due.reason, it.due.urgency, NextUp.Target.OpenJob(it.jobId))
        }
        return out.sortedByDescending { it.urgency }
    }

    companion object {
        fun oilLevelText(percent: Int): String = when {
            percent < 0 -> "Oil below the minimum mark"
            percent == 0 -> "Oil at the minimum mark"
            percent < 40 -> "Oil in the lower part of the range"
            percent <= 70 -> "Oil around half way"
            percent <= 100 -> "Oil near the maximum mark"
            else -> "Oil above the maximum mark"
        }
    }
}

val EntryType.inSentence: String get() = if (this == EntryType.MOT) "MOT" else label.lowercase()

fun PartLife.summary(): String {
    val bits = listOfNotNull(
        miles?.let { (if (milesEstimated) "about " else "") + milesText(it) },
        days?.let(::daysText),
        pencePerMile?.let { String.format(java.util.Locale.UK, "%.1fp a mile", it) },
    )
    return bits.joinToString(", ").ifBlank { "No fitting date yet" }
}

data class Reminder(val key: String, val title: String, val text: String)

object Reminders {
    /** What to notify about today. [sent] holds the keys already used, so nothing is sent twice. */
    fun plan(view: CarView, sent: Set<String>, oilCheckEveryDays: Int): List<Reminder> {
        val car = view.vehicle.name
        val out = mutableListOf<Reminder>()
        view.renewals.forEach { r ->
            val base = "renewal:${r.entryId}:${r.expires}"
            val label = r.type.inSentence
            if (r.daysLeft < 0) {
                out += Reminder("$base:expired", "$car: $label has run out", "It ran out on ${r.expires.uk()}.")
            } else {
                val already = sent.filter { it.startsWith("$base:") }.mapNotNull { it.substringAfterLast(':').toIntOrNull() }.toSet()
                uk.motormate.core.Renewals.reminderDue(r.expires, view.today, already)?.let {
                    val left = if (r.daysLeft == 0L) "today" else "in ${daysText(r.daysLeft)}"
                    out += Reminder("$base:$it", "$car: $label runs out $left", "Renew it by ${r.expires.uk()}.")
                }
            }
        }
        view.jobs.filter { it.due.state == Due.State.OVERDUE || it.due.state == Due.State.SOON }.forEach { j ->
            val last = view.job(j.jobId)?.let(view::lastDone)?.entry?.date
            out += Reminder("job:${j.jobId}:$last:${j.due.state}", "$car: ${j.name}", j.due.reason)
        }
        view.untoldMods.forEach { out += Reminder("insurer:${it.id}", "$car: tell your insurer", "${it.name} is fitted. Not telling them about a modification can make the policy invalid.") }
        val lastOil = view.moments.filter { it.isOilChange || it.oilAction != null }.maxWithOrNull(STORY_ORDER)?.date
        if (lastOil != null) {
            val days = ChronoUnit.DAYS.between(lastOil, view.today)
            if (view.oilUse.checkNow) {
                val left = view.oilUse.milesToMin ?: 0
                out += Reminder("oilLow:${view.vehicle.id}:$lastOil", "$car: check the oil", "At the rate it's been going down, it could reach the minimum mark in about ${milesText(left)}.")
            } else if (days > oilCheckEveryDays) {
                out += Reminder("oil:${view.vehicle.id}:$lastOil:${days / oilCheckEveryDays}", "$car: check the oil", "It hasn't been checked for ${daysText(days)}.")
            }
        }
        return out.filter { it.key !in sent }
    }
}
