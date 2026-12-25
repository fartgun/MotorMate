package uk.motormate.app

import android.content.Context
import androidx.room.Room
import androidx.room.testing.MigrationTestHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import uk.motormate.app.data.MotorDatabase

/**
 * Creates the database exactly as each released version did, puts history in it, and opens it with
 * today's code. When the version goes up, this fails until a working migration exists.
 */
@RunWith(AndroidJUnit4::class)
@Config(application = android.app.Application::class)
class MigrationTest {
    @get:Rule val helper = MigrationTestHelper(
        InstrumentationRegistry.getInstrumentation(), MotorDatabase::class.java, emptyList(), FrameworkSQLiteOpenHelperFactory(),
    )
    private val context: Context = ApplicationProvider.getApplicationContext()

    @Test fun `history from version 1 opens in today's version`() = runTest {
        helper.createDatabase("old.db", 1).use {
            it.execSQL(
                "INSERT INTO vehicle (id,name,make,model,engine,fuel,gearbox,registration,vin,archived,archivedReason,createdAt) " +
                    "VALUES ('car','Example','','','','','','','',0,'',1)",
            )
            it.execSQL(
                "INSERT INTO entry (id,vehicleId,type,date,dateApprox,odometer,odometerSuspect,title,costPence,notes,createdAt,updatedAt) " +
                    "VALUES ('e','car','FAULT','2026-01-02',0,60000,0,'',NULL,'kept',1,1)",
            )
            it.execSQL(
                "INSERT INTO entry (id,vehicleId,type,date,dateApprox,odometer,odometerSuspect,title,costPence,notes,createdAt,updatedAt) " +
                    "VALUES ('s','car','SYMPTOM','2026-01-03',0,NULL,0,'Grind',NULL,'',1,1)",
            )
            it.execSQL("INSERT INTO symptom (entryId,system,danger,resolvedOn) VALUES ('s','ENGINE',NULL,NULL)")
            it.execSQL("INSERT INTO fault (entryId,code,`action`,readings) VALUES ('e','P0016','SEEN','')")
        }
        val db = Room.databaseBuilder(context, MotorDatabase::class.java, "old.db").allowMainThreadQueries().build()
        assertEquals("kept", db.dao().allEntries().first { it.id == "e" }.notes)
        assertEquals("s", db.dao().allSymptoms().single().entryId)
        assertEquals("P0016", db.dao().allFaults().single().code)
        db.close()
    }

    @Test fun `history from version 2 opens in today's version`() = runTest {
        helper.createDatabase("two.db", 2).use {
            it.execSQL(
                "INSERT INTO vehicle (id,name,make,model,engine,fuel,gearbox,registration,vin,archived,archivedReason,createdAt,oilRangeMl) " +
                    "VALUES ('car','Example','','','','','','','',0,'',1,1000)",
            )
            it.execSQL(
                "INSERT INTO entry (id,vehicleId,type,date,dateApprox,odometer,odometerSuspect,title,costPence,notes,createdAt,updatedAt) " +
                    "VALUES ('f','car','FUEL','2026-01-02',0,60000,0,'',4000,'kept',1,1)",
            )
        }
        val db = Room.databaseBuilder(context, MotorDatabase::class.java, "two.db").allowMainThreadQueries().build()
        assertEquals(1000, db.dao().allVehicles().single().oilRangeMl)
        assertEquals("kept", db.dao().allEntries().single().notes)
        assertEquals(0, db.dao().allMotItems().size)
        db.close()
    }

    @Test fun `history from versions 3 and 4 opens in today's version`() = runTest {
        listOf(3, 4).forEach { version ->
            helper.createDatabase("v$version.db", version).use {
                it.execSQL(
                    "INSERT INTO vehicle (id,name,make,model,engine,fuel,gearbox,registration,vin,archived,archivedReason,createdAt,valuePence,valueOn) " +
                        "VALUES ('car','Example','','','','','','','',0,'',1,90000,'2026-01-01')",
                )
                it.execSQL(
                    "INSERT INTO entry (id,vehicleId,type,date,dateApprox,odometer,odometerSuspect,title,costPence,notes,createdAt,updatedAt) " +
                        "VALUES ('m','car','MOT','2026-01-02',0,60000,0,'',4000,'kept',1,1)",
                )
                it.execSQL(
                    "INSERT INTO job (id,vehicleId,name,system,workMilePercent,ruleSource,notes,finished,createdAt) VALUES ('j','car','Oil change','OIL',100,'','',0,1)",
                )
                if (version == 4) it.execSQL("INSERT INTO mot_item (id,entryId,kind,text,jobId) VALUES ('i','m','ADVISORY','Tyre worn','j')")
            }
            val db = Room.databaseBuilder(context, MotorDatabase::class.java, "v$version.db").allowMainThreadQueries().build()
            assertEquals(90_000, db.dao().allVehicles().single().valuePence)
            assertEquals("" to "", db.dao().allJobs().single().let { it.tools to it.steps })
            assertEquals(if (version == 4) 1 else 0, db.dao().allMotItems().size)
            assertEquals(0, db.dao().allMods().size)
            db.close()
        }
    }
}
