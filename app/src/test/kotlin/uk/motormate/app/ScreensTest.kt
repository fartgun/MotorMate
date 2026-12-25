package uk.motormate.app

import android.content.Context
import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import uk.motormate.app.backup.Backup
import uk.motormate.app.data.Garage
import uk.motormate.app.data.MotorDatabase
import uk.motormate.app.data.Photos
import uk.motormate.app.data.SettingsStore
import uk.motormate.app.data.ThemeChoice
import uk.motormate.app.ui.AppRoot
import uk.motormate.app.ui.AppViewModel
import uk.motormate.app.ui.MotorTheme
import uk.motormate.core.FaultAction
import java.io.File

/**
 * Walks through the real screens on a phone-sized display with a real (in-memory) database.
 * Pictures land in app/build/screens for a person to look at.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = android.app.Application::class, qualifiers = "w412dp-h915dp-xhdpi")
class ScreensTest {
    @get:Rule val ui = createAndroidComposeRule<ComponentActivity>()
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val db = Room.inMemoryDatabaseBuilder(context, MotorDatabase::class.java).allowMainThreadQueries().build()
    private val photos = Photos(context)
    private val settings = SettingsStore(context)
    private val garage = Garage(db, settings, photos)
    private val backup = Backup(context, db, photos, settings)
    private val model by lazy { AppViewModel(context, garage, photos, settings, backup, uk.motormate.app.data.SessionStore(context)) }

    private fun start(theme: ThemeChoice = ThemeChoice.DARK) {
        ui.setContent {
            val state by model.state.collectAsStateWithLifecycle()
            MotorTheme(theme) { AppRoot(model, state, null) {} }
        }
        waitFor("MotorMate", "Example hatchback", "Yaris")
    }

    private fun waitFor(vararg any: String) = ui.waitUntil(10_000) {
        any.any { ui.onAllNodesWithText(it, substring = true).fetchSemanticsNodes().isNotEmpty() }
    }
    private fun shot(name: String) {
        ui.waitForIdle()
        ui.onRoot().captureRoboImage(File("build/screens/$name.png"))
    }
    private fun example() = runBlocking {
        garage.save(Example.car); garage.save(Example.job); garage.save(Example.pads)
        // Dates move with the clock so the pictures and the "days left" wording stay sensible.
        val shift = java.time.temporal.ChronoUnit.DAYS.between(Example.today, java.time.LocalDate.now())
        Example.entries.forEach { e ->
            garage.save(e.copy(entry = e.entry.copy(date = e.entry.date.plusDays(shift)), renewal = e.renewal?.copy(expiresOn = e.renewal.expiresOn!!.plusDays(shift))))
        }
        garage.save(Example.cause)
    }

    @Test fun `log a returning code in a few taps and see what it joins up with`() {
        example()
        start()
        shot("garage")
        ui.onNodeWithText("Code").performClick()
        waitFor("Fault code")
        ui.onNodeWithText("P0016").performClick()
        ui.onNodeWithText("Cleared").performClick()
        shot("fault-cleared")
        ui.onNodeWithText("Save").performClick()
        waitFor("Joined to")
        shot("fault-saved")
        val saved = runBlocking { db.dao().allFaults() }
        assertEquals(2, saved.count { it.action == FaultAction.CLEARED })
        ui.onNodeWithText("Seen about", substring = true).assertExists()
    }

    @Test fun `an odometer slip is questioned before it is saved`() {
        example()
        start()
        ui.onNodeWithText("Odometer").performClick()
        waitFor("Should be about")
        ui.onNode(hasSetTextAction() and hasText("Odometer")).performTextInput("6490")
        ui.onNodeWithText("Save").performClick()
        ui.onNodeWithText("Save it anyway").performScrollTo()
        shot("odometer-question")
        assertTrue(runBlocking { db.dao().allEntries() }.none { it.odometer == 6490 })
        ui.onNodeWithText("Save it anyway").performClick()
        waitFor("What's next")
        assertTrue(runBlocking { db.dao().allEntries() }.single { it.odometer == 6490 }.odometerSuspect)
    }

    @Test fun `every main screen draws`() {
        example()
        start()
        ui.onNodeWithText("Timeline").performClick()
        waitFor("Everything")
        shot("timeline")
        ui.onNodeWithText("Workshop").performClick()
        waitFor("Add a job")
        shot("jobs")
        ui.onNodeWithText("Oil and filter change").performClick()
        waitFor("I've done this")
        shot("job")
        ui.onNodeWithContentDescription("Back").performClick()
        ui.onNodeWithText("Parts").performClick()
        ui.onNodeWithText("Front brake pads").performClick()
        waitFor("Take it off")
        shot("part")
        ui.onNodeWithContentDescription("Back").performClick()
        ui.onNodeWithText("More").performClick()
        waitFor("Backup")
        shot("more")
    }

    @Test fun `the dipstick draws and a code entry form opens in the light theme`() {
        example()
        start(ThemeChoice.LIGHT)
        shot("garage-light")
        ui.onAllNodesWithText("Oil").let { all -> all[all.fetchSemanticsNodes().lastIndex].performClick() }
        waitFor("Drag to where")
        shot("oil-light")
    }

    @Test fun `welcome screen, then a car typed in by hand`() {
        start()
        shot("welcome")
        ui.onNodeWithText("Add a car").performClick()
        ui.onNode(hasSetTextAction() and hasText("Name")).performTextInput("My car")
        ui.onNodeWithText("Save").performScrollTo().performClick()
        waitFor("Log the mileage")
        shot("empty-garage")
        assertEquals("My car", runBlocking { db.dao().allVehicles() }.single().name)
    }

    @Test fun `a case file shows the gaps and lets a cause be ruled out with evidence`() {
        example()
        start()
        ui.onNodeWithText("Look into P0016").performScrollTo().performClick()
        waitFor("How far it gets")
        shot("case")
        ui.onNodeWithText("Every time").performScrollTo()
        shot("case-lower")
        ui.onNodeWithText("Timing chain", substring = true).performScrollTo().performClick()
        waitFor("What did you find?")
        ui.onNodeWithText("Ruled out").performClick()
        ui.onNodeWithText("Save").performScrollTo().performClick()
        waitFor("Say how you know")
        ui.onNode(hasSetTextAction() and hasText("Evidence")).performTextInput("Marks line up")
        shot("cause")
        ui.onNodeWithText("Save").performScrollTo().performClick()
        waitFor("How far it gets")
        assertEquals("Marks line up", runBlocking { db.dao().allCauses() }.single { it.name.startsWith("Timing chain") }.evidence)
    }

    @Test fun `the oil tracker, faults shelf and symptom history draw`() {
        example()
        start()
        ui.onNodeWithText("Workshop").performClick()
        ui.onNodeWithText("Faults").performClick()
        waitFor("Symptoms")
        shot("faults")
        ui.onNodeWithText("Rattle over bumps").performScrollTo().performClick()
        waitFor("I noticed it again")
        shot("symptom-history")
        ui.onNodeWithText("I noticed it again").performScrollTo().performClick()
        waitFor("Record sound")
        shot("symptom-again")
        ui.onNodeWithText("Save").performClick()
        waitFor("Compare all 3 times")
        ui.onNodeWithContentDescription("Back").performClick()
        ui.onNodeWithContentDescription("Back").performClick()
        ui.onNodeWithText("Oil").performClick()
        ui.onNodeWithText("Open the oil tracker").performClick()
        waitFor("Level over the miles")
        shot("oil-tracker")
    }

    @Test fun `the money screen shows where it goes and saves what the car is worth`() {
        example()
        val shift = java.time.temporal.ChronoUnit.DAYS.between(Example.today, java.time.LocalDate.now())
        runBlocking { Example.fills.forEach { garage.save(it.copy(entry = it.entry.copy(date = it.entry.date.plusDays(shift)))) } }
        start()
        shot("garage-costs")
        ui.onNodeWithText("See where it goes").performScrollTo().performClick()
        waitFor("Insurance, tax and MOT", "What you paid")
        shot("money")
        ui.onNodeWithText("Log a fill-up").performScrollTo()
        shot("money-fuel")
        ui.onNode(hasSetTextAction() and hasText("Worth now")).performScrollTo().performTextInput("1200")
        ui.onNodeWithText("Save this value").performScrollTo().performClick()
        waitFor("You put it at")
        shot("money-worth")
        assertEquals(120_000, runBlocking { db.dao().allVehicles() }.single().valuePence)
    }

    @Test fun `a fill-up form offers to read the pump`() {
        example()
        start()
        ui.onNodeWithText("Fuel").performClick()
        waitFor("Photograph pump or receipt")
        shot("fill-up")
    }

    private val motPage = """
        Date tested
        12 March 2025
        FAIL
        Mileage
        50,100 miles
        Repair immediately (major defects):
        Offside Headlamp not working on dipped beam (4.1.1 (a) (ii))
        Monitor and repair if necessary (advisories):
        Nearside Front Tyre worn close to legal limit (5.2.3 (e))
        Date tested
        12 March 2025
        PASS
        Mileage
        50,101 miles
        Expiry date
        11 March 2026
        Monitor and repair if necessary (advisories):
        Nearside Front Tyre worn close to legal limit (5.2.3 (e))
        Offside Rear Brake pipe corroded (1.1.11 (c))
        Date tested
        10 March 2024
        PASS
        Mileage
        41,000 miles
        Expiry date
        11 March 2025
        Monitor and repair if necessary (advisories):
        Nearside Front Tyre worn close to legal limit (5.2.3 (e))
        Exhaust has a minor leak of exhaust gases (6.1.2 (a))
    """.trimIndent()

    @Test fun `pasted MOT results become jobs once, and repeats are pointed out`() {
        example()
        // The example's own MOT would be the latest test, and has nothing against it.
        runBlocking { db.dao().deleteEntry("mot") }
        start()
        ui.onNodeWithText("Workshop").performClick()
        ui.onNodeWithText("MOT").performClick()
        ui.onNodeWithText("Add results from GOV.UK").performScrollTo().performClick()
        ui.onNode(hasSetTextAction() and hasText("Paste here")).performTextInput(motPage)
        waitFor("Found 3 tests")
        shot("mot-paste")
        ui.onNodeWithText("Add to the timeline").performScrollTo().performClick()
        waitFor("From the last MOT")
        shot("mot")
        ui.onNodeWithText("Every test").performScrollTo()
        shot("mot-lower")
        val jobs = runBlocking { db.dao().allJobs() }.filter { it.ruleSource.startsWith("MOT") }
        assertEquals(setOf("Nearside Front Tyre worn close to legal limit (5.2.3 (e))", "Offside Rear Brake pipe corroded (1.1.11 (c))"), jobs.map { it.name }.toSet())
        runBlocking { garage.importMots("car", uk.motormate.core.MotText.read(motPage)) }
        assertEquals(3, runBlocking { db.dao().allEntries() }.count { it.type == uk.motormate.core.EntryType.MOT })
        assertEquals(jobs.size, runBlocking { db.dao().allJobs() }.count { it.ruleSource.startsWith("MOT") })

        ui.onNodeWithText("Pre-MOT check").performScrollTo().performClick()
        waitFor("What this car has had before")
        ui.onAllNodesWithText("Looks fine").onFirst().performClick()
        shot("driveway")
        ui.onNodeWithText("Wipers").performScrollTo()
        val bad = ui.onAllNodesWithText("Needs work")
        bad[bad.fetchSemanticsNodes().lastIndex].performScrollTo().performClick()
        ui.onNodeWithText("Finish").performScrollTo().performClick()
        waitFor("From the last MOT")
        assertTrue(runBlocking { db.dao().allEntries() }.any { it.title == "Pre-MOT check, 1 to sort" })
        assertEquals(1, runBlocking { db.dao().allJobs() }.count { it.ruleSource.startsWith("Pre-MOT") })
    }

    @Test fun `the cheapest fuel counts the drive`() {
        example()
        val csv = File(context.cacheDir, "prices.csv")
        csv.writeText(
            "latest_update_timestamp,forecourts.trading_name,forecourts.brand_name,forecourts.location.postcode,forecourts.location.latitude,forecourts.location.longitude,forecourts.fuel_price.E10\n" +
                listOf("EXAMPLE CORNER,A,AB1 2CD,52.0,-1.0,139.9", "EXAMPLE SUPERSTORE,B,AB1 2ZZ,52.02,-1.0,131.9", "EXAMPLE FAR,C,AB1 9ZZ,52.1,-1.0,131.8").joinToString("\n") { "${java.time.LocalDate.now()},$it" },
        )
        start()
        ui.onNodeWithText("See where it goes").performScrollTo().performClick()
        ui.onNodeWithText("Find cheaper fuel nearby").performScrollTo().performClick()
        waitFor("The government publishes")
        shot("prices-none")
        model.readPrices(android.net.Uri.fromFile(csv))
        waitFor("Near this postcode")
        ui.onNode(hasSetTextAction() and hasText("Near this postcode")).performTextInput("ab12cd")
        waitFor("That saves")
        shot("prices")
        ui.onAllNodesWithText("Example Superstore").onFirst().assertExists()
    }

    @Test fun `job mode walks through a job and writes it all down`() {
        example()
        runBlocking { garage.save(Example.job.copy(tools = "17 mm socket", steps = "Drain the oil\nChange the filter\nFill it up")) }
        start()
        ui.onNodeWithText("Workshop").performClick()
        ui.onNodeWithText("Oil and filter change").performClick()
        shot("job-steps")
        ui.onNodeWithText("Start job mode").performScrollTo().performClick()
        waitFor("Step 1 of 3")
        ui.onNode(hasSetTextAction() and hasText("Notes, such as", substring = true)).performTextInput("Washer on the tray")
        ui.onNodeWithText("Done").performClick()
        waitFor("Step 2 of 3")
        shot("job-mode")
        ui.onNodeWithText("Done").performClick()
        waitFor("Step 3 of 3")
        ui.onNodeWithContentDescription("Back").performClick()
        ui.onNodeWithContentDescription("Back").performClick()
        ui.onNodeWithText("Garage").performClick()
        ui.onNodeWithText("Carry on: Oil and filter change").performClick()
        waitFor("Step 3 of 3")
        ui.onNodeWithText("Done").performClick()
        waitFor("Every step is ticked.")
        ui.onNodeWithText("Finish the job").performScrollTo().performClick()
        waitFor("Finish: Oil")
        ui.onNode(hasSetTextAction() and hasText("Odometer")).performTextInput("65000")
        ui.onNodeWithText("Add a part").performScrollTo().performClick()
        ui.onNode(hasSetTextAction() and hasText("Part")).performScrollTo().performTextInput("Oil filter")
        ui.onNode(hasSetTextAction() and hasText("Price")).performScrollTo().performTextInput("6.50")
        shot("job-finish")
        ui.onNodeWithText("Write it to the timeline").performScrollTo().performClick()
        waitFor("Joined to")
        shot("job-written")
        val v = runBlocking { garage.viewOf(Example.car) }
        val e = v.entries.first { it.service?.jobId == "oilJob" }
        assertEquals(65_000, e.entry.odometer)
        assertTrue(e.service!!.oilChange)
        assertTrue(e.entry.notes, e.entry.notes.contains("Drain the oil: Washer on the tray"))
        assertTrue(v.data.parts.any { it.name == "Oil filter" && it.pricePence == 650 })
        assertEquals(null, model.session.value)
        assertTrue(v.jobs.single { it.jobId == "oilJob" }.due.reason, v.jobs.single { it.jobId == "oilJob" }.due.milesLeft!! > 5_800)
    }

    @Test fun `the build planner groups shared work and chases the insurer`() {
        example()
        runBlocking {
            garage.save(uk.motormate.app.data.ModBatch("front", "car", "Front end", 30_000))
            garage.save(
                uk.motormate.app.data.Mod("bumper", "car", "front", "Example bumper", uk.motormate.core.ModStatus.ORDERED, comesOff = "Front bumper"),
                listOf(uk.motormate.app.data.ModPart("p1", "bumper", "Bumper", "https://example.com", 18_000, true)),
            )
            garage.save(uk.motormate.app.data.Mod("lights", "car", "front", "Example headlights", comesOff = "front bumper\nHeadlights"), listOf(uk.motormate.app.data.ModPart("p2", "lights", "Pair", pricePence = 15_000)))
        }
        start()
        ui.onNodeWithText("Workshop").performClick()
        ui.onNodeWithText("Build").performClick()
        waitFor("over the £300.00 budget")
        shot("build")
        ui.onNodeWithText("Example headlights").performScrollTo().performClick()
        waitFor("What has to come off")
        shot("mod")
        ui.onNodeWithContentDescription("Back").performClick()
        ui.onNodeWithText("Start them together").performScrollTo().performClick()
        waitFor("Step 1 of 6")
        shot("job-mode-mods")
        ui.onNodeWithText("Finish the job").performScrollTo().performClick()
        waitFor("isn't ticked", "aren't ticked")
        ui.onNodeWithText("Write it to the timeline").performScrollTo().performClick()
        waitFor("Joined to")
        val v = runBlocking { garage.viewOf(Example.car) }
        assertEquals(2, v.untoldMods.size)
        assertEquals(listOf(15_000, 18_000), v.data.mods.map { v.entry(it.entryId!!)!!.entry.costPence!! }.sorted())
        assertTrue(v.nextUp.any { it.title == "Tell your insurer: Example bumper" })
        assertTrue(v.sharedWork.isEmpty())
    }

    @Test fun `the history pack screen draws`() {
        example()
        start()
        ui.onNodeWithText("More").performClick()
        ui.onNodeWithText("History pack").performClick()
        waitFor("What goes in")
        shot("history")
    }

    @Test fun `the widget draws`() {
        val text = uk.motormate.app.widget.WidgetText.of(Example.view())
        assertEquals("Check the oil", text.next)
        assertEquals("MOT: 20 days", text.mot)
        val view = uk.motormate.app.widget.HomeWidget.draw(context, text).apply(context, android.widget.FrameLayout(context))
        val w = 640
        val h = 380
        view.measure(android.view.View.MeasureSpec.makeMeasureSpec(w, android.view.View.MeasureSpec.EXACTLY), android.view.View.MeasureSpec.makeMeasureSpec(h, android.view.View.MeasureSpec.EXACTLY))
        view.layout(0, 0, w, h)
        val b = android.graphics.Bitmap.createBitmap(w, h, android.graphics.Bitmap.Config.ARGB_8888)
        view.draw(android.graphics.Canvas(b))
        File("build/screens").mkdirs()
        File("build/screens/widget.png").outputStream().use { b.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
    }

    /** Runs only where a real seed file exists, which is never on GitHub. */
    @Test fun `the owner's seed file loads and draws`() {
        val file = File("../seed").listFiles()?.firstOrNull { it.name.endsWith(".json") && it.name != "seed.example.json" }
        org.junit.Assume.assumeTrue(file != null)
        runBlocking { backup.apply(backup.load(file!!.inputStream()), replace = true) }
        start()
        shot("seed-garage")
        ui.onNodeWithText("Timeline").performClick()
        waitFor("Everything")
        shot("seed-timeline")
    }
}
