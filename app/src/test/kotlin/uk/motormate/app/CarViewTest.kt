package uk.motormate.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import uk.motormate.app.data.FullEntry
import uk.motormate.app.data.PartEvent
import uk.motormate.app.domain.Reminders
import uk.motormate.app.domain.summary
import uk.motormate.core.CarSystem
import uk.motormate.core.EntryType
import uk.motormate.core.Status
import java.time.LocalDate

class CarViewTest {
    private val view = Example.view()

    @Test fun `both ends of a shift count as odometer readings`() =
        assertEquals(listOf(64_850, 64_900), view.readings.filter { it.entryId == "work" }.map { it.miles }.sorted())

    @Test fun `a missing mileage is estimated and says so`() {
        val m = view.milesFor(view.entry("seen")!!)!!
        assertTrue(m.estimated)
        assertTrue(m.miles in 62_300..64_000)
    }

    @Test fun `a suspect reading is left out everywhere`() {
        val bad = Example.entry("bad", EntryType.ODOMETER, "2026-06-25", 649_000).copy(odometerSuspect = true)
        assertEquals(view.now, Example.view(listOf(FullEntry(bad))).now)
    }

    @Test fun `an upper limit is shown but never counted with`() {
        val early = FullEntry(Example.entry("early", EntryType.SERVICE, "2025-06-01", title = "Service"), service = uk.motormate.app.data.ServiceDetail("early", CarSystem.OIL, "oilJob"))
        val v = uk.motormate.app.domain.CarView(Example.data().copy(entries = listOf(early, Example.entries.first { it.entry.id == "work" })), Example.today)
        assertTrue(v.milesFor(early)!!.atMost)
        assertNull(v.moments.first { it.id == "early" }.miles)
        assertEquals("Overdue by 29 days: last done 01/06/2025", v.jobs.single().due.reason)
    }

    @Test fun `next up ranks the open code and the oil check, each with a reason`() {
        assertEquals(listOf("Check the oil", "Renew MOT", "Look into P0016"), view.nextUp.map { it.title })
        assertEquals("Came back 120 miles after it was cleared", view.nextUp.first { it.title == "Look into P0016" }.reason)
        assertEquals("Runs out in 20 days, on 20/07/2026", view.nextUp.first { it.title == "Renew MOT" }.reason)
    }

    @Test fun `parts know how far they have gone, and cost per mile once off`() {
        val on = view.lifeOf(Example.pads)
        assertTrue(on.miles!! > 2600)
        assertNull(on.pencePerMile)
        val off = FullEntry(Example.entry("off", EntryType.PART_REMOVED, "2026-06-28", 65_500), partEvent = PartEvent("off", "pads"))
        val life = Example.view(listOf(off)).lifeOf(Example.pads)
        assertEquals("3,200 miles, 88 days, 1.0p a mile", life.summary())
    }

    @Test fun `health covers every system and doesn't guess`() {
        assertEquals(CarSystem.entries, view.health.map { it.system })
        assertEquals(Status.UNKNOWN, view.health.first { it.system == CarSystem.TYRES }.status)
        assertEquals(Status.OK, view.health.first { it.system == CarSystem.BRAKES }.status)
    }

    @Test fun `reminders are sent once`() {
        val first = Reminders.plan(view, emptySet(), 14)
        assertTrue(first.any { it.title == "Example hatchback: MOT runs out in 20 days" })
        assertTrue(first.any { it.title == "Example hatchback: check the oil" })
        assertTrue(Reminders.plan(view, first.map { it.key }.toSet(), 14).isEmpty())
    }

    @Test fun `the next MOT reminder still fires after the first`() {
        val sent = Reminders.plan(view, emptySet(), 14).map { it.key }.toSet()
        val later = Reminders.plan(Example.view(on = LocalDate.parse("2026-07-06")), sent, 14)
        assertTrue(later.any { it.title.endsWith("MOT runs out in 14 days") })
    }

    @Test fun `a repeating job counts down from when it was last done`() {
        val due = view.jobs.single().due
        assertTrue(due.reason, due.reason.startsWith("Due in "))
        assertTrue(due.milesLeft!! in 2000..2600)
    }

    @Test fun `a thirsty tank points at what was going on at the time`() {
        val v = Example.view(Example.fills)
        val drop = v.fuel.drop!!
        assertEquals("f5", drop.tank.to.id)
        assertTrue(v.nextUp.toString(), v.nextUp.any { it.target == uk.motormate.app.domain.NextUp.Target.OpenMoney })
        val clues = v.fuelClues(drop.tank).map { it.id }
        assertTrue(clues.toString(), "back" in clues && "noise" in clues)
        assertTrue("oil" !in clues)
    }

    @Test fun `a doubtful odometer never makes an mpg`() {
        val bad = Example.fills.map { if (it.entry.id == "f5") it.copy(entry = it.entry.copy(odometerSuspect = true)) else it }
        assertTrue(Example.view(bad).fuel.tanks.none { it.to.id == "f5" })
    }

    @Test fun `lost value counts only when both prices are known`() {
        assertNull(view.value)
        val v = uk.motormate.app.domain.CarView(Example.data().copy(vehicle = Example.car.copy(valuePence = 120_000, valueOn = Example.today)), Example.today)
        assertEquals(30_000, v.trueCost()!!.lines.single { it.kind == uk.motormate.core.CostKind.VALUE }.pence)
        assertTrue(view.trueCost()!!.lines.none { it.kind == uk.motormate.core.CostKind.VALUE })
    }
}
