package uk.motormate.app.data

import android.graphics.BitmapFactory
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import kotlin.coroutines.resume
import kotlin.math.abs

/** The text in a photo, read on the phone without sending it anywhere. Empty if there isn't any or it fails. */
suspend fun textIn(photo: File): String {
    val bitmap = withContext(Dispatchers.IO) { BitmapFactory.decodeFile(photo.path) } ?: throw IOException("unreadable photo")
    val reader = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
    try {
        return suspendCancellableCoroutine { next ->
            reader.process(InputImage.fromBitmap(bitmap, 0))
                .addOnSuccessListener { found ->
                    // Receipts print a label at one side and its number at the other, which come back as separate
                    // pieces. Joining pieces at the same height puts "Litres" back beside its number.
                    val pieces = found.textBlocks.flatMap { it.lines }.filter { it.boundingBox != null }.sortedBy { it.boundingBox!!.centerY() }
                    val rows = mutableListOf<MutableList<com.google.mlkit.vision.text.Text.Line>>()
                    pieces.forEach { p ->
                        val box = p.boundingBox!!
                        val row = rows.lastOrNull()?.takeIf { abs(it.last().boundingBox!!.centerY() - box.centerY()) < box.height() / 2 }
                        if (row != null) row += p else rows += mutableListOf(p)
                    }
                    next.resume(rows.joinToString("\n") { row -> row.sortedBy { it.boundingBox!!.left }.joinToString("  ") { it.text } })
                }
                .addOnFailureListener { next.resume("") }
        }
    } finally {
        reader.close()
    }
}
