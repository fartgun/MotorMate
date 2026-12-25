package uk.motormate.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class DetectiveTest {
    private fun m(id: String, type: EntryType, date: String, miles: Int?) = Moment(id, type, LocalDate.parse(date), miles = miles, title = id)
    private fun code(id: String, action: FaultAction, date: String, miles: Int?) = m(id, EntryType.FAULT, date, miles).copy(code = "P0016", faultAction = action)

    private val seen1 = code("seen1", FaultAction.SEEN, "2026-01-01", 10_000)
    private val clear1 = code("clear1", FaultAction.CLEARED, "2026-01-02", 10_010)
    private val back1 = code("back1", FaultAction.SEEN, "2026-01-05", 10_110)
    private val valve = m("valve", EntryType.SERVICE, "2026-01-06", 10_120)
    private val clear2 = code("clear2", FaultAction.CLEARED, "2026-01-07", 10_125)
    private val back2 = code("back2", FaultAction.SEEN, "2026-02-01", 10_625)
    private fun today(miles: Int) = CaseFiles.today(LocalDate.parse("2026-03-01"), miles, false)

    @Test fun `each round has its gap and the work it puts to the test`() {
        val c = CaseFiles.of("P0016", listOf(back2, valve, clear2, seen1, back1, clear1), today(11_000))
        assertEquals(listOf(100, 500), c.rounds.map { it.gap.miles })
        assertEquals(listOf(emptyList(), listOf("valve")), c.rounds.map { r -> r.work.map { it.id } })
        assertEquals(CaseState.OPEN, c.state)
        assertEquals(3 to 2, c.timesSeen to c.timesCleared)
        assertTrue(c.comparison()!!.contains("a lot longer"))
    }

    @Test fun `a cleared code that hasn't returned is counted up to today and never called fixed`() {
        val soon = CaseFiles.of("P0016", listOf(seen1, clear1, back1, valve, clear2), today(10_150))
        assertEquals(CaseState.WATCHING, soon.state)
        assertEquals(25, soon.rounds.last().gap.miles)
        assertTrue(soon.comparison()!!.contains("too soon to tell"))
        val later = CaseFiles.of("P0016", listOf(seen1, clear1, back1, valve, clear2), today(12_000))
        assertTrue(later.comparison()!!.contains("further than it has ever got"))
    }

    @Test fun `clearing twice in a row is one round, and a code never cleared has none`() {
        val again = clear1.copy(id = "again", date = LocalDate.parse("2026-01-03"), miles = 10_050)
        assertEquals(listOf(60), CaseFiles.of("P0016", listOf(seen1, clear1, again, back1), today(11_000)).rounds.map { it.gap.miles })
        val only = CaseFiles.of("P0016", listOf(seen1), today(11_000))
        assertTrue(only.rounds.isEmpty())
        assertNull(only.comparison())
    }

    @Test fun `the oil level before each sighting is found, unless the oil was changed since`() {
        val low = m("low", EntryType.OIL, "2025-12-30", 9_990).copy(oilAction = OilAction.LEVEL, oilPercent = -10)
        val change = m("change", EntryType.SERVICE, "2026-01-03", 10_020).copy(isOilChange = true)
        val c = CaseFiles.of("P0016", listOf(low, seen1, clear1, change, back1), today(11_000))
        assertEquals(listOf("seen1" to "low"), c.oilBefore.map { it.first.id to it.second.id })
    }

    @Test fun `the same symptom logged twice is open once, until the latest is sorted`() {
        val a = m("a", EntryType.SYMPTOM, "2026-01-01", 1).copy(seriesId = "a", system = CarSystem.ENGINE)
        val b = a.copy(id = "b", date = LocalDate.parse("2026-02-01"))
        assertEquals(listOf("b"), Story.openSymptoms(listOf(a, b)).map { it.id })
        assertTrue(Story.openSymptoms(listOf(a, b.copy(resolved = true))).isEmpty())
    }

    // Oil

    private val day = LocalDate.parse("2026-01-01")
    private fun dip(days: Long, miles: Int?, percent: Int?, added: Int? = null, change: Boolean = false) =
        OilPoint(day.plusDays(days), miles, percent, added, change)
    private fun use(points: List<OilPoint>, miles: Int?, range: Int? = null) = OilUse.summary(points, day.plusDays(40), miles, 25.0, range)

    @Test fun `two dipstick checks give a rate and a prediction before the minimum`() {
        val s = use(listOf(dip(0, 1000, 90), dip(20, 1500, 65)), 1600)
        assertEquals(50.0, s.percentPer1000!!, 0.01)
        assertEquals(60, s.levelNow)
        assertEquals(1200, s.milesToMin)
        assertEquals(700, s.checkInMiles)
        assertEquals(day.plusDays(40 + 48), s.minOn)
        assertNull("litres need the size of the range", s.milesPerLitre)
    }

    @Test fun `a top-up is counted once the range is known, and ignored until then`() {
        val points = listOf(dip(0, 1000, 80), dip(20, 1500, 90, added = 500))
        assertNull(use(points, 1500).percentPer1000)
        val s = use(points, 1500, range = 1000)
        assertEquals(80.0, s.percentPer1000!!, 0.01)
        assertEquals(1250, s.milesPerLitre)
        assertEquals(OilSummary.RangeFrom.OWNER, s.rangeFrom)
    }

    @Test fun `the range is learned from a level checked either side of a top-up`() {
        val s = use(listOf(dip(0, 1000, 80), dip(20, 1500, 40), dip(20, 1500, 90, added = 500)), 1500)
        assertEquals(1000, s.rangeMl)
        assertEquals(OilSummary.RangeFrom.TOP_UPS, s.rangeFrom)
        assertEquals(80.0, s.percentPer1000!!, 0.01)
    }

    @Test fun `an oil change breaks the chain instead of hiding what was used`() {
        val s = use(listOf(dip(0, 1000, 90), dip(5, 1200, null, change = true), dip(20, 1500, 100)), 1500)
        assertNull(s.percentPer1000)
        assertTrue(s.missing!!.contains("300 miles"))
        val after = use(listOf(dip(0, 1000, 90), dip(20, 1500, 70), dip(30, 1600, null, change = true)), 1650)
        assertNull("the level after a change isn't known", after.levelNow)
        assertTrue(after.missing!!.contains("Check it again"))
    }

    @Test fun `a level that seems to rise means no measurable use, not negative use`() {
        val s = use(listOf(dip(0, 1000, 70), dip(20, 1500, 75)), 1500)
        assertEquals(0.0, s.percentPer1000!!, 0.0)
        assertNull(s.milesToMin)
        assertNull(s.checkInMiles)
    }

    @Test fun `a faster drop is pointed out`() =
        assertEquals("Going down faster than before", use(listOf(dip(0, 1000, 100), dip(10, 1500, 90), dip(20, 2000, 50)), 2000).trend)

    @Test fun `no mileage or no checks explains what is missing`() {
        assertTrue(use(emptyList(), 1000).missing!!.contains("dipstick check"))
        assertTrue(use(listOf(dip(0, null, 80)), null).missing!!.contains("odometer"))
    }
}
