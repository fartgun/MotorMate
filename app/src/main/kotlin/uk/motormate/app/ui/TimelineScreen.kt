package uk.motormate.app.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import uk.motormate.app.R
import uk.motormate.app.data.isPicture
import uk.motormate.app.data.FullEntry
import uk.motormate.app.data.Link
import uk.motormate.app.data.SymptomDetail
import uk.motormate.app.data.newId
import uk.motormate.app.domain.CarView
import uk.motormate.core.EntryType
import uk.motormate.core.FaultAction
import uk.motormate.core.FaultCodes
import uk.motormate.core.litres
import uk.motormate.core.milesText
import uk.motormate.core.pounds
import uk.motormate.core.uk
import java.util.Locale

@Composable
fun TimelineScreen(car: CarView, go: (String) -> Unit, tabs: @Composable () -> Unit) {
    var only by rememberSaveable { mutableStateOf<EntryType?>(null) }
    var adding by remember { mutableStateOf(false) }
    Page(
        "Timeline", scroll = false, bottom = tabs,
        actions = { IconButton({ adding = true }, Modifier.size(TOUCH)) { Icon(painterResource(R.drawable.ic_add), "Add an entry") } },
    ) {
        val used = EntryType.entries.filter { t -> car.entries.any { it.entry.type == t } }
        if (used.size > 1) {
            Row(Modifier.horizontalScroll(rememberScrollState())) {
                Choice(listOf<EntryType?>(null) + used, only, { it?.label ?: "Everything" }) { only = it }
            }
        }
        val shown = if (only == null) car.entries else car.entries.filter { it.entry.type == only }
        if (shown.isEmpty()) Faded("Nothing here yet. Add the first thing that happened to this car.")
        LazyColumn(Modifier.fillMaxWidth()) {
            items(shown, key = { it.entry.id }) { e -> LedgerRow(car, e) { go(Routes.entry(e.entry.id)) } }
        }
    }
    if (adding) AddSheet({ adding = false }) { adding = false; go(Routes.add(it)) }
}

/** One line of the logbook: mileage in the margin, what happened beside it, and how it joins up. */
@Composable
fun LedgerRow(car: CarView, e: FullEntry, onClick: () -> Unit) {
    val p = LocalPalette.current
    Column(Modifier.clickable(onClick = onClick)) {
        Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min).heightIn(min = 64.dp)) {
            Column(Modifier.width(88.dp).padding(vertical = 10.dp).padding(end = 10.dp), horizontalAlignment = Alignment.End) {
                val m = car.milesFor(e)
                Text(
                    m?.let { (if (it.atMost) "<" else if (it.estimated) "~" else "") + String.format(Locale.UK, "%,d", it.miles) } ?: "?",
                    style = MaterialTheme.typography.titleLarge, color = if (m == null || m.estimated) p.faded else p.ink,
                )
                Faded(if (m?.atMost == true) "at most" else if (m?.estimated == true) "estimated" else "miles", style = MaterialTheme.typography.labelSmall)
            }
            VerticalDivider(Modifier.fillMaxHeight(), thickness = 1.5.dp, color = p.margin)
            Column(Modifier.weight(1f).padding(start = 12.dp, top = 10.dp, bottom = 10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row {
                    Text(car.titleOf(e), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                    e.entry.costPence?.let { Text(pounds(it), Modifier.padding(start = 8.dp), style = MaterialTheme.typography.titleSmall, textAlign = TextAlign.End) }
                }
                Faded(e.dateText(), style = MaterialTheme.typography.bodySmall)
                shortDetail(e)?.let { Faded(it) }
                val lead = car.connections(e.entry.id).firstOrNull()
                if (lead != null && e.entry.type in setOf(EntryType.FAULT, EntryType.SYMPTOM)) {
                    Text(lead.text, style = MaterialTheme.typography.bodyMedium, color = p.needle)
                }
            }
        }
        Rule()
    }
}

fun FullEntry.dateText() = (if (entry.dateApprox) "Around " else "") + entry.date.uk()

