package uk.motormate.app.ui

import android.net.Uri
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.delay
import kotlinx.serialization.json.Json
import uk.motormate.app.data.newId
import uk.motormate.app.domain.CarView
import uk.motormate.app.domain.FinishForm
import uk.motormate.app.domain.NewPart
import uk.motormate.app.domain.Session
import uk.motormate.app.domain.SessionStep
import uk.motormate.app.domain.Tool
import uk.motormate.core.CarSystem
import java.util.Locale

/** For use beside the car: one step at a time in big letters, with the screen kept on. */
@Composable
fun JobModeScreen(model: AppViewModel, car: CarView, go: (String) -> Unit, back: () -> Unit) {
    val session by model.session.collectAsStateWithLifecycle()
    val s = session ?: return
    val view = LocalView.current
    // Android turns the screen off after a while. This holds it on only while this page is open.
    DisposableEffect(Unit) { view.keepScreenOn = true; onDispose { view.keepScreenOn = false } }
    var dropping by remember { mutableStateOf(false) }

    Page(s.title, back) {
        Clock(s, model)
        val step = s.current
        if (step == null) {
            Text(if (s.steps.isEmpty()) "Add the steps as you go. They're kept for next time." else "Every step is ticked.", style = MaterialTheme.typography.headlineSmall)
        } else {
            Faded("Step ${s.steps.indexOf(step) + 1} of ${s.steps.size}")
            Text(step.text, style = MaterialTheme.typography.displaySmall)
            StepPhotos(model, step)
            BigButton(if (step.done) "Not done after all" else "Done") { model.session { it.tick(step.id) } }
            StepExtras(model, step)
        }
        BigButton("Finish the job", enabled = s.vehicleId == car.vehicle.id) { go(Routes.FINISH) }
        if (s.vehicleId != car.vehicle.id) Faded("This job is for another car. Switch to that car to finish it.")

        if (s.tools.isNotEmpty()) {
            Heading("Tools")
            Column { s.tools.forEach { t -> Tick(t.name, t.ready) { model.session { x -> x.copy(tools = x.tools.map { if (it.name == t.name) it.copy(ready = !it.ready) else it }) } } } }
        }
        AddLine("Add a tool") { name -> model.session { x -> if (x.tools.any { it.name.equals(name, true) }) x else x.copy(tools = x.tools + Tool(name)) } }

        if (s.steps.isNotEmpty()) Heading("All steps")
        Column {
            s.steps.forEach { x ->
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(x.done, { _ -> model.session { it.tick(x.id) } }, Modifier.size(TOUCH))
                    Column(Modifier.weight(1f).clickable { model.session { it.copy(at = x.id) } }.heightIn(min = TOUCH).padding(vertical = 8.dp)) {
                        Text(x.text, style = MaterialTheme.typography.titleMedium)
                        val extra = listOfNotNull(x.note.ifBlank { null }, if (x.photos.isEmpty()) null else "${x.photos.size} ${if (x.photos.size == 1) "photo" else "photos"}").joinToString(". ")
                        if (extra.isNotEmpty()) Faded(extra)
                    }
                }
                Rule()
            }
        }
        AddLine("Add a step") { text -> model.session { it.copy(steps = it.steps + SessionStep(newId(), text)) } }
        QuietButton("Abandon this job", danger = true) { dropping = true }
    }
    if (dropping) Confirm("Abandon this job?", "Its ticks, notes and photos go, and nothing is written to the timeline.", "Abandon", { dropping = false }) {
        dropping = false
        back()
        model.session { null }
    }
}

@Composable
private fun Clock(s: Session, model: AppViewModel) {
    var now by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(s.runningSince) { while (s.runningSince != null) { now = System.currentTimeMillis(); delay(1000) } }
    val sec = s.elapsed(now) / 1000
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        Text(String.format(Locale.UK, "%d:%02d:%02d", sec / 3600, sec / 60 % 60, sec % 60), style = MaterialTheme.typography.displaySmall, color = if (s.runningSince == null) LocalPalette.current.faded else LocalPalette.current.needle)
        QuietButton(if (s.runningSince == null) "Carry on" else "Pause") {
            val t = System.currentTimeMillis()
            model.session { if (it.runningSince == null) it.resume(t) else it.pause(t) }
        }
    }
}

@Composable
private fun StepPhotos(model: AppViewModel, step: SessionStep) {
    if (step.photos.isNotEmpty()) LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items(step.photos, key = { it.id }) { Photo(model.photos.file(it.fileName), "Photo of this step", Modifier.size(130.dp).clip(MaterialTheme.shapes.small)) }
    }
}

