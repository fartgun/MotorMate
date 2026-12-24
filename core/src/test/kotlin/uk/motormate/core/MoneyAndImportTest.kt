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

    @Test fun `cost per mile leaves out the price of the car and waits for enough miles`() {
        val items = listOf(
            CostItem(LocalDate.parse("2026-05-01"), EntryType.PURCHASE, 200_000),
            CostItem(LocalDate.parse("2026-05-01"), EntryType.FUEL, 5000),
            CostItem(LocalDate.parse("2026-06-20"), EntryType.FUEL, 5000),
        )
        fun readings(end: Int) = listOf(Reading("a", LocalDate.parse("2026-05-01"), 1000), Reading("b", today, end))
        val s = Costs.summary(today, items, readings(2000))
        assertEquals(10_000, s.total)
        assertEquals(5000, s.last30Days)
        assertEquals(10.0, s.pencePerMile!!, 0.001)
        assertNull(Costs.summary(today, items, readings(1100)).pencePerMile)
    }

    @Test fun `costs from before the first reading don't inflate cost per mile`() {
        val items = listOf(CostItem(LocalDate.parse("2026-01-01"), EntryType.FUEL, 99_000), CostItem(LocalDate.parse("2026-06-01"), EntryType.FUEL, 5000))
        val s = Costs.summary(today, items, listOf(Reading("a", LocalDate.parse("2026-05-01"), 1000), Reading("b", today, 1500)))
        assertEquals(104_000, s.total)
        assertEquals(10.0, s.pencePerMile!!, 0.001)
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
