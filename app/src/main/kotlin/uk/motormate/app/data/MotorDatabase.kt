package uk.motormate.app.data

import androidx.room.AutoMigration
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Query
import androidx.room.RoomDatabase
import androidx.room.Transaction
import androidx.room.TypeConverters
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

/**
 * Changing any table means: raise the version, add an AutoMigration (Room writes the SQL by comparing
 * the saved schemas), and extend MigrationTest. There is deliberately no destructive fallback: a
 * missing migration crashes rather than wiping anyone's history.
 */
@Database(
    entities = [
        Vehicle::class, Entry::class, FaultDetail::class, OilDetail::class, FuelDetail::class, ServiceDetail::class,
        SymptomDetail::class, RenewalDetail::class, ShiftDetail::class, Part::class, PartEvent::class, Job::class,
        Spec::class, Link::class, Attachment::class, CodeNote::class, SentReminder::class, Cause::class, MotItem::class,
        ModBatch::class, Mod::class, ModPart::class,
    ],
    version = 5,
    autoMigrations = [AutoMigration(1, 2), AutoMigration(2, 3), AutoMigration(3, 4), AutoMigration(4, 5)],
)
@TypeConverters(Converters::class)
abstract class MotorDatabase : RoomDatabase() {
    abstract fun dao(): MotorDao

    companion object {
        const val NAME = "motormate.db"
    }
}

@Dao
interface MotorDao {
    @Query("SELECT * FROM vehicle ORDER BY archived, createdAt") fun vehicles(): Flow<List<Vehicle>>

    @Transaction
    @Query("SELECT * FROM entry WHERE vehicleId = :vehicleId ORDER BY date DESC, createdAt DESC")
    fun entries(vehicleId: String): Flow<List<FullEntry>>

    @Query("SELECT * FROM part WHERE vehicleId = :vehicleId ORDER BY name") fun parts(vehicleId: String): Flow<List<Part>>
    @Query("SELECT * FROM job WHERE vehicleId = :vehicleId ORDER BY createdAt") fun jobs(vehicleId: String): Flow<List<Job>>
    @Query("SELECT * FROM spec WHERE vehicleId = :vehicleId ORDER BY name") fun specs(vehicleId: String): Flow<List<Spec>>
    @Query("SELECT link.* FROM link JOIN entry ON entry.id = link.fromId WHERE entry.vehicleId = :vehicleId")
    fun links(vehicleId: String): Flow<List<Link>>
    @Query("SELECT * FROM code_meaning") fun codeNotes(): Flow<List<CodeNote>>
    @Query("SELECT * FROM cause WHERE vehicleId = :vehicleId ORDER BY createdAt") fun causes(vehicleId: String): Flow<List<Cause>>
    @Query("SELECT * FROM mod_batch WHERE vehicleId = :vehicleId ORDER BY createdAt") fun batches(vehicleId: String): Flow<List<ModBatch>>
    @Query("SELECT * FROM mod WHERE vehicleId = :vehicleId ORDER BY createdAt") fun mods(vehicleId: String): Flow<List<Mod>>
    @Query("SELECT mod_part.* FROM mod_part JOIN mod ON mod.id = mod_part.modId WHERE mod.vehicleId = :vehicleId ORDER BY mod_part.rowid")
    fun modParts(vehicleId: String): Flow<List<ModPart>>
    @Query("SELECT * FROM shift WHERE externalId = :externalId") suspend fun shiftByExternalId(externalId: String): ShiftDetail?
    @Query("SELECT COUNT(*) FROM service WHERE jobId = :jobId") suspend fun timesDone(jobId: String): Int
    @Query("SELECT * FROM entry WHERE id = :id") suspend fun entry(id: String): Entry?

