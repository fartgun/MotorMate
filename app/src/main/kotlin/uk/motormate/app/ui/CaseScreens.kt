package uk.motormate.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.dp
import uk.motormate.app.data.Cause
import uk.motormate.app.data.isPicture
import uk.motormate.app.data.newId
import uk.motormate.app.domain.CarView
import uk.motormate.app.domain.Doc
import uk.motormate.app.domain.evidenceText
import uk.motormate.app.domain.gapBars
import uk.motormate.app.domain.mechanicSummary
import uk.motormate.core.CaseState
import uk.motormate.core.Effort
import uk.motormate.core.EntryType
import uk.motormate.core.FaultCodes
import uk.motormate.core.Verdict
import uk.motormate.core.uk

/** Every case and every symptom, open ones first. */
@Composable
fun FaultShelf(car: CarView, go: (String) -> Unit) {
    if (car.cases.isEmpty()) Faded("No fault codes yet. When the engine light comes on, read the code off your scanner and log it. MotorMate keeps a case file for each one.")
    Column {
        car.cases.forEach { c ->
            LineItem(c.code, "${c.state.label}. ${c.comparison() ?: c.lastSeen?.let { "Seen ${it.date.uk()}" }.orEmpty()}", { go(Routes.case(c.code)) })
            Rule()
        }
    }
    BigButton("Log a code") { go(Routes.add(EntryType.FAULT)) }
    Heading("Symptoms")
    if (car.symptoms.isEmpty()) Faded("Noises, smells and shakes. Record a clip each time and you can hear whether it's changing.")
    Column {
        car.symptoms.forEach { s ->
            val last = s.last()
            val sorted = last.symptom!!.resolvedOn
            val detail = listOfNotNull(
                last.symptom.happensWhen?.label, if (s.size > 1) "logged ${s.size} times" else null,
                if (sorted != null) "sorted ${sorted.uk()}" else "last noted ${last.entry.date.uk()}",
            ).joinToString(", ")
            LineItem(car.titleOf(last), detail, { go(if (s.size > 1) Routes.symptom(s.first().entry.id) else Routes.entry(last.entry.id)) })
            Rule()
        }
    }
    QuietButton("Log a symptom") { go(Routes.add(EntryType.SYMPTOM)) }
}

@Composable
fun CaseScreen(model: AppViewModel, car: CarView, code: String, go: (String) -> Unit, back: () -> Unit) {
    val case = car.cases.firstOrNull { it.code == code } ?: return
    Page("Case file", back) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(code, style = MaterialTheme.typography.displaySmall)
            val meaning = car.meaningOf(code)
            Text(meaning?.first ?: "${FaultCodes.family(code)}. No checked meaning yet: log it again to add one.")
            meaning?.second?.ifBlank { null }?.let { Faded("Source: $it", style = MaterialTheme.typography.bodySmall) }
        }
        Column {
            Fact("Now", case.state.label)
            case.firstSeen?.let { Fact("First seen", it.date.uk()) }
            Fact("Seen", if (case.timesSeen == 1) "Once" else "${case.timesSeen} times")
            Fact("Cleared", if (case.timesCleared == 1) "Once" else "${case.timesCleared} times")
        }
        if (case.state == CaseState.OPEN) Faded("If the engine light starts flashing, stop driving as soon as it's safe.")

        Heading("How far it gets before coming back")
        if (case.rounds.isEmpty()) Faded("Clear the code after trying a fix, and log that here. MotorMate then counts how far it gets, so you can see whether the fix changed anything.")
        else {
            GapChart(car.gapBars(case))
            case.comparison()?.let { Text(it) }
        }
        if (case.untested.isNotEmpty()) Warning("Done since it was last seen, but not tested yet: ${case.untested.joinToString(", ") { it.title }}. Clear the code and see how far it gets.")
        if (case.oilBefore.isNotEmpty()) {
            Heading("Oil before each time")
            Column { case.oilBefore.forEach { (seen, oil) -> Fact(seen.date.uk(), CarView.oilLevelText(oil.oilPercent!!) + ", checked ${oil.date.uk()}") } }
        }

        Heading("Possible causes")
        Faded("Cheapest and easiest checks first. These are things worth ruling out, not a diagnosis.")
        Column {
            car.causesOf(code).forEach { c ->
                LineItem(c.name, listOf(c.effort.label, evidenceOr(car, c)).joinToString(". "), { go(Routes.cause(code, c.id)) }, trailing = c.verdict.label)
                Rule()
            }
        }
        QuietButton("Add a cause") { go(Routes.cause(code)) }

        Heading("Every time")
        Column { car.entries.filter { it.fault?.code == code }.forEach { e -> LedgerRow(car, e) { go(Routes.entry(e.entry.id)) } } }
        BigButton("Log it again") { go(Routes.add(EntryType.FAULT, code = code)) }
        QuietButton("Summary for a garage (PDF)", Modifier.fillMaxWidth()) { model.sharePdf("$code summary, ${car.vehicle.name}", car.mechanicSummary(case), onePage = true) }
    }
}

private fun evidenceOr(car: CarView, c: Cause) = car.evidenceText(c).ifBlank { c.test }

