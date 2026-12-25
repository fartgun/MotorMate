package uk.motormate.app.ui

import android.content.Context
import android.content.ClipData
import android.content.Intent
import androidx.core.content.FileProvider
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import uk.motormate.app.backup.Backup
import uk.motormate.app.backup.BadBackup
import uk.motormate.app.backup.Loaded
import uk.motormate.app.data.Attachment
import uk.motormate.app.domain.Doc
import uk.motormate.app.pdf.PdfPrinter
import uk.motormate.app.data.FullEntry
import uk.motormate.app.data.Garage
import uk.motormate.app.data.Photos
import uk.motormate.app.data.Settings
import uk.motormate.app.data.SettingsStore
import uk.motormate.app.data.SessionStore
import uk.motormate.app.domain.Session
import uk.motormate.app.domain.FinishForm
import uk.motormate.app.data.ThemeChoice
import uk.motormate.app.data.Vehicle
import uk.motormate.app.data.textIn
import uk.motormate.app.domain.CarView
import uk.motormate.core.EntryType
import uk.motormate.core.CarMilesFile
import uk.motormate.core.NotAPriceFile
import uk.motormate.core.NotAShiftFile
import uk.motormate.core.Place
import uk.motormate.core.PriceFile
import uk.motormate.core.PumpReading
import uk.motormate.core.PumpText
import uk.motormate.core.uk
import java.io.File
import java.time.LocalDate
import javax.inject.Inject

sealed interface UiState {
    data object Loading : UiState
    data class Ready(val car: CarView?, val vehicles: List<Vehicle>, val settings: Settings) : UiState
}

