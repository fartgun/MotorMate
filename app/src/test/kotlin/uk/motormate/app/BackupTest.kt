package uk.motormate.app

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import uk.motormate.app.backup.Backup
import uk.motormate.app.backup.BadBackup
import uk.motormate.app.data.Attachment
import uk.motormate.app.data.Garage
import uk.motormate.app.data.Link
import uk.motormate.app.data.Mod
import uk.motormate.app.data.ModBatch
import uk.motormate.app.data.ModPart
import uk.motormate.app.data.MotItem
import uk.motormate.core.MotKind
import uk.motormate.app.data.MotorDatabase
import uk.motormate.app.data.Photos
import uk.motormate.app.data.SettingsStore
import uk.motormate.app.data.Vehicle
import uk.motormate.core.ImportedShift
import uk.motormate.core.ShiftImport
import java.io.ByteArrayOutputStream
import java.io.File
import java.time.LocalDate
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

@RunWith(AndroidJUnit4::class)
@Config(application = android.app.Application::class)
class BackupTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val db = Room.inMemoryDatabaseBuilder(context, MotorDatabase::class.java).allowMainThreadQueries().build()
    private val photos = Photos(context)
    private val settings = SettingsStore(context)
    private val garage = Garage(db, settings, photos)
    private val backup = Backup(context, db, photos, settings)
    private val picture = byteArrayOf(1, 2, 3, 4)

    @Before fun fill() = runTest {
        photos.file("receipt.jpg").writeBytes(picture)
        garage.save(Example.car)
        garage.save(Example.job)
        garage.save(Example.pads)
        Example.entries.forEach { garage.save(it) }
        garage.save(garage.viewOf(Example.car).entry("oil")!!.copy(attachments = listOf(Attachment("a", "oil", "receipt.jpg", "image/jpeg"))))
        garage.save(ModBatch("b", "car", "Front end", 10_000))
        garage.save(Mod("m", "car", "b", "Example bumper", entryId = "oil"), listOf(ModPart("mp", "m", "Bumper", pricePence = 100)))
        garage.save(garage.viewOf(Example.car).entry("mot")!!.copy(motItems = listOf(MotItem("mi", "mot", MotKind.ADVISORY, "Tyre worn"))))
        garage.save(Link("l", "noise", "pads", "Started after this"))
    }

    @After fun close() = db.close()

    private suspend fun export() = ByteArrayOutputStream().also { backup.export(it) }.toByteArray()
    private suspend fun load(bytes: ByteArray) = backup.load(bytes.inputStream())
    private suspend fun counts() = with(db.dao()) {
        listOf(allVehicles(), allEntries(), allFaults(), allOil(), allServices(), allSymptoms(), allRenewals(), allShifts(), allParts(), allPartEvents(), allJobs(), allLinks(), allAttachments(), allMotItems(), allBatches(), allMods(), allModParts()).map { it.size }
    }

    @Test fun `export then restore brings everything back, photos included`() = runTest {
        val file = export()
        val before = garage.viewOf(Example.car).data
        db.dao().deleteAllVehicles()
        photos.file("receipt.jpg").delete()
        backup.apply(load(file), replace = true)
        val after = garage.viewOf(Example.car).data
        assertEquals(before.copy(entries = after.entries), after)
        assertEquals(before.entries.toSet(), after.entries.toSet())
        assertArrayEquals(picture, photos.file("receipt.jpg").readBytes())
    }

    @Test fun `replacing keeps a copy of what was there`() = runTest {
        val file = export()
        garage.save(Vehicle("second", "Second car"))
        backup.apply(load(file), replace = true)
        assertEquals(listOf("car"), db.dao().allVehicles().map { it.id })
        val copy = backup.localCopies().first { it.name.startsWith("before-restore") }
        assertEquals(setOf("car", "second"), load(copy.readBytes()).snapshot.vehicles.map { it.id }.toSet())
    }

    @Test fun `adding the same file twice changes nothing`() = runTest {
        val file = export()
        val before = counts()
        backup.apply(load(file), replace = false)
        assertEquals(before, counts())
    }

    @Test fun `bad files are refused and nothing is lost`() = runTest {
        val before = counts()
        val good = export()
        val broken = listOf(
            "hello".encodeToByteArray(), "{}".encodeToByteArray(), good.copyOf(good.size / 3),
            """{"app":"MotorMate","version":99}""".encodeToByteArray(),
            """{"app":"MotorMate","version":1,"entries":[{"id":"x","vehicleId":"car","type":"NOTE","date":"nope"}]}""".encodeToByteArray(),
        )
        broken.forEach {
            try {
                load(it)
                fail("Should have been refused")
            } catch (_: BadBackup) {
            }
        }
        // Reads fine, but points at a car that doesn't exist. The restore must roll back as a whole.
        val orphan = load("""{"app":"MotorMate","version":1,"entries":[{"id":"x","vehicleId":"ghost","type":"NOTE","date":"2026-01-01"}]}""".encodeToByteArray())
        try {
            backup.apply(orphan, replace = true)
            fail("Should have been refused")
        } catch (_: BadBackup) {
        }
        assertEquals(before, counts())
    }

    @Test fun `a doctored zip can't write outside its folder`() = runTest {
        val bytes = ByteArrayOutputStream().also { out ->
            ZipOutputStream(out).use { zip ->
                zip.putNextEntry(ZipEntry("data.json")); zip.write("""{"app":"MotorMate","version":1}""".encodeToByteArray()); zip.closeEntry()
                zip.putNextEntry(ZipEntry("photos/../../evil.jpg")); zip.write(picture); zip.closeEntry()
            }
        }.toByteArray()
        load(bytes)
        assertFalse(File(context.cacheDir, "evil.jpg").exists())
        assertFalse(File(context.cacheDir.parentFile, "evil.jpg").exists())
    }

    @Test fun `the automatic backup runs after a change and not otherwise`() = runTest {
        assertEquals(null, backup.runAutomatic())
        val made = backup.localCopies().single { it.name.startsWith("auto-") }
        assertEquals(Example.entries.size, load(made.readBytes()).snapshot.entries.size)
        val at = settings.current().lastBackupAt
        assertTrue(at > 0)
        backup.runAutomatic()
        assertEquals(at, settings.current().lastBackupAt)
    }

    @Test fun `importing shifts twice updates them, and skips an earlier car's`() = runTest {
        fun shift(id: String, date: String, miles: Int) = ImportedShift("workmate:$id", "Pizza place", LocalDate.parse(date), null, null, miles * 10)
        val from = LocalDate.parse("2026-01-05")
        val r1 = garage.importShifts("car", ShiftImport(listOf(shift("1", "2026-06-20", 15), shift("2", "2026-06-21", 9), shift("0", "2025-12-01", 3)), 0), from)
        assertEquals(listOf(1, 1, 1), listOf(r1.added, r1.updated, r1.outsideOwnership))
        val shifts = garage.viewOf(Example.car).entries.mapNotNull { it.shift }
        assertEquals(listOf(90, 150), shifts.map { it.milesTenths }.sorted())
        assertEquals("drops saved by 0.1.0 survive a new import", 14, shifts.first { it.externalId == "workmate:1" }.drops)
    }

    @Test fun `finishing a one-off job takes it off the list`() = runTest {
        garage.save(Example.job.copy(id = "once", name = "Fit mats", everyMiles = null, everyMonths = null))
        val done = Example.entries.first { it.entry.id == "oil" }
        garage.save(done.copy(entry = done.entry.copy(id = "m"), service = done.service!!.copy(entryId = "m", jobId = "once")))
        val left = garage.viewOf(Example.car).jobs.map { it.jobId }
        assertTrue("oilJob" in left && "once" !in left)
    }

    @Test fun `a planned job can move to the build planner`() = runTest {
        garage.save(Example.job.copy(id = "mod", name = "Head unit", everyMiles = null, everyMonths = null, tools = "Trim tool", notes = "Double DIN"))
        garage.moveToPlanner(garage.viewOf(Example.car).job("mod")!!)
        val v = garage.viewOf(Example.car)
        assertEquals(null, v.job("mod"))
        val m = v.data.mods.single { it.name == "Head unit" }
        assertEquals("Trim tool" to "Double DIN", m.tools to m.notes)
    }

    @Test fun `deleting a job keeps the work already logged`() = runTest {
        garage.deleteJob("oilJob")
        assertEquals(null, garage.viewOf(Example.car).entry("oil")!!.service!!.jobId)
    }

    @Test fun `the example seed file loads`() = runTest {
        val s = load(File("../seed/seed.example.json").readBytes())
        backup.apply(s, replace = true)
        assertEquals(1, garage.vehicles.first().size)
    }
}
