package uk.motormate.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class IntervalsTest {
    private val today = LocalDate.parse("2026-05-31")
    private fun usage(miles: Int?, work: Int = 0) = Usage(today, miles, 30.0, work)

    @Test fun `counts down by miles`() {
        val due = Intervals.due(IntervalRule(everyMiles = 5000), LastDone(LocalDate.parse("2026-01-01"), 10_000), usage(12_000))
        assertEquals(Due.State.OK, due.state)
        assertEquals(3000, due.milesLeft)
        assertEquals("Due in 3,000 miles: 2,000 miles since it was last done", due.reason)
    }

    @Test fun `whichever limit comes first decides`() {
        val rule = IntervalRule(everyMiles = 10_000, everyMonths = 6)
        val due = Intervals.due(rule, LastDone(LocalDate.parse("2025-11-01"), 10_000), usage(11_000))
        assertEquals(Due.State.OVERDUE, due.state)
        assertEquals("Overdue by 30 days: last done 01/11/2025", due.reason)
    }

    @Test fun `work miles use the interval up faster when asked to`() {
        val rule = IntervalRule(everyMiles = 5000, workMilePercent = 150)
        val due = Intervals.due(rule, LastDone(LocalDate.parse("2026-01-01"), 10_000), usage(14_000, work = 2000))
        assertEquals(0, due.milesLeft)
        assertTrue(due.reason.startsWith("Due now: 4,000 miles, counted as 5,000"))
        assertEquals("Every 5,000 miles. Work miles count as 150%", rule.describe())
    }

    @Test fun `never done is not the same as fine`() =
        assertEquals(Due.State.NO_HISTORY, Intervals.due(IntervalRule(everyMiles = 5000), null, usage(1)).state)

    @Test fun `a mileage interval with no mileage at the last job can't be worked out`() {
        val due = Intervals.due(IntervalRule(everyMiles = 5000), LastDone(today, null), usage(100))
        assertEquals(Due.State.NO_HISTORY, due.state)
    }

    @Test fun `a one-off job can have a date`() {
        val due = Intervals.due(IntervalRule(), null, usage(null), byDate = LocalDate.parse("2026-06-10"))
        assertEquals(Due.State.SOON, due.state)
        assertEquals(10L, due.daysLeft)
    }

    @Test fun `overdue ranks above due soon, which ranks above planned`() {
        val last = LastDone(LocalDate.parse("2026-01-01"), 10_000)
        val overdue = Intervals.due(IntervalRule(everyMiles = 1000), last, usage(12_000)).urgency
        val soon = Intervals.due(IntervalRule(everyMiles = 2200), last, usage(12_000)).urgency
        val planned = Intervals.due(IntervalRule(), null, usage(12_000)).urgency
        assertTrue(overdue > soon && soon > planned)
    }

    @Test fun `renewal reminders fire once each at 30, 14 and 3 days`() {
        val expires = LocalDate.parse("2026-06-30")
        fun on(date: String, sent: Set<Int>) = Renewals.reminderDue(expires, LocalDate.parse(date), sent)
        assertNull(on("2026-05-30", emptySet()))
        assertEquals(30, on("2026-05-31", emptySet()))
        assertNull(on("2026-06-01", setOf(30)))
        assertEquals(14, on("2026-06-16", setOf(30)))
        assertEquals(3, on("2026-06-27", setOf(30, 14)))
        assertNull(on("2026-06-28", setOf(30, 14, 3)))
        assertEquals("a late start sends only the closest", 3, on("2026-06-29", emptySet()))
        assertNull(on("2026-07-01", emptySet()))
    }
}