private fun shortDetail(e: FullEntry): String? = when {
    e.oil?.addedMl != null -> litres(e.oil.addedMl) + " added"
    e.fuel != null -> litres(e.fuel.ml) + if (e.fuel.fullTank) ", filled to the top" else ", part fill"
    e.shift != null -> "${tenths(e.shift.milesTenths)} miles"
    e.symptom?.danger != null -> e.symptom.danger.label
    else -> null
}

fun tenths(value: Int): String = if (value % 10 == 0) "${value / 10}" else "${value / 10}.${value % 10}"

@Composable
fun EntryScreen(model: AppViewModel, car: CarView, id: String, go: (String) -> Unit, back: () -> Unit) {
    val e = car.entry(id) ?: return
    var deleting by remember { mutableStateOf(false) }
    var linking by remember { mutableStateOf(false) }
    var bigPhoto by remember { mutableStateOf<String?>(null) }
    Page(e.entry.type.label, back, actions = { TextButton({ go(Routes.edit(id)) }, Modifier.heightIn(min = TOUCH)) { Text("Edit") } }) {
        Text(car.titleOf(e), style = MaterialTheme.typography.headlineMedium)
        val m = car.milesFor(e)
        Column {
            Text("${e.dateText()}${m?.let { ", ${it.text()}" }.orEmpty()}", style = MaterialTheme.typography.bodyLarge)
            m?.basis?.let { Faded("Mileage is ${it.explanation}.") }
            if (e.entry.odometerSuspect) Faded("You typed ${milesText(e.entry.odometer!!)}. It doesn't fit the other readings, so it isn't used.")
        }

        e.symptom?.danger?.let { Warning("${it.label}. ${it.advice}", danger = true) }
        e.fault?.let { f ->
            val note = car.data.codeNotes.firstOrNull { it.code == f.code }
            val checked = FaultCodes.checkedMeaning(f.code)
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(checked?.meaning ?: note?.meaning ?: "${FaultCodes.family(f.code)}. No checked meaning yet: edit this entry to add one.")
                (checked?.source ?: note?.source)?.takeIf { it.isNotBlank() }?.let { Faded("Source: $it", style = MaterialTheme.typography.bodySmall) }
            }
            if (f.readings.isNotBlank()) Fact("Readings", f.readings)
            BigButton("Open the ${f.code} case file") { go(Routes.case(f.code)) }
            if (f.action == FaultAction.SEEN) Faded("If the engine light starts flashing, stop driving as soon as it's safe.")
        }

        Column {
            e.entry.costPence?.let { Fact("Cost", pounds(it)) }
            e.oil?.levelPercent?.let { Fact("Level", CarView.oilLevelText(it)) }
            e.oil?.addedMl?.let { Fact("Added", litres(it)) }
            e.oil?.grade?.ifBlank { null }?.let { Fact("Grade", it) }
            e.fuel?.let { Fact("Fuel", litres(it.ml) + if (it.fullTank) ", full tank" else ", part fill") }
            e.service?.let { Fact("System", it.system.label) }
            e.symptom?.let { Fact("System", it.system.label); it.happensWhen?.let { w -> Fact("When", w.label) }; it.resolvedOn?.let { d -> Fact("Sorted", d.uk()) } }
            e.renewal?.expiresOn?.let { Fact("Runs out", it.uk()) }
            e.shift?.let { s ->
                Fact("Driven", "${tenths(s.milesTenths)} miles")
                if (s.drops > 0) Fact("Drops", s.drops.toString())
                if (s.mileagePayPence > 0) Fact("Paid towards mileage", pounds(s.mileagePayPence))
            }
            car.part(e.partEvent?.partId)?.let { part -> LineItem(part.name, "See this part's life", { go(Routes.part(part.id)) }) }
        }
        if (e.motItems.isNotEmpty()) {
            Heading("What the tester found")
            Column {
                e.motItems.sortedBy { it.kind }.forEach { i ->
                    val job = car.job(i.jobId)
                    LineItem(i.text, i.kind.label + if (job == null) "" else if (job.finished) ", job done" else ", on your job list", job?.let { { go(Routes.job(it.id)) } })
                    Rule()
                }
            }
        }
        if (e.entry.notes.isNotBlank()) Text(e.entry.notes)
        e.attachments.filter { !it.isPicture }.forEach { ClipRow(model, it) }
        val pictures = e.attachments.filter { it.isPicture }
        if (pictures.isNotEmpty()) {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(pictures, key = { it.id }) { a ->
                    Photo(model.photos.file(a.fileName), "Photo, open full size", Modifier.size(130.dp).clip(MaterialTheme.shapes.small).clickable { bigPhoto = a.fileName })
                }
            }
        }

        Heading("Joined to")
        val connections = car.connections(id)
        if (connections.isEmpty()) Faded("Nothing yet. MotorMate joins entries up as the history grows, and you can link one yourself.")
        Column {
            connections.forEach { c ->
                val other = car.entry(c.otherId) ?: return@forEach
                LineItem(c.text, "${car.titleOf(other)}, ${other.dateText()}", { go(Routes.entry(c.otherId)) })
                Rule()
            }
        }
        QuietButton("Link to another entry") { linking = true }

        val s = e.symptom
        if (s != null) {
            val series = car.seriesOf(e)
            if (series.size > 1) BigButton("Compare all ${series.size} times") { go(Routes.symptom(series.first().entry.id)) }
            QuietButton("I noticed it again") { go(Routes.add(EntryType.SYMPTOM, again = id)) }
        }
        if (s != null && s.resolvedOn == null) BigButton("This is sorted now") { model.saveEntry(e.copy(symptom = resolved(s, car)), null, emptyList()) {} }
        QuietButton("Delete", danger = true) { deleting = true }
    }

    if (deleting) {
        Confirm("Delete this entry?", "It comes off the timeline, along with its photos. This can't be undone, except from a backup.", "Delete", { deleting = false }) {
            deleting = false
            back()
            model.deleteEntry(e) {}
        }
    }
    if (linking) {
        val linked = car.data.links.filter { it.fromId == id || it.toId == id }
        PickEntry(car, "Link to which entry?", exclude = id, linked = linked, onClose = { linking = false }, onUnlink = { l -> model.act { model.garage.deleteLink(l.id) } }) { other ->
            linking = false
            model.act("Linked") { model.garage.save(Link(newId(), id, other)) }
        }
    }
    bigPhoto?.let { name ->
        Dialog({ bigPhoto = null }, DialogProperties(usePlatformDefaultWidth = false)) {
            Photo(model.photos.file(name), "Photo, tap to close", Modifier.fillMaxWidth().fillMaxHeight(.9f).clickable { bigPhoto = null }, maxSide = 2400)
        }
    }
}