/** Holds what the screens show. It outlives rotation; the screens themselves are thrown away and redrawn. */
@HiltViewModel
class AppViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    val garage: Garage,
    val photos: Photos,
    private val settings: SettingsStore,
    private val backup: Backup,
    private val sessions: SessionStore,
) : ViewModel() {
    val state: StateFlow<UiState> = combine(garage.current, garage.vehicles, settings.flow) { car, all, s -> UiState.Ready(car, all, s) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), UiState.Loading)

    private val messageChannel = Channel<String>(Channel.BUFFERED)
    val messages = messageChannel.receiveAsFlow()

    /** An import that has been read and is waiting for the owner to say what to do with it. */
    val pendingImport = MutableStateFlow<Loaded?>(null)

    fun say(text: String) { messageChannel.trySend(text) }

    /** Runs a change and reports any failure in words, instead of crashing or failing silently. */
    fun act(done: String? = null, then: () -> Unit = {}, block: suspend () -> Unit) {
        viewModelScope.launch {
            try {
                block()
                then()
                done?.let(::say)
            } catch (e: BadBackup) {
                say(e.message!!)
            } catch (e: NotAShiftFile) {
                say(e.message!!)
            } catch (e: NotAPriceFile) {
                say(e.message!!)
            } catch (_: java.io.IOException) {
                say("The file couldn't be read or written.")
            } catch (_: android.database.sqlite.SQLiteException) {
                say("That couldn't be saved, so nothing was changed.")
            }
        }
    }

    fun select(vehicle: Vehicle) = act { settings.selectVehicle(vehicle.id) }
    fun saveVehicle(vehicle: Vehicle, select: Boolean, then: () -> Unit) = act(then = then) {
        garage.save(vehicle)
        if (select) settings.selectVehicle(vehicle.id)
    }
    fun theme(choice: ThemeChoice) = act { settings.theme(choice) }
    fun oilCheckEvery(days: Int) = act { settings.oilCheckEveryDays(days) }

    fun saveEntry(full: FullEntry, part: uk.motormate.app.data.Part?, removed: List<Attachment>, then: () -> Unit) =
        act(then = then) { garage.save(full, part, removed) }
    fun deleteEntry(full: FullEntry, then: () -> Unit) = act("Deleted", then) { garage.delete(full) }

    fun addPhoto(entryId: String, uri: Uri, added: (Attachment) -> Unit) = act { added(photos.add(entryId, uri)) }

    fun exportTo(uri: Uri) = act("Export saved") {
        withContext(Dispatchers.IO) { context.contentResolver.openOutputStream(uri, "wt") ?: throw java.io.IOException() }.let { backup.export(it) }
    }

    fun readImport(uri: Uri) = act {
        pendingImport.value = withContext(Dispatchers.IO) { context.contentResolver.openInputStream(uri) ?: throw java.io.IOException() }.use { backup.load(it) }
    }

    fun localCopies(): List<File> = backup.localCopies()
    fun readCopy(file: File) = act { pendingImport.value = withContext(Dispatchers.IO) { file.inputStream() }.use { backup.load(it) } }

    fun deleteVehicle(vehicle: Vehicle) = act("Deleted") { garage.delete(vehicle) }

    fun applyImport(replace: Boolean) {
        val loaded = pendingImport.value ?: return
        pendingImport.value = null
        act("Import finished") { backup.apply(loaded, replace) }
    }

    fun chooseBackupFolder(uri: Uri) = act {
        // Without this, access to the folder would end when the phone restarts.
        context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        settings.backupFolder(uri.toString())
        say(backup.runAutomatic(force = true) ?: "Backed up")
    }

    fun backUpNow() = act { say(backup.runAutomatic(force = true) ?: "Backed up") }

    fun importShifts(uri: Uri, car: CarView) = act {
        val text = withContext(Dispatchers.IO) {
            (context.contentResolver.openInputStream(uri) ?: throw java.io.IOException()).use { it.readBytes().decodeToString() }
        }
        val found = CarMilesFile.read(text, LocalDate.now())
        val owned = car.entries.filter { it.entry.type == EntryType.PURCHASE }.minOfOrNull { it.entry.date }
        val r = garage.importShifts(car.vehicle.id, found, owned)
        val bits = listOfNotNull(
            "${r.added} added", "${r.updated} updated",
            if (r.outsideOwnership > 0) "${r.outsideOwnership} left out from before ${owned!!.uk()}, when you bought this car" else null,
            if (r.noMiles > 0) "${r.noMiles} couldn't be used" else null,
        )
        say("Shifts: " + bits.joinToString(", ") + ".")
    }

    fun readPump(entryId: String, uri: Uri, done: (Attachment, PumpReading) -> Unit) = act {
        val photo = photos.add(entryId, uri)
        done(photo, PumpText.read(textIn(photos.file(photo.fileName))))
    }

    val session: StateFlow<Session?> = sessions.flow

    /** Changes the job in progress and saves it straight away. */
    fun session(change: (Session) -> Session?) = act { sessions.flow.value?.let { sessions.save(change(it)) } }
    fun start(session: Session) = act { sessions.save(session) }
    fun stepPhoto(stepId: String, uri: Uri) = act {
        val s = sessions.flow.value ?: return@act
        val photo = photos.add(s.id, uri)
        sessions.flow.value?.let { now -> sessions.save(now.change(stepId) { it.copy(photos = it.photos + photo) }) }
    }
    fun finish(done: FinishForm.Result.Ready, then: () -> Unit) = act("Written to the timeline", then) {
        garage.finish(done)
        sessions.save(null)
    }

    /** The price file last picked. It's public data that goes stale, so it stays out of backups. */
    val prices = MutableStateFlow<PriceFile?>(null)
    private val pricesFile get() = File(context.filesDir, "fuel-prices.csv")

    fun loadPrices() {
        if (prices.value == null && pricesFile.exists()) act { prices.value = withContext(Dispatchers.IO) { pricesFile.reader().use(PriceFile::read) } }
    }

    fun readPrices(uri: Uri) = act {
        val file = withContext(Dispatchers.IO) {
            val copy = File(context.cacheDir, "prices.tmp")
            (context.contentResolver.openInputStream(uri) ?: throw java.io.IOException()).use { i -> copy.outputStream().use { i.copyTo(it) } }
            // Checked before it replaces the one that works.
            copy.reader().use(PriceFile::read).also { copy.copyTo(pricesFile, overwrite = true); copy.delete() }
        }
        prices.value = file
        say("${file.stations.size} forecourts loaded")
    }

    /** Asks Android roughly where the phone is, once. Nothing is stored or sent. */
    @android.annotation.SuppressLint("MissingPermission")
    fun whereAmI(found: (Place) -> Unit) {
        val m = context.getSystemService(android.location.LocationManager::class.java)
        val by = listOf(android.location.LocationManager.FUSED_PROVIDER, android.location.LocationManager.NETWORK_PROVIDER, android.location.LocationManager.GPS_PROVIDER)
            .firstOrNull { it in m.allProviders && m.isProviderEnabled(it) }
        if (by == null) return say("Location is turned off on this phone. Type a postcode instead.")
        try {
            m.getCurrentLocation(by, null, context.mainExecutor) { at ->
                if (at == null) say("The phone couldn't work out where it is. Type a postcode instead.") else found(Place(at.latitude, at.longitude))
            }
        } catch (_: SecurityException) {
            say("MotorMate isn't allowed to see where you are. Type a postcode instead.")
        }
    }

    fun openLink(url: String) = try {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (_: android.content.ActivityNotFoundException) {
        say("There's no app on this phone to open that.")
    }

    fun addClip(entryId: String, file: File, mimeType: String, added: (Attachment) -> Unit) = act { added(photos.addClip(entryId, file, mimeType)) }

    fun newCapture(extension: String): File = photos.newCapture(extension)

    /** Makes a PDF and hands it to whichever app the owner picks: print, email, WhatsApp or save to Drive. */
    fun sharePdf(name: String, doc: Doc, onePage: Boolean = false) = act {
        val file = withContext(Dispatchers.IO) {
            photos.sharedFile("$name.pdf").also { f -> f.outputStream().use { PdfPrinter(context, photos::file).print(doc, it, onePage) } }
        }
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
        val send = Intent(Intent.ACTION_SEND).setType("application/pdf").putExtra(Intent.EXTRA_STREAM, uri)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        send.clipData = ClipData.newRawUri(name, uri)
        context.startActivity(Intent.createChooser(send, name).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}
