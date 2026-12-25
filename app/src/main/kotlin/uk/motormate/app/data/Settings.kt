package uk.motormate.app.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

private val Context.store: DataStore<Preferences> by preferencesDataStore("settings")

enum class ThemeChoice(val label: String) { DARK("Dark"), LIGHT("Light"), SYSTEM("Match phone") }

data class Settings(
    val vehicleId: String? = null,
    val theme: ThemeChoice = ThemeChoice.DARK,
    val oilCheckEveryDays: Int = 14,
    val backupFolder: String? = null,
    val lastBackupAt: Long = 0,
    val lastChangeAt: Long = 0,
    /** The last folder copy's problem, in words, or null if it worked. */
    val backupProblem: String? = null,
)

@Singleton
class SettingsStore @Inject constructor(@ApplicationContext private val context: Context) {
    val flow: Flow<Settings> = context.store.data.map { p ->
        Settings(
            vehicleId = p[VEHICLE],
            theme = ThemeChoice.entries.firstOrNull { it.name == p[THEME] } ?: ThemeChoice.DARK,
            oilCheckEveryDays = p[OIL_DAYS] ?: 14,
            backupFolder = p[FOLDER],
            lastBackupAt = p[LAST_BACKUP] ?: 0,
            lastChangeAt = p[LAST_CHANGE] ?: 0,
            backupProblem = p[PROBLEM],
        )
    }

    suspend fun current() = flow.first()
    suspend fun selectVehicle(id: String) = edit { it[VEHICLE] = id }
    suspend fun theme(choice: ThemeChoice) = edit { it[THEME] = choice.name }
    suspend fun oilCheckEveryDays(days: Int) = edit { it[OIL_DAYS] = days }
    suspend fun backupFolder(uri: String) = edit { it[FOLDER] = uri; it.remove(PROBLEM) }
    suspend fun changed() = edit { it[LAST_CHANGE] = System.currentTimeMillis() }
    suspend fun backedUp(at: Long, problem: String?) = edit {
        if (problem == null) { it[LAST_BACKUP] = at; it.remove(PROBLEM) } else it[PROBLEM] = problem
    }

    private suspend fun edit(change: (androidx.datastore.preferences.core.MutablePreferences) -> Unit) {
        context.store.edit { change(it) }
    }

    private companion object {
        val VEHICLE = stringPreferencesKey("vehicle")
        val THEME = stringPreferencesKey("theme")
        val OIL_DAYS = intPreferencesKey("oilCheckDays")
        val FOLDER = stringPreferencesKey("backupFolder")
        val LAST_BACKUP = longPreferencesKey("lastBackup")
        val LAST_CHANGE = longPreferencesKey("lastChange")
        val PROBLEM = stringPreferencesKey("backupProblem")
    }
}
