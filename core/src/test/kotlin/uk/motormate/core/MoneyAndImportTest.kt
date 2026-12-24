package uk.motormate.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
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

    private val backup = """
      {"app":"WorkMate","jobs":[
        {"id":"j1","name":"Pizza","delivery":true,"vehicle":"car","perDelivery":1.8,"perMile":"","farExtra":"0.5",
         "rateChanges":[{"from":"2026-06-10","perDelivery":"1.30"}]},
        {"id":"j2","name":"Moped","delivery":true,"vehicle":"moped"},
        {"id":"j3","name":"Office"}],
       "shifts":[
        {"id":"a","jobId":"j1","date":"2026-06-01","start":"17:00","delivery":{"count":10,"far":2,"odoStart":"1000","odoEnd":"1040.4"}},
        {"id":"b","jobId":"j1","date":"2026-06-10","delivery":{"count":"10","miles":"35.5"}},
        {"id":"c","jobId":"j1","date":"2026-06-11","delivery":{"count":5}},
        {"id":"d","jobId":"j1","date":"2026-07-11","delivery":{"count":5,"miles":3}},
        {"id":"e","jobId":"j2","date":"2026-06-11","delivery":{"count":5,"miles":3}},
        {"id":"f","jobId":"j3","date":"2026-06-11"},
        {"id":"g","jobId":"j1","date":"2026-06-12","off":true},
        {"id":"h","jobId":"j1","date":"2026-06-13","delivery":{"count":1,"odoStart":1100,"odoEnd":1000,"miles":12}}]}
    """

    @Test fun `reads shifts driven in your own car, with the pay rate in force that day`() {
        val r = WorkMateBackup.read(backup, today)
        assertEquals(listOf("workmate:a", "workmate:b", "workmate:h"), r.shifts.map { it.externalId })
        val a = r.shifts[0]
        assertEquals(1000 to 1040, a.odoStart to a.odoEnd)
        assertEquals(404, a.milesTenths)
        assertEquals(1900, a.mileagePayPence)
        assertEquals(1300, r.shifts[1].mileagePayPence)
        assertEquals("one shift had no miles", 1, r.skipped)
        assertNull("a backwards pair is not trusted", r.shifts[2].odoEnd)
    }

    @Test fun `refuses other files politely`() {
        assertThrows(NotAShiftFile::class.java) { WorkMateBackup.read("{}", today) }
        assertThrows(NotAShiftFile::class.java) { WorkMateBackup.read("not json", today) }
    }
}
