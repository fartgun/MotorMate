package uk.motormate.app

import uk.motormate.app.data.Attachment
import uk.motormate.app.data.Cause
import uk.motormate.app.data.Entry
import uk.motormate.app.data.FaultDetail
import uk.motormate.app.data.FuelDetail
import uk.motormate.app.data.FullEntry
import uk.motormate.app.data.Job
import uk.motormate.app.data.OilDetail
import uk.motormate.app.data.Part
import uk.motormate.app.data.PartEvent
import uk.motormate.app.data.RenewalDetail
import uk.motormate.app.data.ServiceDetail
import uk.motormate.app.data.ShiftDetail
import uk.motormate.app.data.SymptomDetail
import uk.motormate.app.data.Vehicle
import uk.motormate.app.domain.CarData
import uk.motormate.app.domain.CarView
import uk.motormate.core.CarSystem
import uk.motormate.core.EntryType
import uk.motormate.core.FaultAction
import uk.motormate.core.OilAction
import uk.motormate.core.SymptomWhen
import uk.motormate.core.Verdict
import java.time.LocalDate

/** A made-up car. Real history never belongs in the repository. */
object Example {
    val today: LocalDate = LocalDate.parse("2026-06-30")
    val car = Vehicle("car", "Example hatchback", make = "Example", model = "Hatch", year = 2015, engine = "1.2", fuel = "Petrol", gearbox = "Manual", createdAt = 1)

    fun entry(id: String, type: EntryType, date: String, miles: Int? = null, title: String = "", pence: Int? = null) =
        Entry(id, car.id, type, LocalDate.parse(date), odometer = miles, title = title, costPence = pence, createdAt = 1)

    val job = Job("oilJob", car.id, "Oil and filter change", CarSystem.OIL, everyMiles = 6000, everyMonths = 12, ruleSource = "My own choice")
    val pads = Part("pads", car.id, "Front brake pads", CarSystem.BRAKES, brand = "Example Brakes", pricePence = 3200)

    val cause = Cause(
        "cause", car.id, "P0016", "Oil too low", "Check the dipstick.", verdict = Verdict.RULED_OUT, evidence = "Half way up", evidenceEntryId = "dip", createdAt = 1,
    )

    val entries = listOf(
        FullEntry(entry("buy", EntryType.PURCHASE, "2026-01-05", 60_000, pence = 150_000)),
        FullEntry(entry("mot", EntryType.MOT, "2026-01-20", 60_400), renewal = RenewalDetail("mot", LocalDate.parse("2026-07-20"), true)),
        FullEntry(entry("oil", EntryType.SERVICE, "2026-03-01", 61_500, "Oil and filter change", 3500), service = ServiceDetail("oil", CarSystem.OIL, "oilJob", true)),
        FullEntry(entry("pads", EntryType.PART_FITTED, "2026-04-01", 62_300, pence = 3200), partEvent = PartEvent("pads", "pads")),
        FullEntry(entry("seen", EntryType.FAULT, "2026-05-20"), fault = FaultDetail("seen", "P0016", FaultAction.SEEN)),
        FullEntry(entry("cleared", EntryType.FAULT, "2026-06-01", 64_000), fault = FaultDetail("cleared", "P0016", FaultAction.CLEARED)),
        FullEntry(entry("back", EntryType.FAULT, "2026-06-04", 64_120), fault = FaultDetail("back", "P0016", FaultAction.SEEN)),
        FullEntry(entry("firstDip", EntryType.OIL, "2026-04-20", 62_800), oil = OilDetail("firstDip", OilAction.LEVEL, 95)),
        FullEntry(entry("dip", EntryType.OIL, "2026-06-10", 64_300), oil = OilDetail("dip", OilAction.LEVEL, 45)),
        FullEntry(entry("noise", EntryType.SYMPTOM, "2026-05-12", title = "Rattle over bumps"), symptom = SymptomDetail("noise", CarSystem.BODY, happensWhen = SymptomWhen.BUMPS)),
        FullEntry(
            entry("noise2", EntryType.SYMPTOM, "2026-06-12", title = "Rattle over bumps"),
            symptom = SymptomDetail("noise2", CarSystem.BODY, happensWhen = SymptomWhen.BUMPS, seriesId = "noise"),
            attachments = listOf(Attachment("clip", "noise2", "clip.m4a", "audio/mp4", 1)),
        ),
        FullEntry(entry("work", EntryType.SHIFT, "2026-06-20", 64_900, pence = null), shift = ShiftDetail("work", "workmate:1", "Pizza place", 64_850, 500, 14, 2100)),
    )

    fun fill(id: String, date: String, miles: Int?, ml: Int, pence: Int, full: Boolean = true) =
        FullEntry(entry(id, EntryType.FUEL, date, miles, pence = pence), fuel = FuelDetail(id, ml, full))

    /** Four ordinary tanks, then a thirsty one while the code was on. */
    val fills = listOf(
        fill("f0", "2026-02-01", 60_700, 30_000, 4000), fill("f1", "2026-02-20", 61_050, 32_000, 4300), fill("f2", "2026-03-20", 61_900 + 100, 86_000, 11_500),
        fill("f3", "2026-04-10", 62_500, 45_000, 6000), fill("f4", "2026-05-02", 63_100, 55_000, 7300), fill("f5", "2026-06-15", 64_600, 175_000, 23_600),
    )

    fun data(extra: List<FullEntry> = emptyList()) = CarData(car, entries + extra, listOf(pads), listOf(job), causes = listOf(cause))
    fun view(extra: List<FullEntry> = emptyList(), on: LocalDate = today) = CarView(data(extra), on)
}
