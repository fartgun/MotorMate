package uk.motormate.app.ui

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import uk.motormate.app.data.Attachment
import uk.motormate.app.data.Entry
import uk.motormate.app.data.FullEntry
import uk.motormate.app.data.Mod
import uk.motormate.app.data.ModBatch
import uk.motormate.app.data.ModPart
import uk.motormate.app.data.newId
import uk.motormate.app.domain.CarView
import uk.motormate.app.domain.Session
import uk.motormate.core.EntryType
import uk.motormate.core.ModStatus
import uk.motormate.core.parsePounds
import uk.motormate.core.pounds

@Composable
fun BuildShelf(model: AppViewModel, car: CarView, go: (String) -> Unit) {
    val running by model.session.collectAsStateWithLifecycle()
    val d = car.data
    if (d.mods.isEmpty()) Faded("Plan what you want to do to the car. Say what has to come off for each mod, and MotorMate spots the ones worth doing together.")
    car.sharedWork.forEach { s ->
        val mods = s.mods.mapNotNull { car.mod(it.id) }
        Warning("Do these in one go: ${mods.joinToString(", ") { it.name }}. They all need ${s.comesOff.joinToString(" and ") { it.replaceFirstChar(Char::lowercase) }} off.") {
            if (running == null) QuietButton("Start them together") { model.start(Session.of(mods, System.currentTimeMillis())); go(Routes.JOB_MODE) }
        }
    }
    (d.batches + null).forEach { b ->
        val mods = d.mods.filter { it.batchId == b?.id }
        if (b == null && mods.isEmpty()) return@forEach
        Heading(b?.name ?: "On their own")
        if (b != null) LineItem(car.budgetLine(b), "Change the budget or name", { go(Routes.batch(b.id)) })
        Column {
            mods.forEach { m ->
                val price = car.priceOf(m)
                LineItem(m.name, m.status.label + if (m in car.untoldMods) ". Insurer not told" else "", { go(Routes.mod(m.id)) }, trailing = if (price > 0) pounds(price) else null)
                Rule()
            }
        }
    }
    BigButton("Add a mod") { go(Routes.mod()) }
    QuietButton("Add a batch") { go(Routes.batch()) }
}

private fun CarView.budgetLine(b: ModBatch): String {
    val mods = data.mods.filter { it.batchId == b.id }
    val planned = mods.sumOf(::priceOf)
    val spent = mods.flatMap(::partsOf).filter { it.bought }.sumOf { it.pricePence ?: 0 }
    val money = "${pounds(planned)} planned, ${pounds(spent)} spent"
    val budget = b.budgetPence ?: return money
    return "$money. " + if (planned > budget) "${pounds(planned - budget)} over the ${pounds(budget)} budget" else "${pounds(budget - planned)} left of ${pounds(budget)}"
}

@Composable
fun BatchScreen(model: AppViewModel, car: CarView, id: String?, back: () -> Unit) {
    val old = car.data.batches.firstOrNull { it.id == id }
    if (id != null && old == null) return
    var name by rememberSaveable { mutableStateOf(old?.name.orEmpty()) }
    var budget by rememberSaveable { mutableStateOf(old?.budgetPence?.let(::plain).orEmpty()) }
    var error by remember { mutableStateOf<String?>(null) }
    Page(if (old == null) "New batch" else "Batch", back) {
        Input("Name", name, { name = it }, hint = "Such as front end.")
        Input("Budget (optional)", budget, { budget = it }, keyboard = KeyboardType.Decimal, suffix = "£")
        error?.let { Warning(it) }
        BigButton("Save") {
            val pence = budget.ifBlank { null }?.let(::parsePounds)
            error = if (name.isBlank()) "Give the batch a name." else if (budget.isNotBlank() && pence == null) "The budget should be an amount in pounds." else null
            if (error == null) model.act(then = back) { model.garage.save((old ?: ModBatch(newId(), car.vehicle.id, "", createdAt = System.currentTimeMillis())).copy(name = name.trim(), budgetPence = pence)) }
        }
        if (old != null) {
            Faded("Deleting a batch keeps its mods.")
            QuietButton("Delete batch", danger = true) { back(); model.act("Deleted") { model.garage.deleteBatch(old.id) } }
        }
    }
}

