package uk.motormate.app.data

import android.content.Context
import android.util.AtomicFile
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.json.Json
import uk.motormate.app.domain.Session
import java.io.File
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

/** The one job being done now, if any. AtomicFile never leaves a half-written file behind. */
@Singleton
class SessionStore @Inject constructor(@ApplicationContext context: Context) {
    private val file = AtomicFile(File(context.filesDir, "session.json"))
    private val json = Json { ignoreUnknownKeys = true }
    private val state = MutableStateFlow(load())
    val flow: StateFlow<Session?> = state

    @Synchronized
    fun save(session: Session?) {
        state.value = session
        if (session == null) return file.delete()
        val out = file.startWrite()
        try {
            out.write(json.encodeToString(Session.serializer(), session).encodeToByteArray())
            file.finishWrite(out)
        } catch (e: IOException) {
            file.failWrite(out)
            throw e
        }
    }

    private fun load(): Session? = try {
        json.decodeFromString(Session.serializer(), file.readFully().decodeToString())
    } catch (_: IOException) {
        null
    } catch (_: IllegalArgumentException) {
        null
    }
}
