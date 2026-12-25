package uk.motormate.app.data

import androidx.room.ColumnInfo
import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.Relation
import androidx.room.TypeConverter
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import uk.motormate.core.CarSystem
import uk.motormate.core.DangerSign
import uk.motormate.core.Effort
import uk.motormate.core.EntryType
import uk.motormate.core.FaultAction
import uk.motormate.core.ModStatus
import uk.motormate.core.MotKind
import uk.motormate.core.OilAction
import uk.motormate.core.SymptomWhen
import uk.motormate.core.Verdict
import java.time.LocalDate

/*
 * These classes are both the database tables and the export format, so a field added here needs a
 * Room migration AND a default value (so that older export files still load).
 * Money is whole pence, volumes are millilitres, ids are random UUIDs so exports can be merged.
 */

object DateSerializer : KSerializer<LocalDate> {
    override val descriptor = PrimitiveSerialDescriptor("LocalDate", PrimitiveKind.STRING)
    override fun serialize(encoder: Encoder, value: LocalDate) = encoder.encodeString(value.toString())
    override fun deserialize(decoder: Decoder): LocalDate = LocalDate.parse(decoder.decodeString())
}
typealias Day = @Serializable(DateSerializer::class) LocalDate

class Converters {
    @TypeConverter fun dayToText(value: LocalDate?): String? = value?.toString()
    @TypeConverter fun textToDay(value: String?): LocalDate? = value?.let(LocalDate::parse)
}

@Serializable
@Entity(tableName = "vehicle")
data class Vehicle(
    @PrimaryKey val id: String,
    val name: String,
    val make: String = "",
    val model: String = "",
    val year: Int? = null,
    val engine: String = "",
    val fuel: String = "",
    val gearbox: String = "",
    val registration: String = "",
    val vin: String = "",
    val archived: Boolean = false,
    val archivedReason: String = "",
    val createdAt: Long = 0,
    /** Oil between the dipstick's two marks, from the handbook. Without it, oil use can't be given in litres. */
    val oilRangeMl: Int? = null,
    /** What the owner reckons it's worth, and when they last looked. */
    val valuePence: Int? = null,
    val valueOn: Day? = null,
)

