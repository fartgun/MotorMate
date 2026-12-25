package uk.motormate.app.domain

import uk.motormate.app.data.Cause
import uk.motormate.core.CaseFile
import uk.motormate.core.CaseState
import uk.motormate.core.EntryType
import uk.motormate.core.Story
import uk.motormate.core.Verdict
import uk.motormate.core.changesTheCar
import uk.motormate.core.grouped
import uk.motormate.core.uk

/** A printed page described in plain terms, so its contents can be tested without drawing anything. */
data class Doc(val title: String, val subtitle: String, val blocks: List<Block>, val footer: String = "") {
    sealed interface Block
    data class Heading(val text: String) : Block
    data class Para(val text: String, val faded: Boolean = false, val keepWithNext: Boolean = false) : Block

    /** Columns share the width by [weights]. */
    data class Table(val weights: List<Int>, val header: List<String>, val rows: List<List<String>>) : Block
    data class Bars(val bars: List<Bar>) : Block
    data class Bar(val label: String, val value: Int, val text: String, val open: Boolean = false)

    /** Photos by file name, printed [across] to a row. */
    data class Pictures(val fileNames: List<String>, val across: Int = 3) : Block
}

fun CarView.carLine(): String {
    val v = vehicle
    return listOfNotNull(
        v.year?.toString(), v.make.ifBlank { null }, v.model.ifBlank { null }, v.engine.ifBlank { null },
        v.fuel.lowercase().ifBlank { null }, v.gearbox.lowercase().ifBlank { null },
    ).joinToString(" ").ifBlank { v.name }
}

private fun CarView.milesWord(e: uk.motormate.app.data.FullEntry): String {
    val m = milesFor(e) ?: return ""
    return (if (m.atMost) "< " else if (m.estimated) "~" else "") + m.miles.grouped()
}

/** One page about a fault, for handing to a garage. It reports what was seen and done, and leaves the diagnosis to them. */
fun CarView.mechanicSummary(case: CaseFile): Doc {
    val blocks = mutableListOf<Doc.Block>()
    val meaning = meaningOf(case.code)
    if (meaning != null) blocks += Doc.Para(meaning.first)
    blocks += Doc.Para(
        buildString {
            append("Seen ${times(case.timesSeen)}")
            case.firstSeen?.let { append(", first on ${it.date.uk()}") }
            append(". Cleared ${times(case.timesCleared)}. ")
            append(if (case.state == CaseState.OPEN) "It is showing now." else "It isn't showing at the moment.")
            case.comparison()?.let { append(" $it") }
        },
    )
    if (case.rounds.isNotEmpty()) {
        blocks += Doc.Heading("Distance until it came back")
        blocks += Doc.Bars(gapBars(case))
    }

    val causes = causesOf(case.code)
    val looked = causes.filter { it.verdict != Verdict.POSSIBLE || it.evidence.isNotBlank() }
    if (looked.isNotEmpty()) {
        blocks += Doc.Heading("Checked so far")
        blocks += Doc.Table(listOf(4, 2, 5), listOf("Possible cause", "Result", "What was found"), looked.map { listOf(it.name, it.verdict.label, evidenceText(it)) })
    }

    blocks += Doc.Heading("What happened, newest first")
    val from = case.firstSeen?.date ?: case.rounds.first().cleared.date
    val lastOil = moments.filter { it.isOilChange && it.date <= from }.maxByOrNull { it.date }?.id
    val rows = entries.filter { e ->
        val m = moments.first { it.id == e.entry.id }
        m.id == lastOil || (m.date >= from && (m.code != null || m.changesTheCar || m.oilAction != null || m.type == EntryType.SYMPTOM))
    }
    blocks += Doc.Table(
        listOf(2, 2, 7), listOf("Date", "Miles", "What"),
        rows.take(MAX_ROWS).map { e ->
            val extra = listOfNotNull(e.fault?.readings?.ifBlank { null }?.let { "Readings: $it" }, e.entry.notes.ifBlank { null })
            listOf((if (e.entry.dateApprox) "~" else "") + e.entry.date.uk(), milesWord(e), (listOf(titleOf(e)) + extra).joinToString(". "))
        },
    )
    if (rows.size > MAX_ROWS) blocks += Doc.Para("${rows.size - MAX_ROWS} older entries left out.", faded = true)

    val symptoms = Story.openSymptoms(moments)
    if (symptoms.isNotEmpty()) {
        blocks += Doc.Heading("Other symptoms at the moment")
        symptoms.forEach { s ->
            val first = seriesOf(entry(s.id)!!).first()
            val conditions = entry(s.id)!!.symptom?.happensWhen?.let { ", ${it.label.lowercase()}" }.orEmpty()
            blocks += Doc.Para("${s.title}$conditions. First noted ${first.entry.date.uk()}.")
        }
    }
    val miles = now?.let { (if (it.atLeast) "at least " else if (it.estimated) "about " else "") + "${it.miles.grouped()} miles" }
    return Doc(
        "Fault ${case.code}",
        listOfNotNull(carLine(), vehicle.registration.ifBlank { null }, miles, "printed ${today.uk()}").joinToString(" · "),
        blocks, "Kept by the owner in MotorMate. ~ marks an estimate. This is a record, not a diagnosis.",
    )
}

fun CarView.gapBars(case: CaseFile): List<Doc.Bar> {
    // Miles if every round has them, otherwise days, so bars are always comparing like with like.
    val byMiles = case.rounds.all { it.gap.miles != null }
    return case.rounds.map { r ->
        val label = "Cleared ${r.cleared.date.uk()}" + if (r.work.isEmpty()) "" else ", after ${r.work.joinToString(", ") { it.title.replaceFirstChar(Char::lowercase) }}"
        Doc.Bar(label, if (byMiles) r.gap.miles!! else r.gap.days.toInt(), r.gap.text() + if (r.seen == null) " so far" else "", r.seen == null)
    }
}

fun CarView.evidenceText(c: Cause): String =
    listOfNotNull(c.evidence.ifBlank { null }, c.evidenceEntryId?.let(::entry)?.let { "${titleOf(it)}, ${it.entry.date.uk()}" }).joinToString(". ")

private fun times(n: Int) = when (n) { 0 -> "never"; 1 -> "once"; 2 -> "twice"; else -> "$n times" }

private const val MAX_ROWS = 18
