package uk.motormate.app.ui

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import kotlinx.serialization.json.Json
import uk.motormate.app.R
import uk.motormate.app.data.isPicture
import uk.motormate.app.data.CodeNote
import uk.motormate.app.data.MotItem
import uk.motormate.app.data.newId
import uk.motormate.app.domain.CarView
import uk.motormate.app.domain.EntryForm
import uk.motormate.app.domain.Field
import uk.motormate.core.CarSystem
import uk.motormate.core.DangerSign
import uk.motormate.core.EntryType
import uk.motormate.core.FaultAction
import uk.motormate.core.FaultCodes
import uk.motormate.core.MotKind
import uk.motormate.core.OilAction
import uk.motormate.core.SymptomWhen
import uk.motormate.core.grouped
import uk.motormate.core.parseUkDate
import uk.motormate.core.uk
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

private val FormSaver = Saver<EntryForm, String>({ Json.encodeToString(EntryForm.serializer(), it) }, { Json.decodeFromString(EntryForm.serializer(), it) })

@Composable
fun EditEntryScreen(
    model: AppViewModel, car: CarView, entryId: String?, type: EntryType?, job: String?, part: String?, code: String?, again: String?,
    go: (String) -> Unit, back: () -> Unit,
) {
    val existing = entryId?.let(car::entry)
    if (entryId != null && existing == null) return
    var form by rememberSaveable(stateSaver = FormSaver) {
        mutableStateOf(existing?.let { EntryForm.from(it, car) } ?: EntryForm.new(type!!, car, job, part, code, again))
    }
    var problems by remember { mutableStateOf<EntryForm.Result.Problems?>(null) }
    var saving by remember { mutableStateOf(false) }
    var codeMeaning by rememberSaveable { mutableStateOf("") }
    var codeSource by rememberSaveable { mutableStateOf("") }
    fun set(next: EntryForm) { form = next; problems = null }
    fun wrong(f: Field) = problems?.byField?.get(f)

    fun save(f: EntryForm = form) {
        if (saving) return
        when (val r = f.build(car)) {
            is EntryForm.Result.Problems -> problems = r
            is EntryForm.Result.Ready -> {
                saving = true
                val saved = r.entry.fault?.code
                if (saved != null && codeMeaning.isNotBlank()) model.act { model.garage.save(CodeNote(saved, codeMeaning.trim(), codeSource.trim().ifBlank { "Your own note" })) }
                model.saveEntry(r.entry, r.part, f.removedPhotos) {
                    // A code or oil entry is worth more once you see what it joins up with.
                    if (f.isNew && f.type in setOf(EntryType.FAULT, EntryType.SYMPTOM)) go(Routes.entry(f.id)) else back()
                }
                saving = false
            }
        }
    }

    Page(
        if (form.isNew) form.type.label else "Edit ${form.type.label.lowercase().replace("mot", "MOT")}", back,
        bottom = {
            Surface(color = LocalPalette.current.page) {
                BigButton("Save", Modifier.imePadding().navigationBarsPadding().padding(horizontal = 16.dp, vertical = 10.dp), !saving) { save() }
            }
        },
    ) {
        when (form.type) {
            EntryType.ODOMETER -> OdometerInput(car, form, ::set, wrong(Field.ODOMETER), focus = form.isNew)
            EntryType.FAULT -> {
                FaultInputs(car, form, ::set, wrong(Field.CODE))
                OdometerInput(car, form, ::set, wrong(Field.ODOMETER))
                MeaningInputs(car, form.code, codeMeaning, codeSource, { codeMeaning = it }, { codeSource = it })
                Input("Live readings (optional)", form.readings, { set(form.copy(readings = it)) }, hint = "Copy anything useful off the scanner, such as coolant temperature.", lines = 2)
            }
            EntryType.OIL -> {
                Choice(OilAction.entries, form.oilAction, { it.label }) { set(form.copy(oilAction = it)) }
                if (form.oilAction == OilAction.TOP_UP) {
                    Input("Oil added", form.litres, { set(form.copy(litres = it)) }, error = wrong(Field.LITRES), keyboard = KeyboardType.Decimal, suffix = "litres")
                    Text("Level afterwards, if you checked", style = MaterialTheme.typography.titleMedium)
                }
                Dipstick(form.oilLevel) { set(form.copy(oilLevel = it)) }
                wrong(Field.LEVEL)?.let { ErrorText(it) }
                if (form.oilLevel != null && form.oilLevel!! < 0 && form.oilAction == OilAction.LEVEL) {
                    Warning("Top it up before you drive it. Running below the minimum mark can wreck the engine.", danger = true)
                }
                OdometerInput(car, form, ::set, wrong(Field.ODOMETER))
                Input("Oil grade (optional)", form.grade, { set(form.copy(grade = it)) }, hint = "Copy it from the bottle.")
            }
            EntryType.FUEL -> {
                PumpInput(model, form) { set(it(form)) }
                Input("Fuel", form.litres, { set(form.copy(litres = it)) }, error = wrong(Field.LITRES), keyboard = KeyboardType.Decimal, suffix = "litres")
                CostInput(form, ::set, wrong(Field.COST), "Total paid")
                OdometerInput(car, form, ::set, wrong(Field.ODOMETER))
                Toggle("Filled to the top", form.fullTank, "True mpg is worked out from one full tank to the next.") { set(form.copy(fullTank = it)) }
                Toggle("I missed logging one before this", form.missedPrevious) { set(form.copy(missedPrevious = it)) }
            }
            EntryType.SERVICE -> {
                Input("What was done", form.title, { set(form.copy(title = it)) }, error = wrong(Field.TITLE))
                Toggle("This was an oil change", form.oilChange) { set(form.copy(oilChange = it)) }
                if (!form.oilChange) SystemInput(form.system) { set(form.copy(system = it)) }
                val jobs = car.data.jobs.filter { !it.finished || it.id == form.jobId }
                if (jobs.isNotEmpty()) {
                    Text("Which job does this complete?", style = MaterialTheme.typography.titleMedium)
                    Choice(listOf(null) + jobs, jobs.firstOrNull { it.id == form.jobId }, { it?.name ?: "None" }) { j ->
                        set(form.copy(jobId = j?.id, system = j?.system ?: form.system, title = form.title.ifBlank { j?.name.orEmpty() }))
                    }
                }
                OdometerInput(car, form, ::set, wrong(Field.ODOMETER))
            }
            EntryType.SYMPTOM -> {
                Input("What did you notice?", form.title, { set(form.copy(title = it)) }, error = wrong(Field.TITLE), hint = "Such as a grind on startup.")
                ClipsInput(model, form) { set(it(form)) }
                Text("When does it happen?", style = MaterialTheme.typography.titleMedium)
                Choice(SymptomWhen.entries, form.happensWhen, { it.label }) { set(form.copy(happensWhen = if (form.happensWhen == it) null else it)) }
                SystemInput(form.system) { set(form.copy(system = it)) }
                Text("Was it any of these?", style = MaterialTheme.typography.titleMedium)
                Choice(listOf(null) + DangerSign.entries, form.danger, { it?.label ?: "None of these" }) { d ->
                    val system = when (d) {
                        DangerSign.OIL_PRESSURE -> CarSystem.OIL
                        DangerSign.BRAKES -> CarSystem.BRAKES
                        DangerSign.FLASHING_ENGINE_LIGHT, DangerSign.OVERHEATING -> CarSystem.ENGINE
                        null -> form.system
                    }
                    set(form.copy(danger = d, system = system))
                }
                form.danger?.let { Warning(it.advice, danger = true) }
                if (!form.isNew) DateInput("Sorted on (leave empty if not)", form.resolvedOn, wrong(Field.EXPIRES)) { set(form.copy(resolvedOn = it)) }
                OdometerInput(car, form, ::set, wrong(Field.ODOMETER))
            }
            EntryType.MOT -> {
                Choice(listOf(true, false), form.passed, { if (it) "Passed" else "Failed" }) { set(form.copy(passed = it)) }
                DateInput("Runs out on", form.expires, wrong(Field.EXPIRES)) { set(form.copy(expires = it)) }
                OdometerInput(car, form, ::set, wrong(Field.ODOMETER))
                MotItemsInput(form, ::set)
            }
            EntryType.TAX, EntryType.INSURANCE -> DateInput("Runs out on", form.expires, wrong(Field.EXPIRES)) { set(form.copy(expires = it)) }
            EntryType.PART_FITTED -> {
                Input("Part", form.partName, { set(form.copy(partName = it)) }, error = wrong(Field.PART), hint = "Such as front brake pads.")
                SystemInput(form.system) { set(form.copy(system = it)) }
                OdometerInput(car, form, ::set, wrong(Field.ODOMETER))
                Input("Brand", form.brand, { set(form.copy(brand = it)) })
                Input("Part number", form.partNumber, { set(form.copy(partNumber = it)) }, options = KeyboardOptions(capitalization = KeyboardCapitalization.Characters, autoCorrectEnabled = false))
                Input("Shop", form.shop, { set(form.copy(shop = it)) })
                DateInput("Warranty ends", form.warranty, wrong(Field.WARRANTY)) { set(form.copy(warranty = it)) }
            }
            EntryType.PART_REMOVED -> {
                val fitted = car.data.parts.filter { car.lifeOf(it).removed == null || it.id == form.partId }
                Choice(fitted, fitted.firstOrNull { it.id == form.partId }, { it.name }) { set(form.copy(partId = it.id)) }
                wrong(Field.PART)?.let { ErrorText(it) }
                OdometerInput(car, form, ::set, wrong(Field.ODOMETER))
            }
            EntryType.SHIFT, EntryType.TRIP -> {
                Input("Miles driven", form.miles, { set(form.copy(miles = it)) }, error = wrong(Field.MILES), keyboard = KeyboardType.Decimal)
                Input("Who for", form.employer, { set(form.copy(employer = it)) })
                OdometerInput(car, form, ::set, wrong(Field.ODOMETER), "Odometer at the end")
            }
            EntryType.PURCHASE, EntryType.MOD, EntryType.NOTE -> {
                Input(if (form.type == EntryType.PURCHASE) "Where from (optional)" else "Title", form.title, { set(form.copy(title = it)) }, error = wrong(Field.TITLE))
                OdometerInput(car, form, ::set, wrong(Field.ODOMETER))
                if (form.type == EntryType.MOD) Warning("Tell your insurer about any modification. Not telling them can make the policy invalid.")
            }
        }

        problems?.oddReading?.let { message ->
            Warning(message) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    QuietButton("I'll fix it") { problems = null }
                    QuietButton("Save it anyway") { form = form.copy(keepOddReading = true); save(form) }
                }
                Faded("If you save it anyway, it's kept on the timeline but left out of the sums.")
            }
        }

        DateInput("Date", form.date, wrong(Field.DATE)) { set(form.copy(date = it)) }
        Toggle("Only roughly", form.dateApprox, "Shows the date as \"around\".") { set(form.copy(dateApprox = it)) }
        if (form.type !in setOf(EntryType.FUEL, EntryType.ODOMETER, EntryType.SHIFT, EntryType.FAULT, EntryType.PART_REMOVED)) CostInput(form, ::set, wrong(Field.COST))
        Input("Notes", form.notes, { set(form.copy(notes = it)) }, lines = 2)
        PhotosInput(model, form) { set(it(form)) }
    }
}

