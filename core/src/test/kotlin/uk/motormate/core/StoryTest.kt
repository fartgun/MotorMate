package uk.motormate.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class StoryTest {
    private fun m(id: String, type: EntryType, date: String, miles: Int?, est: Boolean = false) =
        Moment(id, type, LocalDate.parse(date), miles = miles, milesEstimated = est, title = id)

    private val oil = m("oil", EntryType.SERVICE, "2026-03-01", 49_000).copy(isOilChange = true, system = CarSystem.OIL)
    private val seen = m("seen", EntryType.FAULT, "2026-03-20", 50_000, est = true).copy(code = "P0016", faultAction = FaultAction.SEEN)
    private val cleared = m("cleared", EntryType.FAULT, "2026-04-01", 50_500).copy(code = "P0016", faultAction = FaultAction.CLEARED)
    private val back = m("back", EntryType.FAULT, "2026-04-03", 50_575).copy(code = "P0016", faultAction = FaultAction.SEEN)
    private val all = listOf(back, oil, cleared, seen)

    @Test fun `a returning code links to when it was cleared and the oil change before it`() {
        val c = Story.connections(back, all)
        assertEquals(Connection("cleared", "Came back 75 miles after it was cleared"), c[0])
        assertEquals(Connection("oil", "Last oil change, 1,575 miles before"), c[1])
    }

    @Test fun `estimated mileages are described as about`() =
        assertTrue(Story.connections(cleared, all).any { it.otherId == "seen" && it.text == "First logged about 500 miles before being cleared" })

    @Test fun `a cleared code knows it came back`() =
        assertTrue(Story.connections(cleared, all).any { it.text == "Came back 75 miles later" })

    @Test fun `other codes are not mixed in`() {
        val other = m("x", EntryType.FAULT, "2026-04-05", 50_600).copy(code = "P0420", faultAction = FaultAction.SEEN)
        assertTrue(Story.connections(other, all + other).none { it.otherId == "cleared" })
    }

    @Test fun `a code is open only if it was last seen, not cleared`() {
        assertEquals(listOf("back"), Story.openCodes(all).map { it.id })
        assertTrue(Story.openCodes(all - back).isEmpty())
    }

    @Test fun `health explains itself and never calls the unknown fine`() {
        val h = Health.of(LocalDate.parse("2026-04-04"), all, emptyList(), 14).associateBy { it.system }
        assertEquals(Status.ATTENTION, h.getValue(CarSystem.ENGINE).status)
        assertEquals(listOf("P0016 seen 03/04/2026 and not cleared since"), h.getValue(CarSystem.ENGINE).reasons)
        assertEquals(Status.UNKNOWN, h.getValue(CarSystem.BRAKES).status)
        assertEquals(listOf("Oil not checked for 34 days"), h.getValue(CarSystem.OIL).reasons)
    }

    @Test fun `oil below minimum says stop until something changes it`() {
        val low = m("low", EntryType.OIL, "2026-04-04", 50_600).copy(oilAction = OilAction.LEVEL, oilPercent = -5, system = CarSystem.OIL)
        fun oilStatus(list: List<Moment>) =
            Health.of(LocalDate.parse("2026-04-05"), list, emptyList(), 14).first { it.system == CarSystem.OIL }.status
        assertEquals(Status.STOP, oilStatus(all + low))
        val change = oil.copy(id = "new", date = LocalDate.parse("2026-04-05"))
        assertEquals(Status.OK, oilStatus(all + low + change))
    }

    @Test fun `a danger sign says stop until it is resolved`() {
        val s = m("s", EntryType.SYMPTOM, "2026-04-04", null).copy(system = CarSystem.ENGINE, danger = DangerSign.OVERHEATING)
        fun engine(x: Moment) = Health.of(LocalDate.parse("2026-04-05"), listOf(x), emptyList(), 14).first { it.system == CarSystem.ENGINE }.status
        assertEquals(Status.STOP, engine(s))
        assertEquals(Status.UNKNOWN, engine(s.copy(resolved = true)))
    }

    @Test fun `codes are tidied and checked`() {
        assertEquals("P0016", FaultCodes.tidy(" p oo16"))
        assertNull(FaultCodes.problemWith("p0016"))
        listOf("", "0016", "P001", "P4016", "PXYZ1", "P00166").forEach { assertTrue(it, FaultCodes.problemWith(it) != null) }
    }
}