@Serializable
private data class PartRow(val id: String, val name: String = "", val price: String = "", val link: String = "", val bought: Boolean = false)

@Serializable
private data class ModForm(
    val id: String, val name: String = "", val batchId: String? = null, val status: ModStatus = ModStatus.IDEA, val comesOff: String = "",
    val tools: String = "", val notes: String = "", val told: Boolean = false, val parts: List<PartRow> = emptyList(), val before: List<Attachment> = emptyList(),
    val beforeId: String,
)

private val ModSaver = Saver<ModForm, String>({ Json.encodeToString(ModForm.serializer(), it) }, { Json.decodeFromString(ModForm.serializer(), it) })
private fun plain(pence: Int) = "${pence / 100}.${(pence % 100).toString().padStart(2, '0')}"

@Composable
fun ModScreen(model: AppViewModel, car: CarView, id: String?, go: (String) -> Unit, back: () -> Unit) {
    val old = car.mod(id)
    if (id != null && old == null) return
    var form by rememberSaveable(stateSaver = ModSaver) {
        mutableStateOf(
            if (old == null) ModForm(newId(), batchId = car.data.batches.lastOrNull()?.id, beforeId = newId())
            else ModForm(
                old.id, old.name, old.batchId, old.status, old.comesOff, old.tools, old.notes, old.insurerToldOn != null,
                car.partsOf(old).map { PartRow(it.id, it.name, it.pricePence?.let(::plain).orEmpty(), it.link, it.bought) }, beforeId = old.beforeEntryId ?: newId(),
            ),
        )
    }
    var error by remember { mutableStateOf<String?>(null) }
    var deleting by remember { mutableStateOf(false) }
    val running by model.session.collectAsStateWithLifecycle()
    val fitted = car.entry(old?.entryId.orEmpty())
    val beforeEntry = car.entry(old?.beforeEntryId.orEmpty())

    fun save(then: (Mod) -> Unit) {
        val rows = form.parts.filter { it.name.isNotBlank() || it.price.isNotBlank() || it.link.isNotBlank() }
        val prices = rows.associate { it.id to it.price.ifBlank { null }?.let(::parsePounds) }
        val badPrice = rows.firstOrNull { it.price.isNotBlank() && prices[it.id] == null }
        error = when {
            form.name.isBlank() -> "Give the mod a name."
            badPrice != null -> "The price of ${badPrice.name.ifBlank { "a part" }} should be an amount in pounds."
            else -> null
        }
        if (error != null) return
        val note = if (form.before.isEmpty()) null else (beforeEntry ?: FullEntry(
            Entry(form.beforeId, car.vehicle.id, EntryType.NOTE, car.today, title = "Before: ${form.name.trim()}", createdAt = System.currentTimeMillis()),
        )).let { it.copy(attachments = it.attachments + form.before) }
        val mod = (old ?: Mod(form.id, car.vehicle.id, name = "", createdAt = System.currentTimeMillis())).copy(
            name = form.name.trim(), batchId = form.batchId, status = form.status, comesOff = form.comesOff.trim(), tools = form.tools.trim(), notes = form.notes.trim(),
            insurerToldOn = if (form.told) old?.insurerToldOn ?: car.today else null, beforeEntryId = if (note != null) note.entry.id else old?.beforeEntryId,
        )
        val parts = rows.map { ModPart(it.id, form.id, it.name.trim().ifBlank { "Part" }, it.link.trim(), prices[it.id], it.bought) }
        model.act(then = { then(mod) }) { model.garage.save(mod, parts, note) }
    }

    Page(if (old == null) "New mod" else "Mod", back) {
        Input("Mod", form.name, { form = form.copy(name = it) }, hint = "Such as a head unit and reversing camera.")
        Choice(ModStatus.entries, form.status, { it.label }) { form = form.copy(status = it) }
        if (form.status == ModStatus.FITTED && old?.status != ModStatus.FITTED) Faded("Use Start this job instead, and fitting it goes on the timeline too.")
        if (form.status == ModStatus.FITTED || form.told) Toggle("My insurer knows", form.told, "Not telling them about a modification can make the policy invalid.") { form = form.copy(told = it) }
        else Faded("Ask your insurer before you fit it. A modification can change the price or the cover.")
        if (running != null) QuietButton("Carry on: ${running!!.title}") { go(Routes.JOB_MODE) }
        else if (old != null && old.status != ModStatus.FITTED) BigButton("Start this job") { save { m -> model.start(Session.of(listOf(m), System.currentTimeMillis())); go(Routes.JOB_MODE) } }
        fitted?.let { LineItem("Fitted ${it.dateText()}", "See it on the timeline", { go(Routes.entry(it.entry.id)) }) }
        if (car.data.batches.isNotEmpty()) {
            Text("Batch", style = MaterialTheme.typography.titleMedium)
            Choice(listOf(null) + car.data.batches.map { it.id }, form.batchId, { b -> car.data.batches.firstOrNull { it.id == b }?.name ?: "None" }) { form = form.copy(batchId = it) }
        }
        Input("What has to come off to fit it", form.comesOff, { form = form.copy(comesOff = it) }, lines = 2, hint = "One thing per line, such as front bumper.")
        Input("Tools", form.tools, { form = form.copy(tools = it) }, lines = 2, hint = "One per line.")

        Heading("Parts to buy")
        form.parts.forEach { p ->
            fun change(next: PartRow?) { form = form.copy(parts = form.parts.mapNotNull { if (it.id == p.id) next else it }) }
            Input("Part", p.name, { change(p.copy(name = it)) })
            Input("Price", p.price, { change(p.copy(price = it)) }, keyboard = KeyboardType.Decimal, suffix = "£")
            Input("Link", p.link, { change(p.copy(link = it)) }, keyboard = KeyboardType.Uri)
            Toggle("Bought", p.bought) { change(p.copy(bought = it)) }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (p.link.startsWith("http")) QuietButton("Open link") { model.openLink(p.link) }
                QuietButton("Remove") { change(null) }
            }
            Rule()
        }
        QuietButton("Add a part") { form = form.copy(parts = form.parts + PartRow(newId())) }

        Heading("Before and after")
        val before = beforeEntry?.attachments.orEmpty() + form.before
        if (before.isNotEmpty()) Shots(model, "Before", before)
        val after = fitted?.attachments.orEmpty()
        if (after.isNotEmpty()) Shots(model, "After, and during", after)
        fun add(uri: Uri) = model.addPhoto(beforeEntry?.entry?.id ?: form.beforeId, uri) { a -> form = form.copy(before = form.before + a) }
        val camera = rememberCamera(model, ::add)
        val gallery = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { it?.let(::add) }
        if (fitted == null) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            QuietButton("Take a before photo", onClick = camera)
            QuietButton("Choose one") { gallery.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
        } else Faded("Add after photos to its timeline entry.")
        Input("Notes", form.notes, { form = form.copy(notes = it) }, lines = 2)
        error?.let { Warning(it) }
        BigButton("Save") { save { back() } }
        if (old != null) QuietButton("Delete mod", danger = true) { deleting = true }
    }
    if (deleting) Confirm("Delete this mod?", "The plan and its parts list go. Anything already on the timeline stays.", "Delete", { deleting = false }) {
        deleting = false
        back()
        model.act("Deleted") { model.garage.deleteMod(old!!.id) }
    }
}

@Composable
private fun Shots(model: AppViewModel, label: String, photos: List<Attachment>) = Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
    Faded(label)
    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items(photos, key = { it.id }) { Photo(model.photos.file(it.fileName), label, Modifier.size(130.dp).clip(MaterialTheme.shapes.small)) }
    }
}
