package uk.motormate.app

import android.Manifest
import android.app.Application
import android.app.NotificationManager
import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.work.ListenableWorker
import androidx.work.WorkerFactory
import androidx.work.WorkerParameters
import androidx.work.testing.TestListenableWorkerBuilder
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import uk.motormate.app.backup.Backup
import uk.motormate.app.data.FullEntry
import uk.motormate.app.data.Garage
import uk.motormate.app.data.MotorDatabase
import uk.motormate.app.data.Photos
import uk.motormate.app.data.RenewalDetail
import uk.motormate.app.data.SettingsStore
import uk.motormate.app.work.DailyWorker
import uk.motormate.core.EntryType
import java.time.LocalDate

/** Runs the real daily check: does it back up, and does it notify once and only once? */
@RunWith(AndroidJUnit4::class)
@Config(application = Application::class)
class DailyWorkerTest {
    private val context: Application = ApplicationProvider.getApplicationContext()
    private val db = Room.inMemoryDatabaseBuilder(context, MotorDatabase::class.java).allowMainThreadQueries().build()
    private val photos = Photos(context)
    private val settings = SettingsStore(context)
    private val garage = Garage(db, settings, photos)
    private val backup = Backup(context, db, photos, settings)
    private val manager = context.getSystemService(NotificationManager::class.java)

    @After fun close() = db.close()

    private suspend fun run() {
        val factory = object : WorkerFactory() {
            override fun createWorker(appContext: Context, workerClassName: String, workerParameters: WorkerParameters) =
                DailyWorker(appContext, workerParameters, garage, db, settings, backup, uk.motormate.app.data.SessionStore(context))
        }
        val result = TestListenableWorkerBuilder<DailyWorker>(context).setWorkerFactory(factory).build().doWork()
        assertEquals(ListenableWorker.Result.success(), result)
    }

    private suspend fun carWithMotDueIn(days: Long) {
        DailyWorker.createChannel(context)
        garage.save(Example.car)
        val today = LocalDate.now()
        garage.save(
            FullEntry(
                Example.entry("mot", EntryType.MOT, today.minusDays(300).toString()),
                renewal = RenewalDetail("mot", today.plusDays(days), true),
            ),
        )
    }

    @Test fun `backs up and reminds once`() = runTest {
        shadowOf(context).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        carWithMotDueIn(10)
        run()
        assertEquals(1, shadowOf(manager).size())
        assertEquals(1, backup.localCopies().size)
        manager.cancelAll()
        run()
        assertEquals(0, shadowOf(manager).size())
    }

    @Test fun `a reminder isn't used up while notifications are off`() = runTest {
        carWithMotDueIn(10)
        run()
        assertTrue(db.dao().sentReminders().isEmpty())
        shadowOf(context).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        run()
        assertEquals(1, shadowOf(manager).size())
    }
}
