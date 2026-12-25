package uk.motormate.app.domain

import kotlinx.serialization.Serializable
import uk.motormate.app.data.Attachment
import uk.motormate.app.data.FullEntry
import uk.motormate.app.data.Job
import uk.motormate.app.data.Link
import uk.motormate.app.data.Mod
import uk.motormate.app.data.Part
import uk.motormate.app.data.newId
import uk.motormate.core.BuildPlan
import uk.motormate.core.CarSystem
import uk.motormate.core.EntryType
import uk.motormate.core.ModStatus
import uk.motormate.core.PlannedMod

@Serializable
data class SessionStep(val id: String, val text: String, val done: Boolean = false, val note: String = "", val photos: List<Attachment> = emptyList())

@Serializable
data class Tool(val name: String, val ready: Boolean = false)

/** A job being done right now. It's kept in a file as it goes, so a flat battery or a phone call loses nothing. */
@Serializable
data class Session(
    /** Also the id of the timeline entry it turns into, so photos can be tied to it from the start. */
    val id: String,
    val vehicleId: String,
    val title: String,
    val jobId: String? = null,
    val modIds: List<String> = emptyList(),
    val tools: List<Tool> = emptyList(),
    val steps: List<SessionStep> = emptyList(),
    val at: String? = null,
    val startedAt: Long,
    val ranMs: Long = 0,
    /** When the clock last started, or null while it's paused. */
    val runningSince: Long? = null,
) {
    fun elapsed(now: Long): Long = ranMs + (runningSince?.let { (now - it).coerceAtLeast(0) } ?: 0)
    fun pause(now: Long) = copy(ranMs = elapsed(now), runningSince = null)
    fun resume(now: Long) = if (runningSince != null) this else copy(runningSince = now)

    /** The step on show: the one picked, or the first that isn't done. */
    val current: SessionStep? get() = steps.firstOrNull { it.id == at } ?: steps.firstOrNull { !it.done }
    val photos get() = steps.flatMap { it.photos }

    fun change(stepId: String, block: (SessionStep) -> SessionStep) = copy(steps = steps.map { if (it.id == stepId) block(it) else it })

    fun tick(stepId: String): Session {
        val next = change(stepId) { it.copy(done = !it.done) }
        return next.copy(at = null)
    }

    fun notes(now: Long): String = listOfNotNull(
        "Took ${minutesText(elapsed(now))}.".takeIf { elapsed(now) >= 60_000 },
        steps.filter { it.note.isNotBlank() }.joinToString("\n") { "${it.text}: ${it.note.trim()}" }.ifBlank { null },
        steps.filter { !it.done }.joinToString("; ") { it.text }.ifBlank { null }?.let { "Not ticked off: $it." },
    ).joinToString("\n")

    companion object {
        fun of(job: Job, now: Long) = Session(
            newId(), job.vehicleId, job.name, jobId = job.id, tools = BuildPlan.lines(job.tools).map { Tool(it) },
            steps = BuildPlan.lines(job.steps).map { SessionStep(newId(), it) }, startedAt = now, runningSince = now,
        )

        fun of(mods: List<Mod>, now: Long) = Session(
            newId(), mods.first().vehicleId, mods.joinToString(" and ") { it.name }, modIds = mods.map { it.id },
            tools = mods.flatMap { BuildPlan.lines(it.tools) }.distinctBy { it.lowercase() }.map { Tool(it) },
            steps = BuildPlan.steps(mods.map(Mod::planned)).map { SessionStep(newId(), it) }, startedAt = now, runningSince = now,
        )
    }
}

fun Mod.planned() = PlannedMod(id, name, BuildPlan.lines(comesOff))

fun minutesText(ms: Long): String {
    val m = ms / 60_000
    fun s(n: Long, word: String) = "$n $word${if (n == 1L) "" else "s"}"
    return if (m < 60) s(m, "minute") else s(m / 60, "hour") + if (m % 60 == 0L) "" else " " + s(m % 60, "minute")
}

@Serializable
data class NewPart(val id: String, val name: String = "", val brand: String = "", val price: String = "", val replaces: String? = null)

/** What's asked at the end of a job. */
@Serializable
data class FinishForm(
    val odometer: String = "", val keepOddReading: Boolean = false, val cost: String = "", val notes: String = "",
    val oilChange: Boolean = false, val parts: List<NewPart> = emptyList(),
) {
    sealed interface Result {
        data class Problem(val text: String, val oddReading: Boolean = false) : Result

        /** Everything to write, in order. */
        data class Ready(val entries: List<Pair<FullEntry, Part?>>, val links: List<Link>, val mods: List<Mod>, val job: Job?) : Result
    }

    fun build(s: Session, view: CarView, now: Long): Result {
        val out = mutableListOf<Pair<FullEntry, Part?>>()
        val links = mutableListOf<Link>()
        val job = view.job(s.jobId)
        val mods = s.modIds.mapNotNull(view::mod)

        /** Every entry goes through the same checks as one typed by hand. */
        fun add(form: EntryForm): Result.Problem? {
            val f = form.copy(odometer = odometer, keepOddReading = keepOddReading, createdAt = now + out.size)
            return when (val r = f.build(view)) {
                is EntryForm.Result.Problems -> Result.Problem(r.oddReading ?: r.byField.values.first(), r.oddReading != null)
                is EntryForm.Result.Ready -> { out += r.entry to r.part; null }
            }
        }

        val written = listOfNotNull(notes.trim().ifBlank { null }, s.notes(now).ifBlank { null }).joinToString("\n")
        if (mods.isEmpty()) {
            add(
                EntryForm.new(EntryType.SERVICE, view, job = job?.id).copy(
                    id = s.id, title = s.title, cost = cost, notes = written, oilChange = oilChange, system = job?.system ?: CarSystem.ENGINE,
                    photos = s.photos,
                ),
            )?.let { return it }
        } else mods.forEachIndexed { i, m ->
            // The session's photos and notes sit on the first one, and the rest point at it.
            val first = i == 0
            add(
                EntryForm.new(EntryType.MOD, view).copy(
                    id = if (first) s.id else newId(), title = m.name, cost = view.priceOf(m).let { p -> if (p == 0) "" else "${p / 100}.${(p % 100).toString().padStart(2, '0')}" },
                    notes = if (first) written else "", photos = if (first) s.photos else emptyList(),
                ),
            )?.let { return it }
            if (!first) links += Link(newId(), out.last().first.entry.id, s.id, "Done in the same session")
        }
        parts.filter { it.name.isNotBlank() }.forEach { p ->
            val old = view.part(p.replaces)
            if (old != null) {
                add(EntryForm.new(EntryType.PART_REMOVED, view, part = old.id).copy(notes = "Replaced during ${s.title}"))?.let { return it }
                links += Link(newId(), out.last().first.entry.id, s.id, "Came off during this job")
            }
            add(
                EntryForm.new(EntryType.PART_FITTED, view).copy(
                    partName = p.name, brand = p.brand, cost = p.price, system = old?.system ?: job?.system ?: CarSystem.ENGINE,
                ),
            )?.let { return it.copy(text = "${p.name}: ${it.text}") }
            links += Link(newId(), out.last().first.entry.id, s.id, "Fitted during this job")
        }
        val fitted = mods.mapIndexed { i, m -> m.copy(status = ModStatus.FITTED, entryId = out[i].first.entry.id) }
        // Steps thought of along the way are there next time.
        val learnt = job?.copy(steps = s.steps.joinToString("\n") { it.text }, tools = s.tools.joinToString("\n") { it.name })
        return Result.Ready(out, links, fitted, learnt)
    }
}
