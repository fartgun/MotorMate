package uk.motormate.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class UkDataTest {
    private val page = """
        Example car
        Check another vehicle
        Date tested
        12 March 2026
        PASS
        Mileage
        61,234 miles
        Test location
        View test location
        MOT test number
        1234 5678 9012
        Expiry date
        20 March 2027
        Monitor and repair if necessary (advisories):
        • Nearside Front Tyre worn close to legal limit/worn on edge (5.2.3 (e))
        • Offside Rear Brake pipe corroded, covered in grease or other material (1.1.11 (c))
        What are advisories?
        Date tested
        10 March 2026
        FAIL
        Mileage
        61,230 miles
        MOT test number
        1234 5678 0000
        Repair immediately (major defects):
        Offside Headlamp not working on dipped beam (4.1.1 (a) (ii))
        Monitor and repair if necessary (advisories):
        Nearside Front Tyre worn close to legal limit/worn on edge (5.2.3 (e))
        What are failures and advisories?
        Date tested 1 April 2017
        FAIL
        Mileage 80,000 km
        Reason(s) for failure
        Front brake disc excessively worn (3.5.1h)
        Advisory notice item(s)
        Oil leak
        Is this page useful?
        Yes this page is useful
    """.trimIndent()

    @Test fun `text copied from the MOT page becomes tests`() {
        val t = MotText.read(page)
        assertEquals(3, t.size)
        assertEquals(LocalDate.of(2026, 3, 12), t[0].date)
        assertEquals(true, t[0].passed)
        assertEquals(61_234, t[0].miles)
        assertEquals(LocalDate.of(2027, 3, 20), t[0].expires)
        assertEquals("123456789012", t[0].number)
        assertEquals(listOf(MotKind.ADVISORY, MotKind.ADVISORY), t[0].findings.map { it.kind })
        assertEquals(false, t[1].passed)
        assertEquals(listOf(MotKind.MAJOR, MotKind.ADVISORY), t[1].findings.map { it.kind })
        assertNull(t[1].expires)
        assertEquals(49_710, t[2].miles)
        assertEquals(listOf(MotKind.MAJOR to "Front brake disc excessively worn (3.5.1h)", MotKind.ADVISORY to "Oil leak"), t[2].findings.map { it.kind to it.text })
    }

    @Test fun `other text gives nothing`() {
        assertTrue(MotText.read("Hello\nthis is not an MOT\nPASS").isEmpty())
        assertTrue(MotText.read("Date tested\nsoon").isEmpty())
    }

    @Test fun `an unreadable mileage is left out`() {
        assertNull(MotText.read("Date tested\n1 May 2020\nPASS\nMileage\nUnreadable\nExpiry date\n1 May 2021").single().miles)
    }

    @Test fun `the same advisory matches whatever reference follows it`() {
        assertEquals(MotText.key("Nearside Front Tyre worn (5.2.3 (e))"), MotText.key("nearside front tyre worn [4.1.E.1]"))
        assertTrue(MotText.key("Nearside Front Tyre worn") != MotText.key("Offside Front Tyre worn"))
        assertEquals(CarSystem.TYRES, MotText.system("Nearside Front Tyre worn"))
        assertEquals(CarSystem.ELECTRICS, MotText.system("Brake lamp not working"))
    }

    private val head = "latest_update_timestamp,mft.name,forecourts.node_id,forecourts.trading_name,forecourts.brand_name,forecourts.temporary_closure,forecourts.permanent_closure,forecourts.location.postcode,forecourts.location.latitude,forecourts.location.longitude,forecourts.fuel_price.E5,forecourts.fuel_price.E10,forecourts.fuel_price.B7S"
    private val stamp = "\"Thu Jan 29 2026 16:04:28 GMT+0000 (Coordinated Universal Time)\""
    private val file = PriceFile.read(
        listOf(
            head,
            "$stamp,X,a,\"CORNER, GARAGE\",SHELL,FALSE,,AB1 2CD,52.000,-1.000,,139.9,145.9",
            "$stamp,X,b,FAR SUPERSTORE,TESCO,FALSE,,AB1 9ZZ,52.040,-1.000,,1.299,",
            "$stamp,X,c,VERY FAR,TESCO,FALSE,,AB3 9ZZ,52.100,-1.000,,1289,",
            "$stamp,X,d,SHUT,TESCO,TRUE,,AB1 2CE,52.001,-1.000,,100.0,",
            "$stamp,X,e,TYPO,TESCO,FALSE,,AB1 2CF,52.001,-1.000,,13.9,",
        ).joinToString("\n").reader(),
    )

    @Test fun `prices in pounds and tenths are put right, and shut or silly ones dropped`() {
        assertEquals(listOf("Corner, Garage", "Far Superstore", "Very Far"), file.stations.map { it.name })
        assertEquals(129.9, file.stations[1].pencePerLitre[PumpFuel.E10]!!, .001)
        assertEquals(128.9, file.stations[2].pencePerLitre[PumpFuel.E10]!!, .001)
        assertEquals(LocalDate.of(2026, 1, 29), file.updated)
    }

    @Test fun `the drive counts against a cheaper pump`() {
        val here = Place(52.0, -1.0)
        val big = CheapFuel.near(file, here, PumpFuel.E10, 40_000, 45.0)
        assertEquals("b", big.best!!.station.id)
        assertTrue(big.saving in 200..400)
        val small = CheapFuel.near(file, here, PumpFuel.E10, 5_000, 45.0)
        assertEquals("a", small.best!!.station.id)
        assertEquals(0, small.saving)
        assertNull(CheapFuel.near(file, here, PumpFuel.E10, 5_000, null).best!!.drivePence)
        assertTrue(CheapFuel.near(file, here, PumpFuel.B7P, 5_000, 45.0).offers.isEmpty())
    }

    @Test fun `a postcode finds roughly where you are`() {
        assertEquals(52.0, file.placeOf("ab12cd")!!.lat, .0001)
        assertEquals(52.0, file.placeOf("AB1 2XX")!!.lat, .0001)
        assertEquals(52.02, file.placeOf("AB1 5XX")!!.lat, .0001)
        assertNull(file.placeOf("ZZ1 1ZZ"))
        assertNotNull(file.placeOf("AB1"))
    }

    @Test(expected = NotAPriceFile::class) fun `another file is refused`() { PriceFile.read("a,b\n1,2".reader()) }
}
