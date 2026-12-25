package uk.motormate.core

import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import java.time.LocalDate
import java.time.format.DateTimeParseException
import kotlin.math.roundToInt

/** A stretch of driving for work, for any employer. What the work paid is no business of the car's. */
data class ImportedShift(
    val externalId: String,
    val employer: String,
    val date: LocalDate,
    val odoStart: Int?,
    val odoEnd: Int?,
    /** Tenths of a mile, because shift distances are often typed as decimals. */
    val milesTenths: Int,
)

data class ShiftImport(val shifts: List<ImportedShift>, val skipped: Int)

class NotAShiftFile(message: String) : Exception(message)

/**
 * Reads a "car-miles" file: a small list of dates, miles and odometer readings that any app can write.
 * WorkMate does, from its You tab. Fields this doesn't know are ignored, so the file can grow.
 */
object CarMilesFile {
    @Serializable
    private data class Contents(
        val format: String = "", val version: Int = 1, val app: String = "", val source: String = "",
        val unit: String = "mi", val trips: List<Trip> = emptyList(),
    )

    @Serializable
    private data class Trip(
        val id: String = "", val date: String = "", val purpose: String = "", val distance: Double = 0.0,
        val odometerStart: Double? = null, val odometerEnd: Double? = null,
    )

    private val json = Json { ignoreUnknownKeys = true }

    fun read(text: String, today: LocalDate): ShiftImport {
        val file = try {
            json.decodeFromString<Contents>(text)
        } catch (_: SerializationException) {
            throw NotAShiftFile("That isn't a car miles file.")
        } catch (_: IllegalArgumentException) {
            throw NotAShiftFile("That isn't a car miles file.")
        }
        if (file.app == "WorkMate") throw NotAShiftFile("That's a full WorkMate backup. In WorkMate, use You, then Export car miles.")
        if (file.format != "car-miles" || file.source.isBlank()) throw NotAShiftFile("That isn't a car miles file.")
        if (file.version > 1) throw NotAShiftFile("That file is from a newer version. Update MotorMate first.")
        if (file.unit != "mi") throw NotAShiftFile("That file is in kilometres. MotorMate only reads miles.")
        val shifts = file.trips.mapNotNull { trip(it, file.source, today) }
        return ShiftImport(shifts.sortedBy { it.date }, file.trips.size - shifts.size)
    }

    private fun trip(t: Trip, source: String, today: LocalDate): ImportedShift? {
        val date = try {
            LocalDate.parse(t.date)
        } catch (_: DateTimeParseException) {
            return null
        }
        if (t.id.isBlank() || date > today || t.distance <= 0) return null
        val pair = t.odometerStart != null && t.odometerEnd != null && t.odometerEnd >= t.odometerStart
        return ImportedShift(
            externalId = "${source.lowercase()}:${t.id}",
            employer = t.purpose.ifBlank { "Work" },
            date = date,
            odoStart = t.odometerStart?.takeIf { pair }?.roundToInt(),
            odoEnd = t.odometerEnd?.takeIf { pair }?.roundToInt(),
            milesTenths = (t.distance * 10).roundToInt(),
        )
    }
}
