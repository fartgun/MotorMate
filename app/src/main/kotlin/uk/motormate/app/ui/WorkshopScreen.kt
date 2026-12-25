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
import androidx.compose.ui.text.input.KeyboardType
import uk.motormate.app.data.Job
import uk.motormate.app.data.Spec
import uk.motormate.app.data.newId
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import uk.motormate.app.domain.CarView
import uk.motormate.app.domain.Session
import uk.motormate.app.domain.summary
import uk.motormate.core.CarSystem
import uk.motormate.core.EntryType
import uk.motormate.core.parseMiles
import uk.motormate.core.parseUkDate
import uk.motormate.core.pounds
import uk.motormate.core.uk

private enum class Shelf(val label: String) { JOBS("Jobs"), FAULTS("Faults"), OIL("Oil"), PARTS("Parts"), MOT("MOT"), BUILD("Build"), SPECS("Specs") }

@Composable
fun WorkshopScreen(model: AppViewModel, car: CarView, go: (String) -> Unit, tabs: @Composable () -> Unit) {
    var shelf by rememberSaveable { mutableStateOf(Shelf.JOBS) }
    Page("Workshop", bottom = tabs) {
        Choice(Shelf.entries, shelf, { it.label }) { shelf = it }
        when (shelf) {
            Shelf.JOBS -> {
                if (car.jobs.isEmpty()) Faded("Add the jobs this car needs, such as an oil change every so many miles, and MotorMate counts down to each one.")
                Column {
                    car.jobs.forEach { j ->
                        LineItem(j.name, j.due.reason, { go(Routes.job(j.jobId)) })
                        Rule()
                    }
                }
                BigButton("Add a job") { go(Routes.job()) }
                val done = car.data.jobs.filter { it.finished }
                if (done.isNotEmpty()) {
                    Heading("Finished")
                    Column { done.forEach { j -> LineItem(j.name, car.lastDone(j)?.dateText(), { go(Routes.job(j.id)) }) } }
                }
            }
            Shelf.FAULTS -> FaultShelf(car, go)
            Shelf.OIL -> {
                OilFigures(car)
                BigButton("Open the oil tracker") { go(Routes.OIL) }
            }
            Shelf.PARTS -> {
                val (off, on) = car.data.parts.map(car::lifeOf).partition { it.removed != null }
                if (car.data.parts.isEmpty()) Faded("Log parts as you fit them, and MotorMate keeps track of how many miles each one has done.")
                Column {
                    on.forEach { l ->
                        LineItem(l.part.name, l.summary(), { go(Routes.part(l.part.id)) })
                        Rule()
                    }
                }
                BigButton("Fit a part") { go(Routes.add(EntryType.PART_FITTED)) }
                if (off.isNotEmpty()) {
                    Heading("Taken off")
                    Column { off.forEach { l -> LineItem(l.part.name, l.summary(), { go(Routes.part(l.part.id)) }) } }
                }
            }
            Shelf.MOT -> MotShelf(car, go)
            Shelf.BUILD -> BuildShelf(model, car, go)
            Shelf.SPECS -> {
                Faded("MotorMate never fills these in for you. Each one needs a source, and counts as unverified until you've confirmed it.")
                Column {
                    car.data.specs.forEach { s ->
                        LineItem(s.name, (if (s.confirmed) "Confirmed" else "Unverified") + ". Source: ${s.source}", { go(Routes.spec(s.id)) }, trailing = s.value)
                        Rule()
                    }
                }
                BigButton("Add a spec") { go(Routes.spec()) }
            }
        }
    }
}