@Composable
private fun ErrorText(text: String) = Text(text, color = LocalPalette.current.stop, style = MaterialTheme.typography.bodySmall)

@Composable
private fun OdometerInput(car: CarView, form: EntryForm, set: (EntryForm) -> Unit, error: String?, label: String = "Odometer", focus: Boolean = false) {
    val focuser = remember { FocusRequester() }
    if (focus) LaunchedEffect(Unit) { focuser.requestFocus() }
    val day = parseUkDate(form.date)
    val guess = day?.let(car::milesOn)
    val hint = when {
        guess == null -> "Whole miles, as shown on the dashboard."
        form.type == EntryType.ODOMETER && !guess.atMost && !guess.atLeast -> "Should be about ${guess.miles.grouped()}."
        guess.atMost -> "Leave empty if you don't know. It was at most ${guess.miles.grouped()}."
        form.type == EntryType.ODOMETER && guess.atLeast -> "Should be at least ${guess.miles.grouped()}."
        else -> "Leave empty and it's estimated at about ${guess.miles.grouped()}."
    }
    Input(
        label, form.odometer, { set(form.copy(odometer = it.filter(Char::isDigit).take(7), keepOddReading = false)) },
        Modifier.focusRequester(focuser), error, hint, KeyboardType.Number, suffix = "miles", big = true,
    )
}

