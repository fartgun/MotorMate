package uk.motormate.app.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalUriHandler
import uk.motormate.app.data.Entry
import uk.motormate.app.data.Job
import uk.motormate.app.data.newId
import uk.motormate.app.domain.CarView
import uk.motormate.app.domain.MotStory
import uk.motormate.core.CarSystem
import uk.motormate.core.DrivewayChecks
import uk.motormate.core.EntryType
import uk.motormate.core.MotKind
import uk.motormate.core.MotTest
import uk.motormate.core.MotText
import uk.motormate.core.daysText
import uk.motormate.core.grouped
import uk.motormate.core.uk
import java.time.LocalDate

private const val MOT_PAGE = "https://www.check-mot.service.gov.uk/"
private const val TAX_PAGE = "https://www.gov.uk/check-vehicle-tax"

@Composable
fun MotShelf(car: CarView, go: (String) -> Unit) {
    val links = LocalUriHandler.current
    Column {
        listOf(EntryType.MOT, EntryType.TAX, EntryType.INSURANCE).forEach { type ->
            val r = car.renewals.firstOrNull { it.type == type }
            val name = if (type == EntryType.MOT) "MOT" else type.label
            if (r == null) LineItem(name, "Not known yet. Tap to log it.", { go(Routes.add(type)) })
            else LineItem(
                name, if (r.daysLeft < 0) "Ran out ${r.expires.uk()}" else "Until ${r.expires.uk()}", { go(Routes.entry(r.entryId)) },
                trailing = if (r.daysLeft < 0) "Expired" else daysText(r.daysLeft),
            )
            Rule()
        }
    }
    val last = car.mots.firstOrNull()
    if (last?.renewal?.passed == false) Warning("The last MOT, on ${last.entry.date.uk()}, was a fail." + if (last.motItems.any { it.kind == MotKind.DANGEROUS }) " Something was marked dangerous, so don't drive it until that's repaired." else "", danger = true)

    BigButton("Pre-MOT check") { go(Routes.DRIVEWAY) }
    QuietButton("Add results from GOV.UK") { go(Routes.MOT_PASTE) }
    QuietButton("Type in a result") { go(Routes.add(EntryType.MOT)) }

    if (car.motFindings.isNotEmpty()) {
        val (current, past) = car.motFindings.partition { it.onLatest }
        if (current.isNotEmpty()) {
            Heading("From the last MOT")
            Findings(current, go, car)
        }
        val again = past.filter { it.repeats || it.open }
        if (again.isNotEmpty()) {
            Heading("Earlier, more than once or not done")
            Findings(again, go, car)
        }
    }
    if (car.mots.isNotEmpty()) {
        Heading("Every test")
        Column { car.mots.forEach { m -> LedgerRow(car, m) { go(Routes.entry(m.entry.id)) } } }
    }
    QuietButton("Check the tax on GOV.UK") { links.openUri(TAX_PAGE) }
}

@Composable
private fun Findings(list: List<MotStory>, go: (String) -> Unit, car: CarView) = Column {
    list.forEach { s ->
        val said = listOfNotNull(
            s.item.kind.label, s.history(),
            when {
                s.job == null -> null
                s.job.finished -> "Done ${car.lastDone(s.job)?.entry?.date?.uk().orEmpty()}".trim()
                else -> "On your job list"
            },
        ).joinToString(". ")
        LineItem(s.item.text, said, { go(if (s.job != null) Routes.job(s.job.id) else Routes.entry(s.item.entryId)) }, trailing = if (s.repeats) "${s.dates.size} times" else null)
        Rule()
    }
}

private fun MotStory.history() = if (repeats) "Also came up in " + dates.drop(1).map { it.year }.distinct().joinToString(", ") else null

@Composable
fun MotPasteScreen(model: AppViewModel, car: CarView, back: () -> Unit) {
    val links = LocalUriHandler.current
    var text by rememberSaveable { mutableStateOf("") }
    val tests = remember(text) { MotText.read(text).filter { it.date <= car.today } }
    Page("Results from GOV.UK", back) {
        if (tests.isEmpty()) Text("1. Open the page and look up your car.\n2. Press and hold on the text, choose Select all, then Copy.\n3. Come back and paste it here.")
        if (tests.isEmpty() && car.vehicle.registration.isNotBlank()) Faded("Your registration is ${car.vehicle.registration}.")
        if (tests.isEmpty()) QuietButton("Open the MOT history page") { links.openUri(MOT_PAGE) }
        if (tests.isEmpty()) Input("Paste here", text, { text = it }, lines = 4)
        if (text.isNotBlank() && tests.isEmpty()) Warning("No test results were found in that. Make sure the part with \"Date tested\" is copied, or type the result in by hand.")
        if (tests.isNotEmpty()) {
            Heading(if (tests.size == 1) "Found 1 test" else "Found ${tests.size} tests")
            Column { tests.forEach { Found(it) } }
            Faded("Check these against the page. What the tester found on the latest one goes on your job list.")
            BigButton("Add to the timeline") {
                model.act(then = back) {
                    val added = model.garage.importMots(car.vehicle.id, tests)
                    model.say(if (added == 0) "They were all here already" else "$added added")
                }
            }
            QuietButton("Paste something else") { text = "" }
        }
    }
}

