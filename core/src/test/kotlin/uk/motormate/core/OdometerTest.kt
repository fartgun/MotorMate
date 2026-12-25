package uk.motormate.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class OdometerTest {
    private fun d(s: String) = LocalDate.parse(s)
    private fun r(date: String, miles: Int) = Reading("$date-$miles", d(date), miles)

    @Test fun `no readings means no estimate`() = assertNull(Odometer.estimate(d("2026-05-01"), emptyList()))

    @Test fun `between two readings it shares the miles out evenly`() {
        val e = Odometer.estimate(d("2026-05-06"), listOf(r("2026-05-01", 1000), r("2026-05-11", 1200)))!!
        assertEquals(1100, e.miles)
        assertEquals(Estimate.Basis.BETWEEN, e.basis)
    }

    @Test fun `a reading on the day wins, using the highest if there are several`() {
        val e = Odometer.estimate(d("2026-05-01"), listOf(r("2026-05-01", 1000), r("2026-05-01", 1040), r("2026-05-09", 2000)))!!
        assertEquals(1040, e.miles)
        assertEquals(Estimate.Basis.SAME_DAY, e.basis)
    }

    @Test fun `after the last reading it projects recent driving`() {
        val e = Odometer.estimate(d("2026-05-21"), listOf(r("2026-05-01", 1000), r("2026-05-11", 1200)))!!
        assertEquals(1400, e.miles)
        assertEquals(Estimate.Basis.PROJECTED, e.basis)
    }

    @Test fun `one reading, or two only days apart, is not enough to project from`() {
        assertEquals(Estimate(1000, Estimate.Basis.AT_LEAST), Odometer.estimate(d("2026-06-01"), listOf(r("2026-05-01", 1000))))
        assertEquals(
            Estimate(1300, Estimate.Basis.AT_LEAST),
            Odometer.estimate(d("2026-06-01"), listOf(r("2026-05-01", 1000), r("2026-05-02", 1300))),
        )
    }

    @Test fun `before the first reading it says at most`() =
        assertEquals(Estimate(1000, Estimate.Basis.AT_MOST), Odometer.estimate(d("2026-04-01"), listOf(r("2026-05-01", 1000))))

    @Test fun `recent driving ignores readings from long ago`() {
        val perDay = Odometer.milesPerDay(listOf(r("2024-01-01", 0), r("2026-05-01", 50_000), r("2026-05-11", 50_300)))!!
        assertEquals(30.0, perDay, 0.001)
    }

    @Test fun `a reading that goes backwards is questioned, both ways round`() {
        val others = listOf(r("2026-05-01", 1000), r("2026-05-20", 2000))
        assertTrue(Odometer.check(900, d("2026-05-10"), others) is ReadingCheck.GoesBackwards)
        assertTrue(Odometer.check(2100, d("2026-05-10"), others) is ReadingCheck.GoesBackwards)
        assertEquals(ReadingCheck.Fine, Odometer.check(1500, d("2026-05-10"), others))
    }

    @Test fun `an extra digit is caught as a big jump and a missing digit as going backwards`() {
        val others = listOf(r("2026-05-01", 50_000))
        assertTrue(Odometer.check(501_000, d("2026-05-10"), others) is ReadingCheck.BigJump)
        assertTrue(Odometer.check(5_010, d("2026-05-10"), others) is ReadingCheck.GoesBackwards)
    }

    @Test fun `a long motorway day is allowed`() =
        assertEquals(ReadingCheck.Fine, Odometer.check(50_600, d("2026-05-02"), listOf(r("2026-05-01", 50_000))))
}