@Composable
private fun CostInput(form: EntryForm, set: (EntryForm) -> Unit, error: String?, label: String = "Cost") =
    Input(label, form.cost, { set(form.copy(cost = it)) }, error = error, keyboard = KeyboardType.Decimal, suffix = "£")

@Composable
private fun SystemInput(selected: CarSystem, onPick: (CarSystem) -> Unit) {
    Text("Part of the car", style = MaterialTheme.typography.titleMedium)
    Choice(CarSystem.entries, selected, { it.label }, onPick = onPick)
}

@Composable
private fun FaultInputs(car: CarView, form: EntryForm, set: (EntryForm) -> Unit, error: String?) {
    val focuser = remember { FocusRequester() }
    if (form.isNew && car.recentCodes.isEmpty()) LaunchedEffect(Unit) { focuser.requestFocus() }
    if (car.recentCodes.isNotEmpty()) {
        Choice(car.recentCodes, FaultCodes.tidy(form.code), { it }) { set(form.copy(code = it)) }
    }
    Input(
        "Fault code", form.code, { set(form.copy(code = it.uppercase().take(7))) }, Modifier.focusRequester(focuser), error,
        hint = "Such as P0016", big = true, options = KeyboardOptions(capitalization = KeyboardCapitalization.Characters, autoCorrectEnabled = false),
    )
    Choice(FaultAction.entries, form.faultAction, { it.label }) { set(form.copy(faultAction = it)) }
    if (form.faultAction == FaultAction.CLEARED) {
        Warning(
            "Before you clear it, write down the code and take a photo of the scanner. Clearing wipes the stored fault details and resets " +
                "the car's self-checks (readiness monitors), which need some driving to finish again.",
        )
    }
}

