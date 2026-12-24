package uk.motormate.core

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import java.time.LocalDate
import java.time.format.DateTimeParseException
import kotlin.math.roundToInt

/** A stretch of driving for work, for any employer. Where it came from doesn't matter to the rest of the app. */
data class ImportedShift(
    val externalId: String,
    val employer: String,
    val date: LocalDate,
    val startTime: String?,
    val odoStart: Int?,
    val odoEnd: Int?,
    /** Tenths of a mile, because shift distances are often typed as decimals. */
    val milesTenths: Int?,
    val drops: Int,
    /** What the employer paid towards driving. Wages and tips are left out: they aren't a cost of the car. */
    val mileagePayPence: Int,
)

data class ShiftImport(val shifts: List<ImportedShift>, val skipped: Int)

class NotAShiftFile(message: String) : Exception(message)

/**
 * Reads a WorkMate backup file (its Settings, "Back up now"). This is the only place that knows
 * WorkMate exists. Another source needs only another function returning [ShiftImport].
 */
object WorkMateBackup {
    fun read(text: String, today: LocalDate): ShiftImport {
        val root = try {
            Json.parseToJsonElement(text) as? JsonObject
        } catch (_: Exception) {
            null
        }
        if (root == null || root["app"].text() != "WorkMate") throw NotAShiftFile("That isn't a WorkMate backup file.")
        val jobs = root["jobs"].items().associateBy { it["id"].text() }
        var skipped = 0
        val shifts = root["shifts"].items().mapNotNull { s ->
            val job = jobs[s["jobId"].text()]
            val delivery = s["delivery"] as? JsonObject
            val date = try {
                LocalDate.parse(s["date"].text().orEmpty())
            } catch (_: DateTimeParseException) {
                null
            }
            val id = s["id"].text()
            val ownCar = job != null && job["delivery"].truthy() &&
                (job["vehicle"].text() ?: "car") == "car" && job["vehicleOwner"].text() != "work"
            if (s["off"].truthy() || !ownCar || delivery == null) return@mapNotNull null
            if (date == null || id == null || date > today) return@mapNotNull null
            val odoStart = delivery["odoStart"].number()
            val odoEnd = delivery["odoEnd"].number()
            val validPair = odoStart != null && odoEnd != null && odoEnd >= odoStart
            val miles = if (validPair) odoEnd - odoStart else delivery["miles"].number()
            if (miles == null || miles <= 0) {
                skipped++
                return@mapNotNull null
            }
            val drops = (delivery["count"].number() ?: 0.0).toInt()
            ImportedShift(
                externalId = "workmate:$id",
                employer = job["name"].text() ?: "Work",
                date = date,
                startTime = s["start"].text()?.takeIf { Regex("""\d{2}:\d{2}""").matches(it) },
                odoStart = odoStart?.takeIf { validPair }?.roundToInt(),
                odoEnd = odoEnd?.takeIf { validPair }?.roundToInt(),
                milesTenths = (miles * 10).roundToInt(),
                drops = drops,
                mileagePayPence = (mileagePay(job, date, drops, delivery["far"].number() ?: 0.0, miles) * 100).roundToInt(),
            )
        }
        return ShiftImport(shifts.sortedBy { it.date }, skipped)
    }

    /** Same sum as WorkMate: per-drop, far-drop and per-mile pay, at the rates in force that day. */
    private fun mileagePay(job: JsonObject, date: LocalDate, drops: Int, far: Double, miles: Double): Double {
        val rates = RATE_KEYS.associateWith { job[it].number() ?: 0.0 }.toMutableMap()
        job["rateChanges"].items()
            .mapNotNull { c -> c["from"].text()?.takeIf { it.isNotEmpty() && it <= date.toString() }?.let { it to c } }
            .sortedBy { it.first }
            .forEach { (_, c) -> RATE_KEYS.forEach { k -> c[k].number()?.let { rates[k] = it } } }
        return drops * rates.getValue("perDelivery") + minOf(far, drops.toDouble()) * rates.getValue("farExtra") +
            miles * rates.getValue("perMile")
    }

    private val RATE_KEYS = listOf("perDelivery", "farExtra", "perMile")

    private fun JsonElement?.items(): List<JsonObject> = (this as? JsonArray)?.filterIsInstance<JsonObject>().orEmpty()
    private fun JsonElement?.text(): String? = (this as? JsonPrimitive)?.contentOrNull
    private fun JsonElement?.number(): Double? = text()?.trim()?.toDoubleOrNull()?.takeIf { it.isFinite() }
    private fun JsonElement?.truthy(): Boolean =
        (this as? JsonPrimitive)?.let { it.booleanOrNull ?: !(it.contentOrNull.isNullOrEmpty() || it.contentOrNull == "0") } ?: (this is JsonObject)
}
