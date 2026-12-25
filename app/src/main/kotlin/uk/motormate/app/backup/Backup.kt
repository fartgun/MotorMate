package uk.motormate.app.backup

import android.content.Context
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import androidx.room.withTransaction
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import uk.motormate.app.data.Attachment
import uk.motormate.app.data.Cause
import uk.motormate.app.data.CodeNote
import uk.motormate.app.data.Entry
import uk.motormate.app.data.FaultDetail
import uk.motormate.app.data.FuelDetail
import uk.motormate.app.data.Job
import uk.motormate.app.data.Link
import uk.motormate.app.data.Mod
import uk.motormate.app.data.ModBatch
import uk.motormate.app.data.ModPart
import uk.motormate.app.data.MotItem
import uk.motormate.app.data.MotorDatabase
import uk.motormate.app.data.OilDetail
import uk.motormate.app.data.Part
import uk.motormate.app.data.PartEvent
import uk.motormate.app.data.Photos
import uk.motormate.app.data.RenewalDetail
import uk.motormate.app.data.ServiceDetail
import uk.motormate.app.data.SettingsStore
import uk.motormate.app.data.ShiftDetail
import uk.motormate.app.data.Spec
import uk.motormate.app.data.SymptomDetail
import uk.motormate.app.data.Vehicle
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.time.Instant
import java.time.LocalDate
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import javax.inject.Inject
import javax.inject.Singleton

/** The whole database as JSON. New fields need defaults, so that old exports keep loading. */
@Serializable
data class Snapshot(
    val app: String = "",
    val version: Int = 0,
    val exportedAt: String = "",
    val vehicles: List<Vehicle> = emptyList(),
    val jobs: List<Job> = emptyList(),
    val parts: List<Part> = emptyList(),
    val entries: List<Entry> = emptyList(),
    val faults: List<FaultDetail> = emptyList(),
    val oil: List<OilDetail> = emptyList(),
    val fuel: List<FuelDetail> = emptyList(),
    val services: List<ServiceDetail> = emptyList(),
    val symptoms: List<SymptomDetail> = emptyList(),
    val renewals: List<RenewalDetail> = emptyList(),
    val shifts: List<ShiftDetail> = emptyList(),
    val partEvents: List<PartEvent> = emptyList(),
    val specs: List<Spec> = emptyList(),
    val links: List<Link> = emptyList(),
    val attachments: List<Attachment> = emptyList(),
    val codeNotes: List<CodeNote> = emptyList(),
    val causes: List<Cause> = emptyList(),
    val motItems: List<MotItem> = emptyList(),
    val batches: List<ModBatch> = emptyList(),
    val mods: List<Mod> = emptyList(),
    val modParts: List<ModPart> = emptyList(),
) {
    companion object {
        const val APP = "MotorMate"
        /** Raised with every new table or column, so that an older app refuses the file instead of quietly dropping things. */
        const val VERSION = 5
    }
}

/** A file that has been read and checked but not yet applied. */
class Loaded(val snapshot: Snapshot, internal val photoFolder: File) {
    val missingPhotos = snapshot.attachments.count { !File(photoFolder, it.fileName).exists() }
}

class BadBackup(message: String) : Exception(message)

