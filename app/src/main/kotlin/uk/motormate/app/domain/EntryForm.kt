package uk.motormate.app.domain

import kotlinx.serialization.Serializable
import uk.motormate.app.data.Attachment
import uk.motormate.app.data.Entry
import uk.motormate.app.data.FaultDetail
import uk.motormate.app.data.FuelDetail
import uk.motormate.app.data.FullEntry
import uk.motormate.app.data.MotItem
import uk.motormate.app.data.OilDetail
import uk.motormate.app.data.Part
import uk.motormate.app.data.PartEvent
import uk.motormate.app.data.RenewalDetail
import uk.motormate.app.data.ServiceDetail
import uk.motormate.app.data.ShiftDetail
import uk.motormate.app.data.SymptomDetail
import uk.motormate.app.data.newId
import uk.motormate.core.CarSystem
import uk.motormate.core.DangerSign
import uk.motormate.core.EntryType
import uk.motormate.core.FaultAction
import uk.motormate.core.FaultCodes
import uk.motormate.core.OilAction
import uk.motormate.core.SymptomWhen
import uk.motormate.core.Odometer
import uk.motormate.core.Reading
import uk.motormate.core.ReadingCheck
import uk.motormate.core.parseLitres
import uk.motormate.core.parseMiles
import uk.motormate.core.parsePounds
import uk.motormate.core.parseUkDate
import uk.motormate.core.uk
import java.time.LocalDate
import java.util.Locale
import kotlin.math.roundToInt

enum class Field { DATE, ODOMETER, COST, TITLE, CODE, LEVEL, LITRES, EXPIRES, PART, WARRANTY, MILES }