@Composable
fun JobScreen(model: AppViewModel, car: CarView, id: String?, go: (String) -> Unit, back: () -> Unit) {
    val old = car.job(id)
    if (id != null && old == null) return
    var name by rememberSaveable { mutableStateOf(old?.name.orEmpty()) }
    var system by rememberSaveable { mutableStateOf(old?.system ?: CarSystem.ENGINE) }
    var repeats by rememberSaveable { mutableStateOf(old == null || old.everyMiles != null || old.everyMonths != null) }
    var miles by rememberSaveable { mutableStateOf(old?.everyMiles?.toString().orEmpty()) }
    var months by rememberSaveable { mutableStateOf(old?.everyMonths?.toString().orEmpty()) }
    var percent by rememberSaveable { mutableStateOf((old?.workMilePercent ?: 100).toString()) }
    var source by rememberSaveable { mutableStateOf(old?.ruleSource.orEmpty()) }
    var dueOn by rememberSaveable { mutableStateOf(old?.dueOn?.uk().orEmpty()) }
    var dueMiles by rememberSaveable { mutableStateOf(old?.dueMiles?.toString().orEmpty()) }
    var notes by rememberSaveable { mutableStateOf(old?.notes.orEmpty()) }
    var tools by rememberSaveable { mutableStateOf(old?.tools.orEmpty()) }
    var steps by rememberSaveable { mutableStateOf(old?.steps.orEmpty()) }
    val running by model.session.collectAsStateWithLifecycle()
    var error by remember { mutableStateOf<String?>(null) }
    var deleting by remember { mutableStateOf(false) }

    fun save() {
        val m = miles.ifBlank { null }?.let(::parseMiles)
        val mo = months.trim().toIntOrNull()
        val pc = percent.trim().toIntOrNull()
        val d = dueOn.ifBlank { null }?.let(::parseUkDate)
        val dm = dueMiles.ifBlank { null }?.let(::parseMiles)
        error = when {
            name.isBlank() -> "Give the job a name."
            repeats && miles.isNotBlank() && (m == null || m == 0) -> "Miles should be a whole number."
            repeats && months.isNotBlank() && (mo == null || mo !in 1..240) -> "Months should be a whole number."
            repeats && m == null && mo == null -> "How often? Fill in miles, months or both."
            repeats && (pc == null || pc !in 100..300) -> "Work miles can count as 100% to 300%."
            !repeats && dueOn.isNotBlank() && d == null -> "Use day/month/year for the date."
            !repeats && dueMiles.isNotBlank() && dm == null -> "The mileage should be a whole number."
            else -> null
        }
        if (error != null) return
        val job = (old ?: Job(newId(), car.vehicle.id, "", system, createdAt = System.currentTimeMillis())).copy(
            name = name.trim(), system = system, everyMiles = m.takeIf { repeats }, everyMonths = mo.takeIf { repeats },
            workMilePercent = if (repeats) pc!! else 100, ruleSource = source.trim(),
            dueOn = d.takeIf { !repeats }, dueMiles = dm.takeIf { !repeats }, notes = notes.trim(), tools = tools.trim(), steps = steps.trim(),
        )
        model.act(then = back) { model.garage.save(job) }
    }

    Page(if (old == null) "New job" else "Job", back) {
        if (old != null) {
            Text(old.name, style = MaterialTheme.typography.headlineMedium)
            car.jobs.firstOrNull { it.jobId == old.id }?.let { Text(it.due.reason) }
            Faded("${car.ruleOf(old).describe()}." + if (old.ruleSource.isNotBlank()) " Source: ${old.ruleSource}." else "")
            if (!old.finished) {
                BigButton("I've done this") { go(Routes.add(EntryType.SERVICE, job = old.id)) }
                if (running == null) QuietButton("Start job mode") { model.start(Session.of(old, System.currentTimeMillis())); go(Routes.JOB_MODE) }
                else QuietButton("Carry on: ${running!!.title}") { go(Routes.JOB_MODE) }
            }
            car.lastDone(old)?.let { e -> LineItem("Last done ${e.dateText()}", car.milesFor(e)?.text(), { go(Routes.entry(e.entry.id)) }) }
            if (old.finished) QuietButton("Put it back on the list") { model.act(then = back) { model.garage.save(old.copy(finished = false)) } }
            Heading("Change it")
        }
        Input("Job", name, { name = it }, hint = "Such as an oil and filter change.")
        Choice(CarSystem.entries, system, { it.label }) { system = it }
        Choice(listOf(true, false), repeats, { if (it) "Repeats" else "One-off" }) { repeats = it }
        if (repeats) {
            Input("Every", miles, { miles = it }, keyboard = KeyboardType.Number, suffix = "miles")
            Input("Or every", months, { months = it }, keyboard = KeyboardType.Number, suffix = "months", hint = "Whichever comes first.")
            Input("Where the interval comes from", source, { source = it }, hint = "Such as the handbook, or your own choice.")
            Input(
                "Work miles count as", percent, { percent = it }, keyboard = KeyboardType.Number, suffix = "%",
                hint = "Short, cold delivery trips are harder on a car. There's no official figure, so 100 means no adjustment and anything higher is your own call.",
            )
        } else {
            DateInput("Do it by (optional)", dueOn, null) { dueOn = it }
            Input("Or by this mileage (optional)", dueMiles, { dueMiles = it }, keyboard = KeyboardType.Number, suffix = "miles")
        }
        Input("Tools for job mode", tools, { tools = it }, lines = 2, hint = "One per line.")
        Input("Steps for job mode", steps, { steps = it }, lines = 2, hint = "One per line. You can add more while you work.")
        Input("Notes", notes, { notes = it }, lines = 2)
        error?.let { Warning(it) }
        BigButton("Save") { save() }
        if (old != null && !old.finished && !repeats && car.lastDone(old) == null) {
            QuietButton("Move to the build planner") { model.act("Moved to Build in Workshop", back) { model.garage.moveToPlanner(old) } }
        }
        if (old != null) QuietButton("Delete job", danger = true) { deleting = true }
    }
    if (deleting) Confirm("Delete this job?", "Its countdown goes. Work you've already logged stays on the timeline.", "Delete", { deleting = false }) {
        deleting = false
        back()
        model.act("Deleted") { model.garage.deleteJob(old!!.id) }
    }
}