private fun resolved(s: SymptomDetail, car: CarView) = s.copy(resolvedOn = car.today)

@Composable
fun Fact(label: String, value: String) = Row(Modifier.fillMaxWidth().padding(vertical = 5.dp)) {
    Faded(label, Modifier.width(120.dp).padding(end = 10.dp))
    Text(value, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
}

@Composable
fun PickEntry(
    car: CarView, title: String, exclude: String? = null, linked: List<Link> = emptyList(), onClose: () -> Unit,
    onUnlink: (Link) -> Unit = {}, onPick: (String) -> Unit,
) {
    Dialog(onClose, DialogProperties(usePlatformDefaultWidth = false)) {
        androidx.compose.material3.Surface(Modifier.fillMaxWidth().fillMaxHeight(.85f).padding(12.dp), shape = MaterialTheme.shapes.large, color = LocalPalette.current.panel) {
            Column(Modifier.padding(16.dp)) {
                Text(title, style = MaterialTheme.typography.headlineSmall)
                LazyColumn(Modifier.weight(1f)) {
                    items(linked, key = { "link" + it.id }) { l ->
                        val other = car.entry(if (l.fromId == exclude) l.toId else l.fromId)
                        if (other != null) LineItem(car.titleOf(other), "Linked by you. Tap to unlink.", { onUnlink(l) })
                    }
                    val taken = linked.flatMap { listOf(it.fromId, it.toId) }.toSet() + setOfNotNull(exclude)
                    items(car.entries.filter { it.entry.id !in taken }, key = { it.entry.id }) { e -> LineItem(car.titleOf(e), e.dateText(), { onPick(e.entry.id) }) }
                }
                QuietButton("Close", onClick = onClose)
            }
        }
    }
}