/** What has been typed so far, as text. It survives Android closing the app while the camera is open. */
@Serializable
data class EntryForm(
    val id: String,
    val type: EntryType,
    val isNew: Boolean,
    val createdAt: Long,
    val date: String,
    val dateApprox: Boolean = false,
    val odometer: String = "",
    /** The owner has seen the warning about this reading and wants to keep it anyway. */
    val keepOddReading: Boolean = false,
    val title: String = "",
    val cost: String = "",
    val notes: String = "",
    val code: String = "",
    val faultAction: FaultAction = FaultAction.SEEN,
    val readings: String = "",
    val oilAction: OilAction = OilAction.LEVEL,
    val oilLevel: Int? = null,
    val litres: String = "",
    val grade: String = "",
    val fullTank: Boolean = true,
    val missedPrevious: Boolean = false,
    val system: CarSystem = CarSystem.ENGINE,
    val jobId: String? = null,
    val oilChange: Boolean = false,
    val danger: DangerSign? = null,
    val happensWhen: SymptomWhen? = null,
    val seriesId: String? = null,
    val resolvedOn: String = "",
    val expires: String = "",
    val passed: Boolean? = null,
    val partId: String? = null,
    val partName: String = "",
    val brand: String = "",
    val partNumber: String = "",
    val shop: String = "",
    val warranty: String = "",
    val employer: String = "",
    val miles: String = "",
    /** The shift as saved, so editing it keeps what this form doesn't show. */
    val savedShift: ShiftDetail? = null,
    val motItems: List<MotItem> = emptyList(),
    val photos: List<Attachment> = emptyList(),
    val removedPhotos: List<Attachment> = emptyList(),
) {
    sealed interface Result {
        data class Problems(val byField: Map<Field, String>, val oddReading: String? = null) : Result
        data class Ready(val entry: FullEntry, val part: Part?) : Result
    }

    fun build(view: CarView): Result {
        val bad = linkedMapOf<Field, String>()
        val day = parseUkDate(date)
        if (day == null) bad[Field.DATE] = "Use day/month/year, such as 05/01/2026."
        else if (day > view.today) bad[Field.DATE] = "That's in the future."

        fun <T> optional(text: String, field: Field, message: String, parse: (String) -> T?): T? =
            if (text.isBlank()) null else parse(text).also { if (it == null) bad[field] = message }

        val reading = optional(odometer, Field.ODOMETER, "Whole miles only, as shown on the dashboard.", ::parseMiles)
        if (type == EntryType.ODOMETER && odometer.isBlank()) bad[Field.ODOMETER] = "Type the mileage on the dashboard."
        val pence = optional(cost, Field.COST, "An amount in pounds, such as 24.99.", ::parsePounds)

        var fault: FaultDetail? = null
        var oil: OilDetail? = null
        var fuel: FuelDetail? = null
        var service: ServiceDetail? = null
        var symptom: SymptomDetail? = null
        var renewal: RenewalDetail? = null
        var shift: ShiftDetail? = null
        var event: PartEvent? = null
        var part: Part? = null
        val litresWrong = "An amount in litres, such as 0.5."

        when (type) {
            EntryType.FAULT -> {
                FaultCodes.problemWith(code)?.let { bad[Field.CODE] = it }
                fault = FaultDetail(id, FaultCodes.tidy(code), faultAction, readings.trim())
            }
            EntryType.OIL -> {
                val added = if (oilAction == OilAction.TOP_UP) optional(litres, Field.LITRES, litresWrong, ::parseLitres) else null
                if (oilAction == OilAction.TOP_UP && litres.isBlank()) bad[Field.LITRES] = "How much went in?"
                if (oilAction == OilAction.LEVEL && oilLevel == null) bad[Field.LEVEL] = "Drag the marker to where the oil sits."
                oil = OilDetail(id, oilAction, oilLevel, added, grade.trim())
            }
            EntryType.FUEL -> {
                val ml = optional(litres, Field.LITRES, litresWrong, ::parseLitres)
                if (litres.isBlank()) bad[Field.LITRES] = "How many litres went in?"
                fuel = FuelDetail(id, ml ?: 0, fullTank, missedPrevious)
            }
            EntryType.SERVICE -> {
                if (title.isBlank()) bad[Field.TITLE] = "What was done?"
                service = ServiceDetail(id, if (oilChange) CarSystem.OIL else system, jobId, oilChange)
            }
            EntryType.SYMPTOM -> {
                if (title.isBlank() && danger == null) bad[Field.TITLE] = "Describe what you noticed."
                val resolved = optional(resolvedOn, Field.EXPIRES, "Use day/month/year.", ::parseUkDate)
                symptom = SymptomDetail(id, system, danger, resolved, happensWhen, seriesId)
            }
            EntryType.MOT, EntryType.TAX, EntryType.INSURANCE -> {
                val until = optional(expires, Field.EXPIRES, "Use day/month/year, such as 05/01/2027.", ::parseUkDate)
                renewal = RenewalDetail(id, until, if (type == EntryType.MOT) passed else null)
            }
            EntryType.PART_FITTED -> {
                if (partName.isBlank()) bad[Field.PART] = "What was fitted?"
                val ends = optional(warranty, Field.WARRANTY, "Use day/month/year.", ::parseUkDate)
                val pid = partId ?: newId()
                part = (view.part(partId) ?: Part(pid, view.vehicle.id, "", system)).copy(
                    name = partName.trim(), system = system, brand = brand.trim(), partNumber = partNumber.trim(),
                    shop = shop.trim(), pricePence = pence, warrantyEnds = ends,
                )
                event = PartEvent(id, pid)
            }
            EntryType.PART_REMOVED -> {
                val known = view.part(partId)
                if (known == null) bad[Field.PART] = "Choose which part came off."
                else {
                    event = PartEvent(id, known.id)
                    val fitted = view.lifeOf(known).fitted?.entry?.date
                    if (day != null && fitted != null && day < fitted) bad[Field.DATE] = "It was fitted later, on ${fitted.uk()}."
                }
            }
            EntryType.SHIFT, EntryType.TRIP -> {
                val driven = miles.trim().toBigDecimalOrNull()?.toDouble()?.takeIf { it > 0 && it < 2000 }
                if (driven == null) bad[Field.MILES] = "How many miles did you drive?"
                shift = (savedShift ?: ShiftDetail(id)).copy(employer = employer.trim(), milesTenths = ((driven ?: 0.0) * 10).roundToInt())
            }
            EntryType.MOD, EntryType.NOTE -> if (title.isBlank()) bad[Field.TITLE] = "Give it a short title."
            EntryType.ODOMETER, EntryType.PURCHASE -> Unit
        }

        // Asked last and only once everything else is right, so the question isn't lost among errors.
        val odd = if (reading == null || day == null) null else when (val c = Odometer.check(reading, day, othersReadings(view))) {
            ReadingCheck.Fine -> null
            is ReadingCheck.GoesBackwards -> c.message
            is ReadingCheck.BigJump -> c.message
        }
        if (bad.isNotEmpty()) return Result.Problems(bad)
        if (odd != null && !keepOddReading) return Result.Problems(emptyMap(), odd)

        val entry = Entry(
            id, view.vehicle.id, type, day!!, dateApprox, reading, odometerSuspect = odd != null,
            title.trim(), pence, notes.trim(), createdAt,
        )
        return Result.Ready(FullEntry(entry, fault, oil, fuel, service, symptom, renewal, shift, event, photos, motItems.filter { it.text.isNotBlank() }.map { it.copy(text = it.text.trim()) }), part)
    }

    private fun othersReadings(view: CarView): List<Reading> = view.readings.filter { it.entryId != id }

    companion object {
        fun new(type: EntryType, view: CarView, job: String? = null, part: String? = null, code: String? = null, again: String? = null): EntryForm {
            val j = view.job(job)
            val p = view.part(part)
            val same = view.entry(again.orEmpty())
            return EntryForm(
                id = newId(), type = type, isNew = true, createdAt = System.currentTimeMillis(), date = view.today.uk(),
                title = j?.name ?: same?.entry?.title.orEmpty(), jobId = j?.id, oilChange = false, code = code.orEmpty(),
                danger = same?.symptom?.danger, happensWhen = same?.symptom?.happensWhen,
                seriesId = same?.symptom?.let { it.seriesId ?: same.entry.id },
                system = j?.system ?: p?.system ?: same?.symptom?.system ?: CarSystem.ENGINE, partId = p?.id,
                grade = view.entries.firstNotNullOfOrNull { it.oil?.grade?.ifBlank { null } }.orEmpty(),
                employer = view.entries.firstNotNullOfOrNull { it.shift?.employer }.orEmpty(),
            )
        }

        fun from(e: FullEntry, view: CarView): EntryForm {
            val part = view.part(e.partEvent?.partId)
            fun LocalDate?.text() = this?.uk().orEmpty()
            fun Int?.money() = this?.let { String.format(Locale.UK, "%d.%02d", it / 100, it % 100) }.orEmpty()
            fun Int?.litresText() = this?.let { (it / 1000.0).toBigDecimal().stripTrailingZeros().toPlainString() }.orEmpty()
            return EntryForm(
                id = e.entry.id, type = e.entry.type, isNew = false, createdAt = e.entry.createdAt,
                date = e.entry.date.uk(), dateApprox = e.entry.dateApprox, odometer = e.entry.odometer?.toString().orEmpty(),
                keepOddReading = e.entry.odometerSuspect, title = e.entry.title, cost = e.entry.costPence.money(), notes = e.entry.notes,
                code = e.fault?.code.orEmpty(), faultAction = e.fault?.action ?: FaultAction.SEEN, readings = e.fault?.readings.orEmpty(),
                oilAction = e.oil?.action ?: OilAction.LEVEL, oilLevel = e.oil?.levelPercent,
                litres = (e.oil?.addedMl ?: e.fuel?.ml).litresText(), grade = e.oil?.grade.orEmpty(),
                fullTank = e.fuel?.fullTank ?: true, missedPrevious = e.fuel?.missedPrevious ?: false,
                system = e.service?.system ?: e.symptom?.system ?: part?.system ?: CarSystem.ENGINE,
                jobId = e.service?.jobId, oilChange = e.service?.oilChange ?: false,
                danger = e.symptom?.danger, happensWhen = e.symptom?.happensWhen, seriesId = e.symptom?.seriesId, resolvedOn = e.symptom?.resolvedOn.text(),
                expires = e.renewal?.expiresOn.text(), passed = e.renewal?.passed,
                partId = part?.id, partName = part?.name.orEmpty(), brand = part?.brand.orEmpty(), partNumber = part?.partNumber.orEmpty(),
                shop = part?.shop.orEmpty(), warranty = part?.warrantyEnds.text(),
                employer = e.shift?.employer.orEmpty(), savedShift = e.shift,
                miles = e.shift?.let { (it.milesTenths / 10.0).toBigDecimal().stripTrailingZeros().toPlainString() }.orEmpty(),
                motItems = e.motItems, photos = e.attachments,
            )
        }
    }
}