@Serializable
@Entity(
    tableName = "entry",
    foreignKeys = [ForeignKey(Vehicle::class, ["id"], ["vehicleId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("vehicleId", "date")],
)
data class Entry(
    @PrimaryKey val id: String,
    val vehicleId: String,
    val type: EntryType,
    val date: Day,
    /** True when the owner only knows roughly when it happened. */
    val dateApprox: Boolean = false,
    /** Only ever a mileage read off the dashboard. Estimates are worked out when shown. */
    val odometer: Int? = null,
    /** Kept because the owner insisted, but left out of every calculation. */
    val odometerSuspect: Boolean = false,
    val title: String = "",
    val costPence: Int? = null,
    val notes: String = "",
    val createdAt: Long = 0,
    val updatedAt: Long = 0,
)

@Serializable
@Entity(tableName = "fault", foreignKeys = [ForeignKey(Entry::class, ["id"], ["entryId"], onDelete = ForeignKey.CASCADE)])
data class FaultDetail(
    @PrimaryKey val entryId: String,
    val code: String,
    val action: FaultAction,
    /** Live readings copied off the scanner, as typed. */
    val readings: String = "",
)

@Serializable
@Entity(tableName = "oil", foreignKeys = [ForeignKey(Entry::class, ["id"], ["entryId"], onDelete = ForeignKey.CASCADE)])
data class OilDetail(
    @PrimaryKey val entryId: String,
    val action: OilAction,
    /** Where the oil sat: 0 is the minimum mark, 100 the maximum. Can go below or above. */
    val levelPercent: Int? = null,
    val addedMl: Int? = null,
    val grade: String = "",
)

@Serializable
@Entity(tableName = "fuel", foreignKeys = [ForeignKey(Entry::class, ["id"], ["entryId"], onDelete = ForeignKey.CASCADE)])
data class FuelDetail(
    @PrimaryKey val entryId: String,
    val ml: Int,
    val fullTank: Boolean = true,
    /** Set when a fill-up before this one was never logged, so mpg can't be worked out across the gap. */
    val missedPrevious: Boolean = false,
)

@Serializable
@Entity(
    tableName = "service",
    foreignKeys = [
        ForeignKey(Entry::class, ["id"], ["entryId"], onDelete = ForeignKey.CASCADE),
        ForeignKey(Job::class, ["id"], ["jobId"], onDelete = ForeignKey.SET_NULL),
    ],
    indices = [Index("jobId")],
)
data class ServiceDetail(
    @PrimaryKey val entryId: String,
    val system: CarSystem,
    val jobId: String? = null,
    val oilChange: Boolean = false,
)

@Serializable
@Entity(tableName = "symptom", foreignKeys = [ForeignKey(Entry::class, ["id"], ["entryId"], onDelete = ForeignKey.CASCADE)])
data class SymptomDetail(
    @PrimaryKey val entryId: String,
    val system: CarSystem,
    val danger: DangerSign? = null,
    val resolvedOn: Day? = null,
    val happensWhen: SymptomWhen? = null,
    /** The first entry about the same symptom, or null if this is it. */
    val seriesId: String? = null,
)

/** MOT, tax and insurance all run out on a day. */
@Serializable
@Entity(tableName = "renewal", foreignKeys = [ForeignKey(Entry::class, ["id"], ["entryId"], onDelete = ForeignKey.CASCADE)])
data class RenewalDetail(
    @PrimaryKey val entryId: String,
    val expiresOn: Day? = null,
    val passed: Boolean? = null,
)

@Serializable
@Entity(
    tableName = "shift",
    foreignKeys = [ForeignKey(Entry::class, ["id"], ["entryId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("externalId", unique = true)],
)
data class ShiftDetail(
    @PrimaryKey val entryId: String,
    /** Id in the app it was imported from, so importing twice updates instead of duplicating. */
    val externalId: String? = null,
    val employer: String = "",
    val odometerStart: Int? = null,
    val milesTenths: Int = 0,
    /** Drops and pay belong in the work app. Only 0.1.0 asked for them, so they are kept and shown but no longer filled in. */
    val drops: Int = 0,
    val mileagePayPence: Int = 0,
)

@Serializable
@Entity(
    tableName = "part",
    foreignKeys = [ForeignKey(Vehicle::class, ["id"], ["vehicleId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("vehicleId")],
)
data class Part(
    @PrimaryKey val id: String,
    val vehicleId: String,
    val name: String,
    val system: CarSystem,
    val brand: String = "",
    val partNumber: String = "",
    val shop: String = "",
    val pricePence: Int? = null,
    val warrantyEnds: Day? = null,
    val notes: String = "",
)

/** Says which part a "fitted" or "removed" entry is about. The entries hold the dates and mileages. */
@Serializable
@Entity(
    tableName = "part_event",
    foreignKeys = [
        ForeignKey(Entry::class, ["id"], ["entryId"], onDelete = ForeignKey.CASCADE),
        ForeignKey(Part::class, ["id"], ["partId"], onDelete = ForeignKey.CASCADE),
    ],
    indices = [Index("partId")],
)
data class PartEvent(@PrimaryKey val entryId: String, val partId: String)

@Serializable
@Entity(
    tableName = "job",
    foreignKeys = [ForeignKey(Vehicle::class, ["id"], ["vehicleId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("vehicleId")],
)
data class Job(
    @PrimaryKey val id: String,
    val vehicleId: String,
    val name: String,
    val system: CarSystem,
    val everyMiles: Int? = null,
    val everyMonths: Int? = null,
    val workMilePercent: Int = 100,
    /** Where the interval came from, such as the handbook. Shown next to it. */
    val ruleSource: String = "",
    val dueOn: Day? = null,
    val dueMiles: Int? = null,
    val notes: String = "",
    val finished: Boolean = false,
    val createdAt: Long = 0,
    /** One per line, for job mode. */
    @ColumnInfo(defaultValue = "") val tools: String = "",
    @ColumnInfo(defaultValue = "") val steps: String = "",
)

@Serializable
@Entity(
    tableName = "spec",
    foreignKeys = [ForeignKey(Vehicle::class, ["id"], ["vehicleId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("vehicleId")],
)
data class Spec(
    @PrimaryKey val id: String,
    val vehicleId: String,
    val name: String,
    val value: String,
    val source: String,
    val confirmed: Boolean = false,
)

/** A link the owner made by hand. The automatic ones are worked out each time by core's Story. */
@Serializable
@Entity(
    tableName = "link",
    foreignKeys = [
        ForeignKey(Entry::class, ["id"], ["fromId"], onDelete = ForeignKey.CASCADE),
        ForeignKey(Entry::class, ["id"], ["toId"], onDelete = ForeignKey.CASCADE),
    ],
    indices = [Index("fromId", "toId", unique = true), Index("toId")],
)
data class Link(@PrimaryKey val id: String, val fromId: String, val toId: String, val note: String = "")

@Serializable
@Entity(
    tableName = "attachment",
    foreignKeys = [ForeignKey(Entry::class, ["id"], ["entryId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("entryId")],
)
data class Attachment(
    @PrimaryKey val id: String,
    val entryId: String,
    /** File name inside the app's photo folder, and inside photos/ in an export. */
    val fileName: String,
    val mimeType: String,
    val createdAt: Long = 0,
)

/** Something that might be behind a fault code, and what checking it showed. */
@Serializable
@Entity(
    tableName = "cause",
    foreignKeys = [
        ForeignKey(Vehicle::class, ["id"], ["vehicleId"], onDelete = ForeignKey.CASCADE),
        ForeignKey(Entry::class, ["id"], ["evidenceEntryId"], onDelete = ForeignKey.SET_NULL),
    ],
    indices = [Index("vehicleId"), Index("evidenceEntryId")],
)
data class Cause(
    @PrimaryKey val id: String,
    val vehicleId: String,
    val code: String,
    val name: String,
    /** How to check it. */
    val test: String = "",
    val effort: Effort = Effort.LOOK,
    val source: String = "",
    val verdict: Verdict = Verdict.POSSIBLE,
    val evidence: String = "",
    val evidenceEntryId: String? = null,
    val createdAt: Long = 0,
)

/** One thing a tester wrote down. [jobId] is the job it became, which is only made for the latest test. */
@Serializable
@Entity(
    tableName = "mot_item",
    foreignKeys = [
        ForeignKey(Entry::class, ["id"], ["entryId"], onDelete = ForeignKey.CASCADE),
        ForeignKey(Job::class, ["id"], ["jobId"], onDelete = ForeignKey.SET_NULL),
    ],
    indices = [Index("entryId"), Index("jobId")],
)
data class MotItem(
    @PrimaryKey val id: String,
    val entryId: String,
    val kind: MotKind,
    val text: String,
    val jobId: String? = null,
)

/** Mods meant to be done around the same time, sharing a budget. */
@Serializable
@Entity(
    tableName = "mod_batch",
    foreignKeys = [ForeignKey(Vehicle::class, ["id"], ["vehicleId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("vehicleId")],
)
data class ModBatch(@PrimaryKey val id: String, val vehicleId: String, val name: String, val budgetPence: Int? = null, val createdAt: Long = 0)

@Serializable
@Entity(
    tableName = "mod",
    foreignKeys = [
        ForeignKey(Vehicle::class, ["id"], ["vehicleId"], onDelete = ForeignKey.CASCADE),
        ForeignKey(ModBatch::class, ["id"], ["batchId"], onDelete = ForeignKey.SET_NULL),
        ForeignKey(Entry::class, ["id"], ["entryId"], onDelete = ForeignKey.SET_NULL),
        ForeignKey(Entry::class, ["id"], ["beforeEntryId"], onDelete = ForeignKey.SET_NULL),
    ],
    indices = [Index("vehicleId"), Index("batchId"), Index("entryId"), Index("beforeEntryId")],
)
data class Mod(
    @PrimaryKey val id: String,
    val vehicleId: String,
    val batchId: String? = null,
    val name: String,
    val status: ModStatus = ModStatus.IDEA,
    /** What has to come off to fit it, one per line. Mods that share any of these get grouped. */
    val comesOff: String = "",
    val tools: String = "",
    val notes: String = "",
    val insurerToldOn: Day? = null,
    /** The timeline entry made when it was fitted. After photos live there. */
    val entryId: String? = null,
    /** The timeline note holding the before photos. */
    val beforeEntryId: String? = null,
    val createdAt: Long = 0,
)

@Serializable
@Entity(
    tableName = "mod_part",
    foreignKeys = [ForeignKey(Mod::class, ["id"], ["modId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("modId")],
)
data class ModPart(
    @PrimaryKey val id: String,
    val modId: String,
    val name: String,
    val link: String = "",
    val pricePence: Int? = null,
    val bought: Boolean = false,
)

/** The owner's own wording for a code, used when the app has no checked meaning. */
@Serializable
@Entity(tableName = "code_meaning")
data class CodeNote(@PrimaryKey val code: String, val meaning: String, val source: String)

/** Remembers which notifications have gone out. Not exported. */
@Entity(tableName = "sent_reminder")
data class SentReminder(@PrimaryKey val key: String, val sentOn: LocalDate)

data class FullEntry(
    @Embedded val entry: Entry,
    @Relation(parentColumn = "id", entityColumn = "entryId") val fault: FaultDetail? = null,
    @Relation(parentColumn = "id", entityColumn = "entryId") val oil: OilDetail? = null,
    @Relation(parentColumn = "id", entityColumn = "entryId") val fuel: FuelDetail? = null,
    @Relation(parentColumn = "id", entityColumn = "entryId") val service: ServiceDetail? = null,
    @Relation(parentColumn = "id", entityColumn = "entryId") val symptom: SymptomDetail? = null,
    @Relation(parentColumn = "id", entityColumn = "entryId") val renewal: RenewalDetail? = null,
    @Relation(parentColumn = "id", entityColumn = "entryId") val shift: ShiftDetail? = null,
    @Relation(parentColumn = "id", entityColumn = "entryId") val partEvent: PartEvent? = null,
    @Relation(parentColumn = "id", entityColumn = "entryId") val attachments: List<Attachment> = emptyList(),
    @Relation(parentColumn = "id", entityColumn = "entryId") val motItems: List<MotItem> = emptyList(),
)

val Attachment.isPicture get() = mimeType.startsWith("image/")
val Attachment.isVideo get() = mimeType.startsWith("video/")