/** One bar per clearing. A hollow bar is still counting, because the code hasn't come back. */
@Composable
fun GapChart(bars: List<Doc.Bar>) {
    val p = LocalPalette.current
    val most = bars.maxOf { it.value }.coerceAtLeast(1)
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        bars.forEach { b ->
            Column(Modifier.fillMaxWidth().clearAndSetSemantics { contentDescription = "${b.label}: ${b.text}" }, verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Faded(b.label, style = MaterialTheme.typography.bodySmall)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    val share = (b.value.toFloat() / most).coerceAtLeast(.02f) * .62f
                    val shape = RoundedCornerShape(topEnd = 4.dp, bottomEnd = 4.dp)
                    Box(Modifier.fillMaxWidth(share).height(24.dp).then(if (b.open) Modifier.border(2.dp, p.needle, shape) else Modifier.background(p.needle, shape)))
                    Text(b.text, Modifier.padding(start = 10.dp), style = MaterialTheme.typography.titleMedium)
                }
            }
        }
    }
}

@Composable
fun CauseScreen(model: AppViewModel, car: CarView, code: String, id: String?, back: () -> Unit) {
    val old = car.causesOf(code).firstOrNull { it.id == id }
    if (id != null && old == null) return
    var name by rememberSaveable { mutableStateOf(old?.name.orEmpty()) }
    var test by rememberSaveable { mutableStateOf(old?.test.orEmpty()) }
    var effort by rememberSaveable { mutableStateOf(old?.effort ?: Effort.LOOK) }
    var verdict by rememberSaveable { mutableStateOf(old?.verdict ?: Verdict.POSSIBLE) }
    var evidence by rememberSaveable { mutableStateOf(old?.evidence.orEmpty()) }
    var entryId by rememberSaveable { mutableStateOf(old?.evidenceEntryId) }
    var picking by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val published = old != null && old.source.isNotBlank()
    Page(if (old == null) "New cause for $code" else "Possible cause of $code", back) {
        if (published) {
            Text(old!!.name, style = MaterialTheme.typography.headlineMedium)
            Text(old.test)
            Faded("${old.effort.label}. Source: ${old.source}.", style = MaterialTheme.typography.bodySmall)
        } else {
            Input("What might it be?", name, { name = it }, error = error?.takeIf { name.isBlank() })
            Input("How to check it", test, { test = it }, lines = 2)
            Choice(Effort.entries, effort, { it.label }) { effort = it }
        }
        Heading("What did you find?")
        Choice(Verdict.entries, verdict, { it.label }) { verdict = it }
        Input("Evidence", evidence, { evidence = it }, error = error?.takeIf { evidence.isBlank() && entryId == null }, hint = "What you saw or measured.", lines = 2)
        val chosen = entryId?.let(car::entry)
        if (chosen != null) LineItem(car.titleOf(chosen), "Attached as evidence, ${chosen.dateText()}. Tap to take it off.", { entryId = null })
        else QuietButton("Attach something from the timeline") { picking = true }
        BigButton("Save") {
            error = when {
                name.isBlank() -> "Give it a name."
                verdict != Verdict.POSSIBLE && evidence.isBlank() && entryId == null -> "Say how you know, or attach an entry, so it still makes sense in a year."
                else -> null
            }
            if (error == null) model.act(then = back) {
                model.garage.save(
                    (old ?: Cause(newId(), car.vehicle.id, code, "")).copy(
                        name = name.trim(), test = test.trim(), effort = effort, verdict = verdict, evidence = evidence.trim(), evidenceEntryId = entryId,
                        createdAt = old?.createdAt?.takeIf { it > 0 } ?: System.currentTimeMillis(),
                    ),
                )
            }
        }
        if (old != null && old.createdAt > 0) QuietButton(if (published) "Start this one again" else "Delete", danger = true) { model.act(then = back) { model.garage.deleteCause(old.id) } }
    }
    if (picking) PickEntry(car, "Attach which entry?", onClose = { picking = false }) { picking = false; entryId = it }
}

/** The same noise each time it was logged, oldest first, so the clips can be played one after another. */
@Composable
fun SymptomScreen(model: AppViewModel, car: CarView, id: String, go: (String) -> Unit, back: () -> Unit) {
    val series = car.symptoms.firstOrNull { it.first().entry.id == id || it.any { e -> e.symptom?.seriesId == id } } ?: return
    Page("Symptom", back) {
        Text(car.titleOf(series.last()), style = MaterialTheme.typography.headlineMedium)
        Faded(if (series.size == 1) "Logged once." else "Logged ${series.size} times, oldest first. Play them in turn to hear whether it's changing.")
        series.forEachIndexed { i, e ->
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (i > 0) {
                    val from = series[i - 1].entry
                    val work = car.workBetween(from, e.entry)
                    if (work.isNotEmpty()) Text("In between: ${work.joinToString(", ") { it.title }}", color = LocalPalette.current.needle)
                }
                LineItem(
                    e.dateText(), listOfNotNull(car.milesFor(e)?.text(), e.symptom?.happensWhen?.label, e.entry.notes.ifBlank { null }).joinToString(". "),
                    { go(Routes.entry(e.entry.id)) },
                )
                e.attachments.filter { !it.isPicture }.forEach { ClipRow(model, it) }
            }
            Rule()
        }
        BigButton("I noticed it again") { go(Routes.add(EntryType.SYMPTOM, again = series.last().entry.id)) }
    }
}
