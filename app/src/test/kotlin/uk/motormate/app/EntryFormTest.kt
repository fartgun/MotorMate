package uk.motormate.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import uk.motormate.app.domain.EntryForm
import uk.motormate.app.domain.Field
import uk.motormate.core.EntryType
import uk.motormate.core.FaultAction
import uk.motormate.core.OilAction

class EntryFormTest {
    private val view = Example.view()
    private fun form(type: EntryType) = EntryForm.new(type, view)
    private fun EntryForm.ready() = build(view) as EntryForm.Result.Ready
    private fun EntryForm.problems() = build(view) as EntryForm.Result.Problems

    @Test fun `every kind of entry survives being opened and saved again`() {
        Example.entries.forEach { e ->
            val again = EntryForm.from(e, view).ready()
            assertEquals(e.entry.id, e, again.entry)
            if (e.entry.type == EntryType.PART_FITTED) assertEquals(Example.pads, again.part)
        }
    }

    @Test fun `a code needs only the code`() {
        val e = form(EntryType.FAULT).copy(code = "p 0016", faultAction = FaultAction.CLEARED).ready().entry
        assertEquals("P0016", e.fault!!.code)
        assertNull(e.entry.odometer)
    }

    @Test fun `bad input is explained field by field`() {
        assertNotNull(form(EntryType.FAULT).copy(code = "16").problems().byField[Field.CODE])
        assertNotNull(form(EntryType.ODOMETER).problems().byField[Field.ODOMETER])
        assertNotNull(form(EntryType.NOTE).copy(title = "x", date = "31/02/2026").problems().byField[Field.DATE])
        assertNotNull(form(EntryType.NOTE).copy(title = "x", date = "01/07/2026").problems().byField[Field.DATE])
        assertNotNull(form(EntryType.OIL).copy(oilAction = OilAction.TOP_UP).problems().byField[Field.LITRES])
        assertNotNull(form(EntryType.FUEL).copy(litres = "abc").problems().byField[Field.LITRES])
    }

    @Test fun `a backwards reading is questioned, then kept out of the sums if insisted on`() {
        val odd = form(EntryType.ODOMETER).copy(odometer = "6490")
        assertTrue(odd.problems().oddReading!!.contains("lower than 64,900"))
        assertTrue(odd.copy(keepOddReading = true).ready().entry.entry.odometerSuspect)
    }

    @Test fun `correcting a kept reading makes it count again`() {
        val e = form(EntryType.ODOMETER).copy(odometer = "65000", keepOddReading = true).ready().entry
        assertEquals(false, e.entry.odometerSuspect)
    }

    @Test fun `editing an entry doesn't compare its reading with itself`() {
        val e = EntryForm.from(view.entry("dip")!!, view).copy(odometer = "64200").ready()
        assertEquals(64_200, e.entry.entry.odometer)
    }

    @Test fun `a part can't come off before it went on`() {
        val f = EntryForm.new(EntryType.PART_REMOVED, view, part = "pads")
        assertNotNull(f.copy(date = "01/03/2026").problems().byField[Field.DATE])
        assertEquals("pads", f.ready().entry.partEvent!!.partId)
    }
}
