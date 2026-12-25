package uk.motormate.app.ui

import android.Manifest
import android.content.Intent
import android.os.Build
import android.provider.Settings as PhoneSettings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import uk.motormate.app.BuildInfo
import uk.motormate.app.backup.Backup
import uk.motormate.app.data.Settings
import uk.motormate.app.data.ThemeChoice
import uk.motormate.app.data.Vehicle
import uk.motormate.app.data.newId
import uk.motormate.app.domain.CarView
import uk.motormate.app.work.DailyWorker
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val ANY = arrayOf("*/*")

@Composable
fun MoreScreen(model: AppViewModel, car: CarView, settings: Settings, go: (String) -> Unit, tabs: @Composable () -> Unit) {
    val context = LocalContext.current
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { it?.let(model::exportTo) }
    val import = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { it?.let(model::readImport) }
    val folder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { it?.let(model::chooseBackupFolder) }
    val shifts = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { it?.let { uri -> model.importShifts(uri, car) } }
    var allowed by remember { mutableStateOf(DailyWorker.canNotify(context)) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        allowed = DailyWorker.canNotify(context)
        // Android only shows its question a couple of times. After that the settings page is the only way.
        if (!ok) context.startActivity(Intent(PhoneSettings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(PhoneSettings.EXTRA_APP_PACKAGE, context.packageName))
    }
    var copies by remember { mutableStateOf(false) }

    Page("More", bottom = tabs) {
        LineItem("Cars", "Switch, add, edit or archive", { go(Routes.CARS) })
        Rule()
        LineItem("History pack", "The car's history as a PDF, for selling it", { go(Routes.HISTORY) })
        Rule()

        Heading("Reminders")
        if (allowed) Faded("On. MotorMate checks once a day and tells you about jobs, renewals and overdue oil checks.")
        else {
            Warning("Notifications are off, so MotorMate can't remind you about anything.")
            QuietButton("Turn them on") {
                if (Build.VERSION.SDK_INT >= 33) ask.launch(Manifest.permission.POST_NOTIFICATIONS)
                else context.startActivity(Intent(PhoneSettings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(PhoneSettings.EXTRA_APP_PACKAGE, context.packageName))
            }
        }
        Text("Remind me to check the oil every", style = MaterialTheme.typography.titleMedium)
        Choice(listOf(7, 14, 30), settings.oilCheckEveryDays, { "$it days" }, onPick = model::oilCheckEvery)

        Heading("Backup")
        settings.backupProblem?.let { Warning(it) }
        Text(
            when {
                settings.backupFolder == null -> "Choose a folder on your phone and MotorMate copies everything there daily. Until you do, uninstalling the app would lose your history."
                settings.lastBackupAt == 0L -> "Not backed up yet."
                else -> "Last backed up ${Instant.ofEpochMilli(settings.lastBackupAt).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("dd/MM/yyyy 'at' HH:mm"))}."
            },
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            QuietButton(if (settings.backupFolder == null) "Choose folder" else "Change folder") { folder.launch(null) }
            if (settings.backupFolder != null) QuietButton("Back up now") { model.backUpNow() }
        }
        Faded("Keep a copy off the phone too. Export makes a file you can send to Google Drive or a computer.")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            QuietButton("Export") { export.launch("motormate-${LocalDate.now()}${Backup.SUFFIX}") }
            QuietButton("Import") { import.launch(ANY) }
        }
        QuietButton("Restore an earlier copy") { copies = true }

        Heading("Work shifts")
        Text("Bring in the miles and odometer readings from your shifts, so wear and mileage estimates are closer to the truth. In WorkMate, use You, then Export car miles. Importing again only updates what's changed.")
        QuietButton("Import shifts") { shifts.launch(ANY) }
        Faded("Not using WorkMate? Add work shifts by hand from the timeline.")

        Heading("Look")
        Choice(ThemeChoice.entries, settings.theme, { it.label }, onPick = model::theme)

        Spacer(Modifier.height(8.dp))
        Faded("MotorMate ${BuildInfo.version(context)}. Your data stays on this phone unless you export it, choose a backup folder that syncs, or use Android's own backup.")
    }
    if (copies) LocalCopies(model) { copies = false }
}

@Composable
private fun LocalCopies(model: AppViewModel, close: () -> Unit) {
    val files = remember { model.localCopies() }
    androidx.compose.material3.AlertDialog(
        onDismissRequest = close,
        title = { Text("Copies kept in the app") },
        text = {
            Column {
                if (files.isEmpty()) Text("None yet. One is made each day something changes.")
                files.forEach { f ->
                    val at = Instant.ofEpochMilli(f.lastModified()).atZone(ZoneId.systemDefault())
                    LineItem(at.format(DateTimeFormatter.ofPattern("dd/MM/yyyy, HH:mm")), if (f.name.startsWith("before")) "Kept before a restore" else "Daily copy", { close(); model.readCopy(f) })
                }
            }
        },
        confirmButton = { androidx.compose.material3.TextButton(close) { Text("Close") } },
    )
}

@Composable
fun CarsScreen(model: AppViewModel, vehicles: List<Vehicle>, current: Vehicle, go: (String) -> Unit, back: () -> Unit) {
    Page("Cars", back) {
        vehicles.forEach { v ->
            Column {
                Text(v.name, style = MaterialTheme.typography.headlineSmall)
                Faded(listOf(v.year?.toString().orEmpty(), v.make, v.model, v.engine, v.fuel.lowercase(), v.gearbox.lowercase()).filter { it.isNotBlank() }.joinToString(" "))
                if (v.archived) Faded("Archived. ${v.archivedReason}")
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (v.id == current.id) QuietButton("Showing now") { back() } else QuietButton("Show this car") { model.select(v); back() }
                QuietButton("Edit") { go(Routes.car(v.id)) }
            }
            Rule()
        }
        BigButton("Add a car") { go(Routes.car()) }
    }
}

@Composable
fun EditCarScreen(model: AppViewModel, old: Vehicle?, back: () -> Unit) {
    var deleting by remember { mutableStateOf(false) }
    Page(if (old == null) "New car" else "Edit car", back) {
        CarForm(old) { model.saveVehicle(it, select = old == null, then = back) }
        if (old != null) QuietButton("Delete car", danger = true) { deleting = true }
    }
    if (deleting && old != null) Confirm(
        "Delete ${old.name} and its whole history?", "Every entry, part and job for this car goes. To keep the history of a car you've sold or scrapped, archive it instead.",
        "Delete everything", { deleting = false },
    ) {
        deleting = false
        back()
        model.deleteVehicle(old)
    }
}

@Composable
private fun CarForm(old: Vehicle?, onSave: (Vehicle) -> Unit) {
    var name by rememberSaveable { mutableStateOf(old?.name.orEmpty()) }
    var make by rememberSaveable { mutableStateOf(old?.make.orEmpty()) }
    var modelName by rememberSaveable { mutableStateOf(old?.model.orEmpty()) }
    var year by rememberSaveable { mutableStateOf(old?.year?.toString().orEmpty()) }
    var engine by rememberSaveable { mutableStateOf(old?.engine.orEmpty()) }
    var fuel by rememberSaveable { mutableStateOf(old?.fuel.orEmpty()) }
    var gearbox by rememberSaveable { mutableStateOf(old?.gearbox.orEmpty()) }
    var reg by rememberSaveable { mutableStateOf(old?.registration.orEmpty()) }
    var vin by rememberSaveable { mutableStateOf(old?.vin.orEmpty()) }
    var archived by rememberSaveable { mutableStateOf(old?.archived ?: false) }
    var reason by rememberSaveable { mutableStateOf(old?.archivedReason.orEmpty()) }
    var error by remember { mutableStateOf<String?>(null) }

    Input("Name", name, { name = it }, error = error, hint = "What you call it.")
    Input("Make", make, { make = it })
    Input("Model", modelName, { modelName = it })
    Input("Year", year, { year = it.filter(Char::isDigit).take(4) }, keyboard = KeyboardType.Number)
    Input("Engine", engine, { engine = it }, hint = "Such as 1.33.")
    Choice(listOf("Petrol", "Diesel", "Hybrid", "Electric"), fuel, { it }) { fuel = it }
    Choice(listOf("Manual", "Automatic"), gearbox, { it }) { gearbox = it }
    Input("Registration (optional)", reg, { reg = it.uppercase() })
    Input("VIN (optional)", vin, { vin = it.uppercase() })
    if (old != null) {
        Toggle("Archived", archived, "For a car you've sold or scrapped. Keeps its history and stops its reminders.") { archived = it }
        if (archived) Input("What happened to it", reason, { reason = it })
    }
    BigButton("Save") {
        val called = name.trim().ifBlank { "$make $modelName".trim() }
        if (called.isBlank()) error = "Give it a name, or a make and model."
        else onSave(
            (old ?: Vehicle(newId(), "", createdAt = System.currentTimeMillis())).copy(
                name = called, make = make.trim(), model = modelName.trim(), year = year.toIntOrNull(), engine = engine.trim(), fuel = fuel, gearbox = gearbox,
                registration = reg.trim(), vin = vin.trim(), archived = archived, archivedReason = if (archived) reason.trim() else "",
            ),
        )
    }
}

@Composable
fun WelcomeScreen(model: AppViewModel) {
    var adding by rememberSaveable { mutableStateOf(false) }
    val import = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { it?.let(model::readImport) }
    BackHandler(adding) { adding = false }
    if (adding) {
        Page("Your car", { adding = false }) { CarForm(null) { model.saveVehicle(it, select = true) {} } }
        return
    }
    Page("MotorMate") {
        Text("Your car's memory, mechanic's notebook and accountant.", style = MaterialTheme.typography.headlineMedium)
        Text("Start with a car, or bring in a file you already have.")
        BigButton("Add a car") { adding = true }
        QuietButton("Import a file") { import.launch(ANY) }
    }
}