@Composable
private fun MeaningInputs(car: CarView, typed: String, meaning: String, source: String, onMeaning: (String) -> Unit, onSource: (String) -> Unit) {
    val code = FaultCodes.tidy(typed)
    if (!FaultCodes.isValid(code)) return
    val known = FaultCodes.checkedMeaning(code)
    val own = car.data.codeNotes.firstOrNull { it.code == code }
    if (known != null || own != null) {
        Column {
            Text(known?.meaning ?: own!!.meaning)
            Faded("Source: ${known?.source ?: own!!.source}", style = MaterialTheme.typography.bodySmall)
        }
    } else {
        Faded("${FaultCodes.family(code)}. MotorMate has no checked meaning for $code yet. You can add one.")
        Input("Meaning (optional)", meaning, onMeaning)
        if (meaning.isNotBlank()) Input("Where that came from", source, onSource)
    }
}

/** What the tester wrote down. On the latest test, each line becomes a job. */
@Composable
private fun MotItemsInput(form: EntryForm, set: (EntryForm) -> Unit) {
    Text("What the tester found", style = MaterialTheme.typography.titleMedium)
    form.motItems.forEach { item ->
        fun change(next: MotItem?) = set(form.copy(motItems = form.motItems.mapNotNull { if (it.id == item.id) next else it }))
        Input("Advisory or defect", item.text, { change(item.copy(text = it)) }, lines = 2)
        Choice(MotKind.entries, item.kind, { it.label }) { change(item.copy(kind = it)) }
        QuietButton("Remove") { change(null) }
    }
    QuietButton("Add an advisory or defect") { set(form.copy(motItems = form.motItems + MotItem(newId(), form.id, MotKind.ADVISORY, ""))) }
    if (form.motItems.any { it.kind == MotKind.DANGEROUS }) Warning("Don't drive it until anything marked dangerous has been repaired.", danger = true)
}

