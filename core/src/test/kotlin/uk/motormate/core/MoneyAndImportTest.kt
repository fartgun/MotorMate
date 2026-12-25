package uk.motormate.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class MoneyAndImportTest {
    private val today = LocalDate.parse("2026-06-30")

    @Test fun `parses UK dates and rejects impossible ones`() {
        assertEquals(LocalDate.parse("2026-02-01"), parseUkDate("1/2/2026"))
        assertNull(parseUkDate("31/02/2026"))
        assertNull(parseUkDate("2026-02-01"))
    }

    @Test fun `parses money, miles and litres strictly`() {
        assertEquals(125_050, parsePounds("£1,250.50"))
        assertEquals(1250, parsePounds("12.5"))
        assertNull(parsePounds("12.505"))
        assertEquals(50_000, parseMiles("50,000"))
        assertNull(parseMiles("5000.0"))
        assertEquals(500, parseLitres("0.5"))
        assertEquals("0.5 L", litres(500))
        assertEquals("40 L", litres(40_000))
        assertEquals("-£1.05", pounds(-105))
    }

    private fun day(text: String) = LocalDate.parse(text)

    @Test fun `cost per mile leaves out the price of the car and waits for enough miles`() {
        val items = listOf(
            CostItem(day("2026-05-01"), EntryType.PURCHASE, 200_000),
            CostItem(day("2026-05-01"), EntryType.FUEL, 5000),
            CostItem(day("2026-06-20"), EntryType.FUEL, 5000),
        )
        fun readings(end: Int) = listOf(Reading("a", day("2026-05-01"), 1000), Reading("b", today, end))
        val s = Costs.trueCost(today, items, readings(2000))!!
        assertEquals(10_000, s.total)
        assertEquals(5000, Costs.spentLast30Days(today, items))
        assertEquals(10.0, s.pencePerMile!!, 0.001)
        assertNull(Costs.trueCost(today, items, readings(1100))!!.pencePerMile)
        assertNull(Costs.trueCost(today, emptyList(), readings(2000)))
    }

    @Test fun `costs from before the first reading don't inflate cost per mile`() {
        val items = listOf(CostItem(day("2026-01-01"), EntryType.FUEL, 99_000), CostItem(day("2026-06-01"), EntryType.FUEL, 5000))
        val s = Costs.trueCost(today, items, listOf(Reading("a", day("2026-05-01"), 1000), Reading("b", today, 1500)))!!
        assertEquals(104_000, s.total)
        assertEquals(10.0, s.pencePerMile!!, 0.001)
        assertEquals(day("2026-05-01"), s.milesFrom)
    }

    @Test fun `insurance counts only for the days it has covered`() {
        val items = listOf(CostItem(day("2026-06-01"), EntryType.INSURANCE, 36_500, until = day("2027-05-31")))
        val s = Costs.trueCost(today, items, emptyList())!!
        assertEquals(3000, s.total)
        assertEquals("a year at £1 a day", 3043, s.perMonth)
        assertEquals(1000, Costs.trueCost(today, items, emptyList(), lastDays = 10)!!.total)
    }

    @Test fun `lost value is spread over the time owned and shown on its own line`() {
        val value = CarValue(200_000, day("2025-06-30"), 163_500, day("2026-06-30"))
        val s = Costs.trueCost(today, emptyList(), emptyList(), value, lastDays = 101)!!
        assertEquals(CostKind.VALUE, s.lines.single().kind)
        assertEquals(10_000, s.total)
    }

    private fun fill(date: String, miles: Int?, litres: Double, pence: Int? = null, full: Boolean = true, missed: Boolean = false) =
        FillUp(date, day(date), miles, (litres * 1000).toInt(), pence, full, missed)

    @Test fun `mpg runs from brim to brim, with part fills added in`() {
        val s = Fuel.summary(listOf(fill("2026-01-01", 1000, 30.0), fill("2026-01-05", 1100, 10.0, 1400, full = false), fill("2026-01-10", 1400, 26.36828, 3600)))
        assertEquals(1, s.tanks.size)
        assertEquals(50.0, s.averageMpg!!, 0.01)
        assertEquals(5000, s.tanks[0].pence)
        assertEquals("the first fill's litres were burnt before the count started", 36_368, s.tanks[0].ml)
    }

    @Test fun `a missed fill-up breaks the chain, and a brim without a reading doesn't`() {
        val broken = Fuel.summary(listOf(fill("2026-01-01", 1000, 30.0), fill("2026-01-10", 1700, 30.0, missed = true), fill("2026-01-20", 2000, 27.27654)))
        assertEquals(listOf(300), broken.tanks.map { it.miles })
        val carried = Fuel.summary(listOf(fill("2026-01-01", 1000, 30.0), fill("2026-01-10", null, 20.0), fill("2026-01-20", 1500, 25.4609)))
        assertEquals(50.0, carried.averageMpg!!, 0.01)
    }

    @Test fun `an impossible tank is doubted and left out of the average`() {
        val s = Fuel.summary(listOf(fill("2026-01-01", 1000, 30.0), fill("2026-01-10", 1300, 30.0), fill("2026-01-20", 1600, 30.0), fill("2026-01-25", 1900, 30.0), fill("2026-01-30", 2700, 30.0)))
        assertEquals(listOf(false, false, false, true), s.tanks.map { it.doubt != null })
        assertEquals(45.46, s.averageMpg!!, 0.01)
    }

    @Test fun `an unusual drop is flagged only against enough earlier tanks`() {
        val usual = listOf(fill("2026-01-01", 1000, 30.0), fill("2026-01-10", 1300, 30.0), fill("2026-01-20", 1600, 30.0), fill("2026-01-30", 1900, 30.0))
        val s = Fuel.summary(usual + fill("2026-02-10", 2140, 30.0))
        assertEquals(20, s.drop!!.percent)
        assertNull(Fuel.summary(usual + fill("2026-02-10", 2180, 30.0)).drop)
        assertNull(Fuel.summary(usual.take(2) + fill("2026-02-10", 1540, 30.0)).drop)
    }

    @Test fun `a receipt is read by finding the numbers that multiply up`() {
        val r = PumpText.read("EXAMPLE FUELS\nPump 4 Unleaded\n32.46 L @ 134.9 p/l\nTOTAL £43.79\nVAT 20.00% 7.30\n24/12/2026 18:32")
        assertEquals(PumpReading(32_460, 4379, 134.9, true), r)
        val pump = PumpText.read("43.79\n32.46\n1.349")
        assertEquals(32_460 to 4379, pump.ml to pump.pence)
        assertTrue(pump.adds)
    }

    @Test fun `numbers that don't add up are only used when they're labelled`() {
        val r = PumpText.read("Litres 31.02\nTOTAL £43.79\nCard ending 1234")
        assertEquals(PumpReading(31_020, 4379, null, false), r)
        assertEquals(PumpReading(null, null, null, false), PumpText.read("12.34\n56.78\nhello"))
    }

    private val file = """
      {"format":"car-miles","version":1,"source":"WorkMate","unit":"mi","somethingNew":true,"trips":[
        {"id":"b","date":"2026-06-10","purpose":"Pizza","distance":35.5},
        {"id":"a","date":"2026-06-01","purpose":"Pizza","distance":40.4,"odometerStart":1000,"odometerEnd":1040.4},
        {"id":"future","date":"2026-07-11","distance":3},
        {"id":"bad","date":"someday","distance":3},
        {"id":"none","date":"2026-06-12","distance":0},
        {"id":"h","date":"2026-06-13","distance":12,"odometerStart":1100,"odometerEnd":1000}]}
    """

    @Test fun `reads the miles and odometer readings from a car miles file`() {
        val r = CarMilesFile.read(file, today)
        assertEquals(listOf("workmate:a", "workmate:b", "workmate:h"), r.shifts.map { it.externalId })
        val a = r.shifts[0]
        assertEquals(1000 to 1040, a.odoStart to a.odoEnd)
        assertEquals(404, a.milesTenths)
        assertEquals("Work", r.shifts[2].employer)
        assertNull("a backwards pair is not trusted", r.shifts[2].odoEnd)
        assertEquals(3, r.skipped)
    }

    @Test fun `refuses other files politely`() {
        fun problem(text: String) = assertThrows(NotAShiftFile::class.java) { CarMilesFile.read(text, today) }.message!!
        problem("{}")
        problem("[]")
        problem("not json")
        problem(file.replace("\"mi\"", "\"km\""))
        problem(file.replace("\"version\":1", "\"version\":2"))
        assertTrue("Export car miles" in problem("""{"app":"WorkMate","shifts":[]}"""))
    }
}