@Composable
private fun StepExtras(model: AppViewModel, step: SessionStep) {
    val camera = rememberCamera(model) { uri: Uri -> model.stepPhoto(step.id, uri) }
    var note by rememberSaveable(step.id) { mutableStateOf(step.note) }
    Input("Notes, such as where the bolts went", note, { v -> note = v; model.session { it.change(step.id) { x -> x.copy(note = v) } } }, lines = 2)
    QuietButton("Photograph this step", onClick = camera)
}

@Composable
private fun Tick(text: String, on: Boolean, onChange: () -> Unit) =
    Row(Modifier.fillMaxWidth().clickable(onClick = onChange).heightIn(min = TOUCH), verticalAlignment = Alignment.CenterVertically) {
        Checkbox(on, null, Modifier.padding(horizontal = 16.dp))
        Text(text, style = MaterialTheme.typography.bodyLarge)
    }

@Composable
private fun AddLine(label: String, add: (String) -> Unit) {
    var text by rememberSaveable { mutableStateOf("") }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Input(label, text, { text = it }, Modifier.weight(1f))
        QuietButton("Add") { if (text.isNotBlank()) { add(text.trim()); text = "" } }
    }
}

private val FinishSaver = Saver<FinishForm, String>({ Json.encodeToString(FinishForm.serializer(), it) }, { Json.decodeFromString(FinishForm.serializer(), it) })

@Composable
fun FinishScreen(model: AppViewModel, car: CarView, done: (String) -> Unit, back: () -> Unit) {
    val session by model.session.collectAsStateWithLifecycle()
    val s = session ?: return
    val job = car.job(s.jobId)
    var form by rememberSaveable(stateSaver = FinishSaver) {
        mutableStateOf(FinishForm(oilChange = job?.system == CarSystem.OIL && (car.lastDone(job)?.service?.oilChange == true || job.name.contains("oil", true) && job.name.contains("change", true))))
    }
    var problem by remember { mutableStateOf<FinishForm.Result.Problem?>(null) }
    fun set(f: FinishForm) { form = f; problem = null }
    fun save(f: FinishForm = form) {
        when (val r = f.build(s, car, System.currentTimeMillis())) {
            is FinishForm.Result.Problem -> problem = r
            is FinishForm.Result.Ready -> model.finish(r) { done(s.id) }
        }
    }
    Page("Finish: ${s.title}", back) {
        val left = s.steps.count { !it.done }
        if (left > 0) Warning("$left ${if (left == 1) "step isn't" else "steps aren't"} ticked. Check nothing was left loose.")
        Input("Odometer", form.odometer, { set(form.copy(odometer = it.filter(Char::isDigit).take(7), keepOddReading = false)) }, keyboard = KeyboardType.Number, suffix = "miles", big = true, hint = "Leave empty and it's estimated.")
        if (s.modIds.isEmpty()) {
            Toggle("This was an oil change", form.oilChange) { set(form.copy(oilChange = it)) }
            Input("Cost, not counting parts listed below", form.cost, { set(form.copy(cost = it)) }, keyboard = KeyboardType.Decimal, suffix = "£")
        } else Faded("The cost is taken from the parts on the plan.")
        Heading("Parts fitted")
        val on = car.data.parts.filter { car.lifeOf(it).removed == null }
        form.parts.forEach { p ->
            fun change(next: NewPart?) = set(form.copy(parts = form.parts.mapNotNull { if (it.id == p.id) next else it }))
            Input("Part", p.name, { change(p.copy(name = it)) })
            Input("Brand", p.brand, { change(p.copy(brand = it)) })
            Input("Price", p.price, { change(p.copy(price = it)) }, keyboard = KeyboardType.Decimal, suffix = "£")
            if (on.isNotEmpty()) {
                Text("Does it replace one of these?", style = MaterialTheme.typography.titleMedium)
                FlowRow { Choice(listOf(null) + on.map { it.id }, p.replaces, { id -> car.part(id)?.name ?: "No" }) { id -> change(p.copy(replaces = id, name = p.name.ifBlank { car.part(id)?.name.orEmpty() })) } }
            }
            QuietButton("Remove this part") { change(null) }
            Rule()
        }
        QuietButton("Add a part") { set(form.copy(parts = form.parts + NewPart(newId()))) }
        Input("Notes", form.notes, { set(form.copy(notes = it)) }, lines = 2)
        Faded("The time it took, your step notes and photos are added for you.")
        problem?.let { p ->
            Warning(p.text) {
                if (p.oddReading) QuietButton("Save it anyway") { form = form.copy(keepOddReading = true); save(form) }
            }
        }
        BigButton("Write it to the timeline") { save() }
    }
}