@Composable
private fun Found(t: MotTest) {
    val result = when (t.passed) { true -> "passed"; false -> "failed"; null -> "result not found" }
    LineItem("${t.date.uk()}, $result", listOfNotNull(t.miles?.let { "${it.grouped()} miles" } ?: "No mileage found", t.expires?.let { "runs out ${it.uk()}" }).joinToString(", "))
    t.findings.forEach { Faded("${it.kind.label}: ${it.text}", style = MaterialTheme.typography.bodySmall) }
    Rule()
}

private data class ToCheck(val key: String, val name: String, val how: String, val system: CarSystem, val job: Job? = null)

/** Starts with what this car has been pulled up on before, because that's what's likeliest to come up again. */
@Composable
fun DrivewayScreen(model: AppViewModel, car: CarView, back: () -> Unit) {
    val past = car.motFindings.map { s ->
        ToCheck("past:" + MotText.key(s.item.text), s.item.text, "${s.item.kind.label} on ${s.dates.joinToString(", ") { d: LocalDate -> d.uk() }}.", s.job?.system ?: MotText.system(s.item.text), s.job)
    }
    val usual = DrivewayChecks.ALL.map { ToCheck(it.name, it.name, it.how, it.system) }
    // Saved as "key=1" or "key=0" so a half-done check survives the phone being put down.
    var marks by rememberSaveable { mutableStateOf(emptyList<String>()) }
    fun mark(c: ToCheck): Boolean? = if ("1" + c.key in marks) true else if ("0" + c.key in marks) false else null
    fun set(c: ToCheck, ok: Boolean) {
        val same = mark(c) == ok
        marks = marks.filter { it.drop(1) != c.key } + if (same) emptyList() else listOf((if (ok) "1" else "0") + c.key)
    }

    val all = past + usual
    val done = all.count { mark(it) != null }
    Page("Pre-MOT check", back) {
        Faded("$done of ${all.size} checked. This finds the easy things. It doesn't mean the car will pass.")
        if (past.isNotEmpty()) {
            Heading("What this car has had before")
            past.forEach { Check(it, mark(it)) { ok -> set(it, ok) } }
        }
        Heading("The usual things")
        usual.forEach { Check(it, mark(it)) { ok -> set(it, ok) } }
        Faded("Source: ${DrivewayChecks.SOURCE}.", style = MaterialTheme.typography.bodySmall)
        BigButton("Finish", enabled = done > 0) {
            val bad = all.filter { mark(it) == false }
            val now = System.currentTimeMillis()
            fun list(label: String, items: List<ToCheck>) = if (items.isEmpty()) null else "$label: ${items.joinToString("; ") { it.name }}."
            val notes = listOfNotNull(list("Needs work", bad), list("Looked fine", all.filter { mark(it) == true }), list("Not checked", all.filter { mark(it) == null })).joinToString("\n")
            val due = car.renewals.firstOrNull { it.type == EntryType.MOT }?.expires
            val jobs = bad.filter { it.job == null || it.job.finished }
                .filter { c -> car.data.jobs.none { !it.finished && it.name == c.name } }
                .map { Job(newId(), car.vehicle.id, it.name.take(120), it.system, dueOn = due, ruleSource = "Pre-MOT check on ${car.today.uk()}", createdAt = now) }
            model.act(if (bad.isEmpty()) "Saved to the timeline" else "Saved, and what needs work is on your job list", back) {
                model.garage.saveDrivewayCheck(Entry(newId(), car.vehicle.id, EntryType.NOTE, car.today, title = if (bad.isEmpty()) "Pre-MOT check" else "Pre-MOT check, ${bad.size} to sort", notes = notes, createdAt = now), jobs)
            }
        }
    }
}

@Composable
private fun Check(c: ToCheck, ok: Boolean?, onMark: (Boolean) -> Unit) = Column {
    Text(c.name, style = MaterialTheme.typography.titleMedium)
    Faded(c.how)
    Choice(listOf(true, false), ok, { if (it) "Looks fine" else "Needs work" }, onPick = onMark)
}
