package uk.motormate.app.data

import androidx.room.withTransaction
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import uk.motormate.app.domain.CarData
import uk.motormate.app.domain.CarView
import uk.motormate.app.domain.FinishForm
import uk.motormate.core.EntryType
import uk.motormate.core.MotTest
import uk.motormate.core.MotText
import uk.motormate.core.Odometer
import uk.motormate.core.Reading
import uk.motormate.core.ReadingCheck
import uk.motormate.core.ShiftImport
import uk.motormate.core.uk
import java.time.LocalDate
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

fun newId(): String = UUID.randomUUID().toString()

data class ShiftImportResult(val added: Int, val updated: Int, val outsideOwnership: Int, val noMiles: Int)

/** The one place that reads and writes car data. Every change goes through here so backups know about it. */
@Singleton
class Garage @Inject constructor(
    private val db: MotorDatabase,
    private val settings: SettingsStore,
    private val photos: Photos,
) {
    private val dao = db.dao()

    val vehicles: Flow<List<Vehicle>> = dao.vehicles()

    /** The car on screen: the one chosen last, or the first that isn't archived. */
    @OptIn(ExperimentalCoroutinesApi::class)
    val current: Flow<CarView?> = combine(vehicles, settings.flow.map { it.vehicleId }.distinctUntilChanged()) { all, id ->
        all.firstOrNull { it.id == id } ?: all.firstOrNull { !it.archived } ?: all.firstOrNull()
    }.distinctUntilChanged().flatMapLatest { v -> if (v == null) flowOf(null) else view(v) }

    private fun view(vehicle: Vehicle): Flow<CarView> {
        val lists = combine(dao.entries(vehicle.id), dao.parts(vehicle.id), dao.jobs(vehicle.id), dao.specs(vehicle.id), dao.links(vehicle.id)) { e, p, j, s, l ->
            CarData(vehicle, e, p, j, s, l)
        }
        val plans = combine(dao.batches(vehicle.id), dao.mods(vehicle.id), dao.modParts(vehicle.id)) { b, m, p -> Triple(b, m, p) }
        val all = combine(lists, plans) { data, (b, m, p) -> data.copy(batches = b, mods = m, modParts = p) }
        return combine(all, dao.codeNotes(), dao.causes(vehicle.id), settings.flow.map { it.oilCheckEveryDays }.distinctUntilChanged()) { data, notes, causes, days ->
            CarView(data.copy(codeNotes = notes, causes = causes), LocalDate.now(), days)
        }
    }

    suspend fun viewOf(vehicle: Vehicle): CarView = view(vehicle).first()

    suspend fun save(vehicle: Vehicle) = write { dao.save(vehicle) }
    suspend fun save(job: Job) = write { dao.save(job) }
    suspend fun save(spec: Spec) = write { dao.save(spec) }
    suspend fun save(part: Part) = write { dao.save(part) }
    suspend fun save(note: CodeNote) = write { dao.save(note) }
    suspend fun save(link: Link) = write { dao.save(link) }
    suspend fun save(cause: Cause) = write { dao.save(cause) }

    /** Saves an entry with whatever details it has, and the part it introduces if there is one, all or nothing. */
    suspend fun save(full: FullEntry, part: Part? = null, removedPhotos: List<Attachment> = emptyList()) {
        write {
            part?.let { dao.save(it) }
            dao.save(full.entry.copy(updatedAt = System.currentTimeMillis()))
            full.fault?.let { dao.save(it) }
            full.oil?.let { dao.save(it) }
            full.fuel?.let { dao.save(it) }
            full.service?.let { dao.save(it) }
            full.symptom?.let { dao.save(it) }
            full.renewal?.let { dao.save(it) }
            full.shift?.let { dao.save(it) }
            full.partEvent?.let { dao.save(it) }
            full.attachments.forEach { dao.save(it) }
            if (full.entry.type == EntryType.MOT) saveMotItems(full)
            removedPhotos.forEach { dao.deleteAttachment(it.id) }
            // A one-off job is finished by doing it once. One that has been done before clearly comes round again.
            full.service?.jobId?.let { id ->
                dao.jobs(full.entry.vehicleId).first().firstOrNull { it.id == id && it.everyMiles == null && it.everyMonths == null && !it.finished &&
                        dao.timesDone(id) <= 1 }
                    ?.let { dao.save(it.copy(finished = true)) }
            }
        }
        removedPhotos.forEach { photos.file(it.fileName).delete() }
    }

    /** What the tester found on the latest test becomes jobs, due before the next one. Older tests only keep their notes. */
    private suspend fun saveMotItems(full: FullEntry) {
        dao.deleteMotItems(full.entry.id, full.motItems.map { it.id })
        val all = dao.entries(full.entry.vehicleId).first()
        val tests = all.filter { it.entry.type == EntryType.MOT }
        val latest = tests.none { it.entry.id != full.entry.id && (it.entry.date > full.entry.date || it.entry.date == full.entry.date && it.renewal?.passed == true && full.renewal?.passed == false) }
        val jobs = dao.jobs(full.entry.vehicleId).first().associateBy { it.id }
        val before = tests.filter { it.entry.id != full.entry.id }.flatMap { it.motItems }.filter { it.jobId != null && jobs[it.jobId]?.finished == false }.associateBy { MotText.key(it.text) }
        full.motItems.forEach { item ->
            if (!latest || item.jobId != null) return@forEach dao.save(item)
            val due = if (item.kind.fails) full.entry.date else full.renewal?.expiresOn
            // The same words again are the same job, still not done.
            val job = before[MotText.key(item.text)]?.jobId?.let(jobs::get)?.copy(dueOn = due)
                ?: Job(newId(), full.entry.vehicleId, item.text.take(120), MotText.system(item.text), dueOn = due, ruleSource = "MOT on ${full.entry.date.uk()}", createdAt = System.currentTimeMillis())
            dao.save(job)
            dao.save(item.copy(jobId = job.id))
        }
    }

    /** Adds tests read off the GOV.UK page, newest first so that only the latest makes jobs. A test that's already here only gains what it was missing. */
    suspend fun importMots(vehicleId: String, tests: List<MotTest>): Int {
        var added = 0
        tests.sortedWith(compareByDescending<MotTest> { it.date }.thenByDescending { it.passed == true }).forEach { t ->
            val here = dao.entries(vehicleId).first()
            val old = here.firstOrNull { it.entry.type == EntryType.MOT && it.entry.date == t.date && (it.renewal?.passed == null || t.passed == null || it.renewal.passed == t.passed) }
            val id = old?.entry?.id ?: newId()
            val readings = here.filter { it.entry.id != id && !it.entry.odometerSuspect }.mapNotNull { e -> e.entry.odometer?.let { Reading(e.entry.id, e.entry.date, it) } }
            val odd = t.miles != null && Odometer.check(t.miles!!, t.date, readings) is ReadingCheck.GoesBackwards
            val entry = old?.entry ?: Entry(id, vehicleId, EntryType.MOT, t.date, createdAt = System.currentTimeMillis() - added, notes = if (t.number.isBlank()) "" else "Test number ${t.number}")
            save(
                FullEntry(
                    if (entry.odometer != null) entry else entry.copy(odometer = t.miles, odometerSuspect = odd),
                    renewal = RenewalDetail(id, old?.renewal?.expiresOn ?: t.expires, t.passed ?: old?.renewal?.passed),
                    motItems = old?.motItems?.ifEmpty { null } ?: t.findings.map { MotItem(newId(), id, it.kind, it.text) },
                ),
            )
            if (old == null) added++
        }
        return added
    }

    /** The driveway check goes on the timeline, and anything that needs work becomes a job. */
    suspend fun saveDrivewayCheck(entry: Entry, jobs: List<Job>) = write {
        dao.save(entry)
        jobs.forEach { dao.save(it) }
    }

    suspend fun delete(full: FullEntry) {
        write { dao.deleteEntry(full.entry.id) }
        full.attachments.forEach { photos.file(it.fileName).delete() }
    }

    suspend fun delete(vehicle: Vehicle) {
        val files = dao.entries(vehicle.id).first().flatMap { it.attachments }
        write { dao.deleteVehicle(vehicle.id) }
        files.forEach { photos.file(it.fileName).delete() }
    }

    suspend fun save(batch: ModBatch) = write { dao.save(batch) }
    suspend fun deleteBatch(id: String) = write { dao.deleteBatch(id) }
    suspend fun deleteMod(id: String) = write { dao.deleteMod(id) }

    /** A one-off job that is really a mod moves to the planner, where it can have a budget, parts and shared work. */
    suspend fun moveToPlanner(job: Job): String {
        val mod = Mod(newId(), job.vehicleId, name = job.name, tools = job.tools, notes = listOf(job.notes, job.steps).filter { it.isNotBlank() }.joinToString("\n"), createdAt = System.currentTimeMillis())
        write {
            dao.save(mod)
            dao.deleteJob(job.id)
        }
        return mod.id
    }

    /** [before] is the note holding the before photos, when there are any new ones. */
    suspend fun save(mod: Mod, parts: List<ModPart>, before: FullEntry? = null) = write {
        before?.let { save(it) }
        dao.save(mod)
        dao.deleteModParts(mod.id, parts.map { it.id })
        parts.forEach { dao.save(it) }
    }

    /** Everything a finished job changes, all or nothing: the timeline, the parts, the mods and the job's own steps. */
    suspend fun finish(done: FinishForm.Result.Ready) = write {
        done.job?.let { dao.save(it) }
        done.entries.forEach { (e, part) -> save(e, part) }
        done.links.forEach { dao.save(it) }
        done.mods.forEach { dao.save(it) }
    }

    suspend fun deleteJob(id: String) = write { dao.deleteJob(id) }
    suspend fun deleteSpec(id: String) = write { dao.deleteSpec(id) }
    suspend fun deleteCause(id: String) = write { dao.deleteCause(id) }
    suspend fun deleteLink(id: String) = write { dao.deleteLink(id) }

    /** A part's fitted and removed entries mean nothing without it, so they go too. */
    suspend fun deletePart(view: CarView, id: String) {
        val events = view.entries.filter { it.partEvent?.partId == id }
        write {
            events.forEach { dao.deleteEntry(it.entry.id) }
            dao.deletePart(id)
        }
        events.flatMap { it.attachments }.forEach { photos.file(it.fileName).delete() }
    }

    /** Importing the same file again updates the shifts it already knows. [from] skips shifts driven in an earlier car. */
    suspend fun importShifts(vehicleId: String, import: ShiftImport, from: LocalDate?): ShiftImportResult {
        var added = 0
        var updated = 0
        val (mine, others) = import.shifts.partition { from == null || it.date >= from }
        write {
            mine.forEach { s ->
                val known = dao.shiftByExternalId(s.externalId)
                val old = known?.let { dao.entry(it.entryId) }
                val id = known?.entryId ?: newId()
                val now = System.currentTimeMillis()
                dao.save(
                    (old ?: Entry(id, vehicleId, EntryType.SHIFT, s.date, createdAt = now))
                        .copy(date = s.date, odometer = s.odoEnd, updatedAt = now),
                )
                dao.save((known ?: ShiftDetail(id, s.externalId)).copy(employer = s.employer, odometerStart = s.odoStart, milesTenths = s.milesTenths))
                if (known == null) added++ else updated++
            }
        }
        return ShiftImportResult(added, updated, others.size, import.skipped)
    }

    /** Clears out photos and clips added to an entry that was then never saved. Anything recent might still be on a form. */
    suspend fun tidyFiles(now: Long = System.currentTimeMillis(), keep: Set<String> = emptySet()) {
        val used = dao.allAttachments().map { it.fileName }.toSet() + keep
        photos.folder.listFiles().orEmpty().filter { it.name !in used && now - it.lastModified() > 2 * 24 * 60 * 60 * 1000L }.forEach { it.delete() }
    }

    private suspend fun write(block: suspend () -> Unit) {
        db.withTransaction { block() }
        settings.changed()
    }
}