@Composable
fun PartScreen(model: AppViewModel, car: CarView, id: String, go: (String) -> Unit, back: () -> Unit) {
    val part = car.part(id) ?: return
    val life = car.lifeOf(part)
    var deleting by remember { mutableStateOf(false) }
    Page("Part", back) {
        Text(part.name, style = MaterialTheme.typography.headlineMedium)
        Text((if (life.removed == null) "On the car: " else "Did ") + life.summary())
        Column {
            Fact("System", part.system.label)
            if (part.brand.isNotBlank()) Fact("Brand", part.brand)
            if (part.partNumber.isNotBlank()) Fact("Part number", part.partNumber)
            part.pricePence?.let { Fact("Price", pounds(it)) }
            if (part.shop.isNotBlank()) Fact("Shop", part.shop)
            part.warrantyEnds?.let { Fact("Warranty", if (it < car.today) "Ended ${it.uk()}" else "Until ${it.uk()}") }
        }
        Column {
            life.fitted?.let { e -> LineItem("Fitted ${e.dateText()}", car.milesFor(e)?.text(), { go(Routes.entry(e.entry.id)) }) }
            life.removed?.let { e -> LineItem("Came off ${e.dateText()}", car.milesFor(e)?.text(), { go(Routes.entry(e.entry.id)) }) }
        }
        if (life.removed == null) BigButton("Take it off") { go(Routes.add(EntryType.PART_REMOVED, part = part.id)) }
        life.fitted?.let { e -> QuietButton("Edit details") { go(Routes.edit(e.entry.id)) } }
        QuietButton("Delete part", danger = true) { deleting = true }
    }
    if (deleting) Confirm("Delete this part?", "This also deletes its fitted and removed entries. If it just came off the car, use Take it off instead.", "Delete", { deleting = false }) {
        deleting = false
        back()
        model.act("Deleted") { model.garage.deletePart(car, id) }
    }
}

@Composable
fun SpecScreen(model: AppViewModel, car: CarView, id: String?, back: () -> Unit) {
    val old = car.data.specs.firstOrNull { it.id == id }
    if (id != null && old == null) return
    var name by rememberSaveable { mutableStateOf(old?.name.orEmpty()) }
    var value by rememberSaveable { mutableStateOf(old?.value.orEmpty()) }
    var source by rememberSaveable { mutableStateOf(old?.source.orEmpty()) }
    var confirmed by rememberSaveable { mutableStateOf(old?.confirmed ?: false) }
    var error by remember { mutableStateOf<String?>(null) }
    Page(if (old == null) "New spec" else "Spec", back) {
        Input("What", name, { name = it }, hint = "Such as oil grade, or wheel nut torque.")
        Input("Value", value, { value = it; confirmed = false })
        Input("Source", source, { source = it }, hint = "Such as the handbook, with the page number.")
        Toggle("I've confirmed this against the source", confirmed, "Until then it's marked unverified.") { confirmed = it }
        error?.let { Warning(it) }
        BigButton("Save") {
            error = if (name.isBlank() || value.isBlank()) "Fill in what it is and its value." else if (source.isBlank()) "Every spec needs a source." else null
            if (error == null) model.act(then = back) {
                model.garage.save(Spec(old?.id ?: newId(), car.vehicle.id, name.trim(), value.trim(), source.trim(), confirmed))
            }
        }
        if (old != null) QuietButton("Delete", danger = true) { back(); model.act("Deleted") { model.garage.deleteSpec(old.id) } }
    }
}