    @Upsert suspend fun save(vararg vehicle: Vehicle)
    @Upsert suspend fun save(vararg entry: Entry)
    @Upsert suspend fun save(vararg detail: FaultDetail)
    @Upsert suspend fun save(vararg detail: OilDetail)
    @Upsert suspend fun save(vararg detail: FuelDetail)
    @Upsert suspend fun save(vararg detail: ServiceDetail)
    @Upsert suspend fun save(vararg detail: SymptomDetail)
    @Upsert suspend fun save(vararg detail: RenewalDetail)
    @Upsert suspend fun save(vararg detail: ShiftDetail)
    @Upsert suspend fun save(vararg part: Part)
    @Upsert suspend fun save(vararg event: PartEvent)
    @Upsert suspend fun save(vararg job: Job)
    @Upsert suspend fun save(vararg spec: Spec)
    @Upsert suspend fun save(vararg link: Link)
    @Upsert suspend fun save(vararg attachment: Attachment)
    @Upsert suspend fun save(vararg note: CodeNote)
    @Upsert suspend fun save(vararg reminder: SentReminder)
    @Upsert suspend fun save(vararg cause: Cause)
    @Upsert suspend fun save(vararg item: MotItem)
    @Upsert suspend fun save(vararg batch: ModBatch)
    @Upsert suspend fun save(vararg mod: Mod)
    @Upsert suspend fun save(vararg part: ModPart)

    @Query("DELETE FROM vehicle WHERE id = :id") suspend fun deleteVehicle(id: String)
    @Query("DELETE FROM entry WHERE id = :id") suspend fun deleteEntry(id: String)
    @Query("DELETE FROM part WHERE id = :id") suspend fun deletePart(id: String)
    @Query("DELETE FROM job WHERE id = :id") suspend fun deleteJob(id: String)
    @Query("DELETE FROM spec WHERE id = :id") suspend fun deleteSpec(id: String)
    @Query("DELETE FROM link WHERE id = :id") suspend fun deleteLink(id: String)
    @Query("DELETE FROM attachment WHERE id = :id") suspend fun deleteAttachment(id: String)
    @Query("DELETE FROM cause WHERE id = :id") suspend fun deleteCause(id: String)
    @Query("DELETE FROM mot_item WHERE entryId = :entryId AND id NOT IN (:keep)") suspend fun deleteMotItems(entryId: String, keep: List<String>)
    @Query("DELETE FROM mod_batch WHERE id = :id") suspend fun deleteBatch(id: String)
    @Query("DELETE FROM mod WHERE id = :id") suspend fun deleteMod(id: String)
    @Query("DELETE FROM mod_part WHERE modId = :modId AND id NOT IN (:keep)") suspend fun deleteModParts(modId: String, keep: List<String>)
    @Query("DELETE FROM code_meaning") suspend fun deleteCodeNotes()
    @Query("DELETE FROM vehicle") suspend fun deleteAllVehicles()

    @Query("SELECT * FROM sent_reminder") suspend fun sentReminders(): List<SentReminder>
    @Query("DELETE FROM sent_reminder WHERE `key` = :key") suspend fun forgetReminder(key: String)

    // Whole tables, for export.
    @Query("SELECT * FROM vehicle") suspend fun allVehicles(): List<Vehicle>
    @Query("SELECT * FROM entry") suspend fun allEntries(): List<Entry>
    @Query("SELECT * FROM fault") suspend fun allFaults(): List<FaultDetail>
    @Query("SELECT * FROM oil") suspend fun allOil(): List<OilDetail>
    @Query("SELECT * FROM fuel") suspend fun allFuel(): List<FuelDetail>
    @Query("SELECT * FROM service") suspend fun allServices(): List<ServiceDetail>
    @Query("SELECT * FROM symptom") suspend fun allSymptoms(): List<SymptomDetail>
    @Query("SELECT * FROM renewal") suspend fun allRenewals(): List<RenewalDetail>
    @Query("SELECT * FROM shift") suspend fun allShifts(): List<ShiftDetail>
    @Query("SELECT * FROM part") suspend fun allParts(): List<Part>
    @Query("SELECT * FROM part_event") suspend fun allPartEvents(): List<PartEvent>
    @Query("SELECT * FROM job") suspend fun allJobs(): List<Job>
    @Query("SELECT * FROM spec") suspend fun allSpecs(): List<Spec>
    @Query("SELECT * FROM link") suspend fun allLinks(): List<Link>
    @Query("SELECT * FROM attachment") suspend fun allAttachments(): List<Attachment>
    @Query("SELECT * FROM code_meaning") suspend fun allCodeNotes(): List<CodeNote>
    @Query("SELECT * FROM cause") suspend fun allCauses(): List<Cause>
    @Query("SELECT * FROM mot_item") suspend fun allMotItems(): List<MotItem>
    @Query("SELECT * FROM mod_batch") suspend fun allBatches(): List<ModBatch>
    @Query("SELECT * FROM mod") suspend fun allMods(): List<Mod>
    @Query("SELECT * FROM mod_part") suspend fun allModParts(): List<ModPart>
}