@Singleton
class Backup @Inject constructor(
    @ApplicationContext private val context: Context,
    private val db: MotorDatabase,
    private val photos: Photos,
    private val settings: SettingsStore,
) {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true; prettyPrint = true }
    private val lock = Mutex()
    private val localFolder get() = File(context.filesDir, "backups").apply { mkdirs() }

    suspend fun export(out: OutputStream) = withContext(Dispatchers.IO) {
        val snapshot = snapshot()
        ZipOutputStream(out.buffered()).use { zip ->
            zip.putNextEntry(ZipEntry(DATA))
            zip.write(json.encodeToString(Snapshot.serializer(), snapshot).encodeToByteArray())
            zip.closeEntry()
            snapshot.attachments.map { it.fileName }.distinct().forEach { name ->
                val file = photos.file(name)
                if (file.exists()) {
                    zip.putNextEntry(ZipEntry("$PHOTOS$name"))
                    file.inputStream().use { it.copyTo(zip) }
                    zip.closeEntry()
                }
            }
        }
    }

    /** Reads an export, or a bare JSON file such as the seed file, without changing anything. */
    suspend fun load(input: InputStream): Loaded = withContext(Dispatchers.IO) {
        val folder = File(context.cacheDir, "import").apply { deleteRecursively(); mkdirs() }
        val buffered = input.buffered().apply { mark(4) }
        val isZip = buffered.read() == 'P'.code && buffered.read() == 'K'.code
        buffered.reset()
        var data: String? = null
        try {
            if (isZip) {
                ZipInputStream(buffered).use { zip ->
                    generateSequence { zip.nextEntry }.forEach { e ->
                        when {
                            e.name == DATA -> data = zip.readBytes().decodeToString()
                            // Only plain file names are accepted, so a doctored zip can't write outside the folder.
                            e.name.startsWith(PHOTOS) && SAFE_NAME.matches(e.name.removePrefix(PHOTOS)) ->
                                File(folder, e.name.removePrefix(PHOTOS)).outputStream().use { zip.copyTo(it) }
                        }
                    }
                }
            } else {
                data = buffered.readBytes().decodeToString()
            }
        } catch (e: java.io.IOException) {
            throw BadBackup("The file is damaged or incomplete, so nothing was changed.")
        }
        val snapshot = try {
            json.decodeFromString(Snapshot.serializer(), data ?: throw BadBackup("That isn't a MotorMate export."))
        } catch (_: IllegalArgumentException) {
            throw BadBackup("That isn't a MotorMate export, or it's damaged. Nothing was changed.")
        } catch (_: java.time.DateTimeException) {
            throw BadBackup("The file has a date MotorMate can't read. Nothing was changed.")
        }
        if (snapshot.app != Snapshot.APP) throw BadBackup("That isn't a MotorMate export.")
        if (snapshot.version > Snapshot.VERSION) throw BadBackup("That export came from a newer MotorMate. Update the app first.")
        if (snapshot.attachments.any { !SAFE_NAME.matches(it.fileName) }) throw BadBackup("The file is damaged, so nothing was changed.")
        Loaded(snapshot, folder)
    }

    /**
     * Applies a loaded file. [replace] swaps everything for the file's contents, after keeping a copy
     * of what was there. Otherwise the file is added, and entries with the same id are updated.
     */
    suspend fun apply(loaded: Loaded, replace: Boolean) = withContext(Dispatchers.IO) {
        lock.withLock {
            if (replace && db.dao().allVehicles().isNotEmpty()) keepLocalCopy("before-restore-${System.currentTimeMillis()}")
            val s = loaded.snapshot
            // Photos first: a stray photo is harmless, an entry pointing at a missing one isn't.
            s.attachments.forEach { a ->
                val from = File(loaded.photoFolder, a.fileName)
                if (from.exists()) from.copyTo(photos.file(a.fileName), overwrite = true)
            }
            try {
                db.withTransaction {
                    val dao = db.dao()
                    if (replace) {
                        dao.deleteAllVehicles()
                        dao.deleteCodeNotes()
                    }
                    // Shifts already imported under another id would clash, so the ones already here win.
                    val clash = s.shifts.filter { x -> x.externalId != null && dao.shiftByExternalId(x.externalId)?.let { it.entryId != x.entryId } == true }
                        .map { it.entryId }.toSet()
                    dao.save(*s.vehicles.toTypedArray())
                    dao.save(*s.jobs.toTypedArray())
                    dao.save(*s.parts.toTypedArray())
                    dao.save(*s.entries.filter { it.id !in clash }.toTypedArray())
                    dao.save(*s.faults.toTypedArray())
                    dao.save(*s.oil.toTypedArray())
                    dao.save(*s.fuel.toTypedArray())
                    dao.save(*s.services.toTypedArray())
                    dao.save(*s.symptoms.toTypedArray())
                    dao.save(*s.renewals.toTypedArray())
                    dao.save(*s.shifts.filter { it.entryId !in clash }.toTypedArray())
                    dao.save(*s.partEvents.toTypedArray())
                    dao.save(*s.specs.toTypedArray())
                    dao.save(*s.links.filter { it.fromId !in clash && it.toId !in clash }.toTypedArray())
                    dao.save(*s.attachments.filter { it.entryId !in clash }.toTypedArray())
                    dao.save(*s.codeNotes.toTypedArray())
                    dao.save(*s.causes.map { if (it.evidenceEntryId in clash) it.copy(evidenceEntryId = null) else it }.toTypedArray())
                    dao.save(*s.motItems.toTypedArray())
                    dao.save(*s.batches.toTypedArray())
                    dao.save(*s.mods.toTypedArray())
                    dao.save(*s.modParts.toTypedArray())
                }
            } catch (_: android.database.sqlite.SQLiteException) {
                throw BadBackup("The file doesn't fit together properly, so nothing was changed.")
            }
            settings.changed()
        }
    }

    /**
     * The automatic backup. Always keeps recent copies inside the app, which guards against mistakes,
     * and writes to the chosen folder, which guards against uninstalling. Does nothing if nothing changed.
     */
    suspend fun runAutomatic(force: Boolean = false): String? = withContext(Dispatchers.IO) {
        lock.withLock {
            val s = settings.current()
            if (!force && s.lastChangeAt <= s.lastBackupAt) return@withLock null
            if (db.dao().allVehicles().isEmpty()) return@withLock null
            val startedAt = System.currentTimeMillis()
            val problem = try {
                val local = keepLocalCopy("auto-${LocalDate.now()}")
                s.backupFolder?.let { copyToFolder(Uri.parse(it), local) }
                null
            } catch (e: BadBackup) {
                e.message
            } catch (_: java.io.IOException) {
                "The backup couldn't be written. The phone may be out of space."
            } catch (_: SecurityException) {
                "MotorMate no longer has access to the backup folder. Choose it again."
            }
            settings.backedUp(startedAt, problem)
            problem
        }
    }

    /** Newest first. */
    fun localCopies(): List<File> = localFolder.listFiles { f -> f.name.endsWith(SUFFIX) }.orEmpty().sortedByDescending { it.lastModified() }

    private suspend fun keepLocalCopy(name: String): File {
        val temp = File(localFolder, "$name.tmp")
        temp.outputStream().use { export(it) }
        val file = File(localFolder, "$name$SUFFIX")
        if (!temp.renameTo(file)) throw java.io.IOException("rename")
        localCopies().drop(KEEP_LOCAL).forEach { it.delete() }
        return file
    }

    private fun copyToFolder(uri: Uri, source: File) {
        val lost = "The backup folder can't be opened. Choose it again."
        val folder = DocumentFile.fromTreeUri(context, uri)?.takeIf { it.canWrite() } ?: throw BadBackup(lost)
        val name = "motormate-${LocalDate.now()}$SUFFIX"
        val previous = folder.findFile(name)
        // Written beside today's earlier copy, which only goes once the new one is complete.
        val target = folder.createFile("application/zip", name) ?: throw BadBackup(lost)
        context.contentResolver.openOutputStream(target.uri)?.use { out -> source.inputStream().use { it.copyTo(out) } } ?: throw BadBackup(lost)
        if (target.length() != source.length()) {
            target.delete()
            throw BadBackup("The backup was cut short. The phone may be out of space.")
        }
        previous?.delete()
        folder.listFiles().filter { it.name?.startsWith("motormate-") == true && it.name?.endsWith(".zip") == true }
            .sortedByDescending { it.lastModified() }.drop(KEEP_IN_FOLDER).forEach { it.delete() }
    }

    private suspend fun snapshot(): Snapshot = db.withTransaction {
        val d = db.dao()
        Snapshot(
            Snapshot.APP, Snapshot.VERSION, Instant.now().toString(),
            d.allVehicles(), d.allJobs(), d.allParts(), d.allEntries(), d.allFaults(), d.allOil(), d.allFuel(), d.allServices(),
            d.allSymptoms(), d.allRenewals(), d.allShifts(), d.allPartEvents(), d.allSpecs(), d.allLinks(), d.allAttachments(), d.allCodeNotes(), d.allCauses(), d.allMotItems(),
            d.allBatches(), d.allMods(), d.allModParts(),
        )
    }

    companion object {
        const val SUFFIX = ".motormate.zip"
        private const val DATA = "data.json"
        private const val PHOTOS = "photos/"
        private const val KEEP_LOCAL = 5
        private const val KEEP_IN_FOLDER = 14
        private val SAFE_NAME = Regex("[A-Za-z0-9_-]+\\.[A-Za-z0-9]{1,5}")
    }
}