/** Takes a photo of the pump or receipt, keeps it with the entry, and fills in what it can read for the owner to check. */
@Composable
private fun PumpInput(model: AppViewModel, form: EntryForm, change: ((EntryForm) -> EntryForm) -> Unit) {
    var said by rememberSaveable { mutableStateOf<String?>(null) }
    fun read(uri: Uri) = model.readPump(form.id, uri) { photo, r ->
        change { f ->
            f.copy(
                photos = f.photos + photo,
                litres = r.ml?.let { String.format(java.util.Locale.UK, "%.2f", it / 1000.0) } ?: f.litres,
                cost = r.pence?.let { String.format(java.util.Locale.UK, "%d.%02d", it / 100, it % 100) } ?: f.cost,
            )
        }
        said = when {
            r.adds -> "Read from the photo, and the litres and price add up. Check them before you save."
            r.ml != null || r.pence != null -> "Only some of it could be read, so check it carefully."
            else -> "Those numbers couldn't be read. The photo is kept, so type them in from it."
        }
    }
    val takePhoto = rememberCamera(model, ::read)
    val gallery = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { it?.let(::read) }
    if (form.isNew) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        QuietButton("Photograph pump or receipt", onClick = takePhoto)
        QuietButton("Use a photo") { gallery.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
    }
    said?.let { Faded(it) }
}

/** Opens the camera app, and hands back the picture if one was taken. */
@Composable
fun rememberCamera(model: AppViewModel, onPhoto: (Uri) -> Unit): () -> Unit {
    val context = LocalContext.current
    var path by rememberSaveable { mutableStateOf<String?>(null) }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { taken ->
        path?.let { if (taken) onPhoto(Uri.fromFile(File(it))) }
    }
    return {
        val file = model.newCapture("jpg")
        path = file.path
        try {
            camera.launch(FileProvider.getUriForFile(context, "${context.packageName}.files", file))
        } catch (_: android.content.ActivityNotFoundException) {
            model.say("There's no camera app to open.")
        }
    }
}

/** Type dd/mm/yyyy or use the calendar. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DateInput(label: String, value: String, error: String?, onChange: (String) -> Unit) {
    var picking by remember { mutableStateOf(false) }
    OutlinedTextField(
        value, onChange, Modifier.fillMaxWidth(), label = { Text(label) }, textStyle = MaterialTheme.typography.bodyLarge,
        placeholder = { Text("dd/mm/yyyy") }, isError = error != null, supportingText = error?.let { { Text(it) } }, singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text), shape = MaterialTheme.shapes.medium,
        trailingIcon = { TextButton({ picking = true }, Modifier.heightIn(min = 48.dp)) { Text("Pick") } },
    )
    if (picking) {
        val start = parseUkDate(value) ?: LocalDate.now()
        val picker = rememberDatePickerState(start.atStartOfDay().toInstant(ZoneOffset.UTC).toEpochMilli())
        DatePickerDialog(
            { picking = false },
            confirmButton = {
                TextButton({
                    picker.selectedDateMillis?.let { onChange(Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate().uk()) }
                    picking = false
                }) { Text("OK") }
            },
            dismissButton = { TextButton({ picking = false }) { Text("Cancel") } },
        ) { DatePicker(picker) }
    }
}

@Composable
private fun PhotosInput(model: AppViewModel, form: EntryForm, change: ((EntryForm) -> EntryForm) -> Unit) {
    fun add(uri: Uri) = model.addPhoto(form.id, uri) { a -> change { it.copy(photos = it.photos + a) } }
    val gallery = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { it?.let(::add) }
    val takePhoto = rememberCamera(model, ::add)
    val pictures = form.photos.filter { it.isPicture }
    if (pictures.isNotEmpty()) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            pictures.forEach { a ->
                Row {
                    Photo(model.photos.file(a.fileName), "Attached photo", Modifier.size(96.dp).clip(MaterialTheme.shapes.small))
                    IconButton({ change { it.copy(photos = it.photos - a, removedPhotos = it.removedPhotos + a) } }) {
                        Icon(painterResource(R.drawable.ic_close), "Remove photo")
                    }
                }
            }
        }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        QuietButton("Take photo", onClick = takePhoto)
        QuietButton("Choose photo") { gallery.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
    }
}
