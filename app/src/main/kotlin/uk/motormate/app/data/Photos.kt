package uk.motormate.app.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.max

/** Photos, sound clips and videos live in the app's private folder. Only their file names are in the database. */
@Singleton
class Photos @Inject constructor(@ApplicationContext private val context: Context) {
    val folder: File get() = File(context.filesDir, "photos").apply { mkdirs() }

    fun file(name: String) = File(folder, name)

    /** Copies a photo in, shrunk to a size that is still readable for receipts but keeps backups small. */
    suspend fun add(entryId: String, uri: Uri): Attachment = withContext(Dispatchers.IO) {
        val bitmap = ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, uri)) { decoder, info, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            val longest = max(info.size.width, info.size.height)
            if (longest > MAX_SIDE) decoder.setTargetSize(info.size.width * MAX_SIDE / longest, info.size.height * MAX_SIDE / longest)
        }
        val id = UUID.randomUUID().toString()
        val name = "$id.jpg"
        file(name).outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 85, it) }
        Attachment(id, entryId, name, "image/jpeg", System.currentTimeMillis())
    }

    /** Moves a finished recording in as it is. */
    suspend fun addClip(entryId: String, from: File, mimeType: String): Attachment = withContext(Dispatchers.IO) {
        if (!from.exists() || from.length() == 0L) throw java.io.IOException("empty clip")
        val id = UUID.randomUUID().toString()
        val name = "$id.${from.extension}"
        from.copyTo(file(name))
        from.delete()
        Attachment(id, entryId, name, mimeType, System.currentTimeMillis())
    }

    /** A place for the camera or microphone to write to until the result is kept. */
    fun newCapture(extension: String): File = File(File(context.cacheDir, "camera").apply { mkdirs() }, "${UUID.randomUUID()}.$extension")

    /** A finished document, ready to hand to another app. */
    fun sharedFile(name: String): File = File(File(context.cacheDir, "shared").apply { mkdirs() }, name.replace(Regex("[^A-Za-z0-9 ._-]"), " "))

    private companion object { const val MAX_SIDE = 2400 }
}
