package uk.motormate.app

import android.graphics.Bitmap
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import uk.motormate.app.domain.Doc
import uk.motormate.app.domain.PackChoice
import uk.motormate.app.domain.PackSection
import uk.motormate.app.domain.historyPack
import uk.motormate.app.domain.mechanicSummary
import uk.motormate.app.pdf.PdfPrinter
import java.io.File

/** Pictures of the printed pages land in app/build/screens. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = android.app.Application::class)
class DocTest {
    private val printer = PdfPrinter(ApplicationProvider.getApplicationContext()) { File("missing", it) }

    private fun save(name: String, pages: List<Bitmap>) = pages.forEachIndexed { i, b ->
        File("build/screens").mkdirs()
        File("build/screens/$name-${i + 1}.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test fun `the garage summary says what happened, on one page`() {
        val car = Example.view()
        val doc = car.mechanicSummary(car.cases.single())
        val words = doc.toString()
        assertTrue(words.contains("120 miles"))
        assertTrue(words.contains("Oil too low, Ruled out, Half way up"))
        assertTrue("the oil change before the fault matters", words.contains("Oil and filter change"))
        assertTrue("the pads came before the fault was first seen", !words.contains("Front brake pads fitted"))
        val pages = printer.preview(doc, onePage = true)
        save("pdf-garage", pages)
        assertEquals(1, pages.size)
    }

    @Test fun `the history pack shows only what was chosen`() {
        val car = uk.motormate.app.domain.CarView(Example.data().copy(vehicle = Example.car.copy(registration = "AB12 CDE", vin = "EXAMPLEVIN")), Example.today)
        val usual = car.historyPack(PackChoice())
        val words = usual.toString()
        assertTrue(words.contains("Front brake pads fitted") && words.contains("£35.00") && words.contains("AB12 CDE"))
        assertTrue(!words.contains("EXAMPLEVIN") && !words.contains("Dipstick"))
        val bare = car.historyPack(PackChoice(setOf(PackSection.WORK))).toString()
        assertTrue(!bare.contains("£") && !bare.contains("AB12") && !bare.contains("P0016") && !bare.contains("MOT"))
        assertTrue(car.historyPack(PackChoice(emptySet())).toString().contains("Nothing chosen"))
        save("pdf-history", printer.preview(usual))
    }

    @Test fun `long documents run onto more pages, and a one-page one never does`() {
        val doc = Doc("Long", "", listOf(Doc.Table(listOf(1, 3), listOf("A", "B"), List(120) { listOf("$it", "Something that happened to the car") })), "Foot")
        assertTrue(printer.preview(doc, scale = 1).size > 2)
        assertEquals(1, printer.preview(doc, onePage = true, scale = 1).size)
    }
}
