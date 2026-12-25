package uk.motormate.app.pdf

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import androidx.core.content.res.ResourcesCompat
import androidx.core.graphics.withTranslation
import uk.motormate.app.R
import uk.motormate.app.domain.Doc
import java.io.File
import java.io.OutputStream
import kotlin.math.max

/**
 * Lays a [Doc] out on A4. Android measures a PDF page in points: 72 to an inch, so 595 by 842.
 * Text is drawn as text, so it stays sharp and can be searched.
 */
class PdfPrinter(private val context: Context, private val photo: (String) -> File) {
    private val regular = ResourcesCompat.getFont(context, R.font.barlow_regular)!!
    private val bold = ResourcesCompat.getFont(context, R.font.barlow_semibold)!!
    private val condensed = ResourcesCompat.getFont(context, R.font.barlow_condensed_semibold)!!

    /** [onePage] shrinks the text until it fits on a single sheet, then drops what still doesn't fit. */
    fun print(doc: Doc, out: OutputStream, onePage: Boolean = false) {
        val pages = arrange(doc, onePage)
        val pdf = PdfDocument()
        try {
            pages.forEachIndexed { i, page ->
                val sheet = pdf.startPage(PdfDocument.PageInfo.Builder(WIDTH, HEIGHT, i + 1).create())
                draw(sheet.canvas, doc, page, i, pages.size)
                pdf.finishPage(sheet)
            }
            pdf.writeTo(out)
        } finally {
            pdf.close()
        }
    }

    /** The same pages as pictures, for checking. */
    fun preview(doc: Doc, onePage: Boolean = false, scale: Int = 2): List<Bitmap> {
        val pages = arrange(doc, onePage)
        return pages.mapIndexed { i, page ->
            Bitmap.createBitmap(WIDTH * scale, HEIGHT * scale, Bitmap.Config.ARGB_8888).also {
                val canvas = Canvas(it)
                canvas.drawColor(Color.WHITE)
                canvas.scale(scale.toFloat(), scale.toFloat())
                draw(canvas, doc, page, i, pages.size)
            }
        }
    }

    private class Piece(val height: Float, val keepWithNext: Boolean = false, val draw: (Canvas) -> Unit)

    private fun arrange(doc: Doc, onePage: Boolean): List<List<Piece>> {
        if (!onePage) return paginate(pieces(doc, 1f))
        for (scale in listOf(1f, .92f, .85f, .78f)) {
            val pages = paginate(pieces(doc, scale))
            if (pages.size == 1 || scale == .78f) return pages.take(1)
        }
        error("unreachable")
    }

    private fun paginate(pieces: List<Piece>): List<List<Piece>> {
        val room = HEIGHT - MARGIN * 2 - FOOT
        val pages = mutableListOf(mutableListOf<Piece>())
        var used = 0f
        pieces.forEachIndexed { i, p ->
            // A heading at the foot of a page, with its first line over the leaf, reads badly.
            val need = p.height + if (p.keepWithNext) pieces.getOrNull(i + 1)?.height ?: 0f else 0f
            if (used + need > room && pages.last().isNotEmpty()) {
                pages += mutableListOf<Piece>()
                used = 0f
            }
            pages.last() += p
            used += p.height
        }
        return pages
    }

    private fun draw(canvas: Canvas, doc: Doc, page: List<Piece>, number: Int, of: Int) {
        var y = MARGIN
        page.forEach { p ->
            canvas.withTranslation(MARGIN, y) { p.draw(this) }
            y += p.height
        }
        val foot = doc.footer + if (of > 1) "  Page ${number + 1} of $of" else ""
        val text = text(foot, paint(8f, regular, FADED), INNER)
        canvas.withTranslation(MARGIN, HEIGHT - MARGIN - text.height + 8) { text.draw(this) }
    }

    private fun pieces(doc: Doc, scale: Float): List<Piece> {
        val out = mutableListOf<Piece>()
        fun lines(value: String, p: TextPaint, before: Float = 0f, after: Float = 3f, keep: Boolean = false) {
            val t = text(value, p, INNER)
            out += Piece(before + t.height + after, keep) { c -> c.withTranslation(0f, before) { t.draw(this) } }
        }
        lines(doc.title, paint(25f * scale, condensed), after = 1f)
        lines(doc.subtitle, paint(10.5f * scale, regular, FADED), after = 6f)
        out += Piece(6f) { c -> c.drawLine(0f, 0f, INNER.toFloat(), 0f, line(MARGIN_RED, 1.5f)) }

        val body = paint(10.5f * scale, regular)
        val strong = paint(10.5f * scale, bold)
        doc.blocks.forEach { b ->
            when (b) {
                is Doc.Heading -> lines(b.text, paint(15f * scale, condensed), before = 9f * scale, after = 3f, keep = true)
                is Doc.Para -> lines(b.text, if (b.faded) paint(9.5f * scale, regular, FADED) else body, after = 4f * scale, keep = b.keepWithNext)
                is Doc.Table -> table(b, out, body, paint(9f * scale, bold, FADED), scale)
                is Doc.Bars -> {
                    val most = max(1, b.bars.maxOf { it.value })
                    b.bars.forEach { bar ->
                        val label = text(bar.label, paint(9.5f * scale, regular, FADED), INNER)
                        val value = text(bar.text, strong, 140)
                        val tall = max(14f * scale, value.height.toFloat())
                        out += Piece(label.height + tall + 5f) { c ->
                            label.draw(c)
                            val length = max(3f, (INNER - 150f) * bar.value / most)
                            val box = RectF(0f, label.height + 1f, length, label.height + tall - 1f)
                            if (bar.open) c.drawRect(box, line(AMBER, 1.2f)) else c.drawRect(box, fill(AMBER))
                            c.withTranslation(length + 7f, label.height + (tall - value.height) / 2) { value.draw(this) }
                        }
                    }
                }
                is Doc.Pictures -> b.fileNames.chunked(b.across).forEach { row ->
                    val w = (INNER - 8f * (b.across - 1)) / b.across
                    // Receipts are tall, so two to a row get more height to stay readable.
                    val h = if (b.across < 3) w * 1.35f else w
                    out += Piece(h + 8f) { c ->
                        row.forEachIndexed { i, name -> picture(c, photo(name), RectF(i * (w + 8f), 0f, i * (w + 8f) + w, h)) }
                    }
                }
            }
        }
        return out
    }

    private fun table(b: Doc.Table, out: MutableList<Piece>, body: TextPaint, head: TextPaint, scale: Float) {
        val gap = 10f
        val total = b.weights.sum()
        val widths = b.weights.map { ((INNER - gap * (b.weights.size - 1)) * it / total) }
        val lefts = widths.runningFold(0f) { x, w -> x + w + gap }
        fun row(cells: List<String>, p: TextPaint, keep: Boolean) {
            val texts = cells.mapIndexed { i, t -> text(t, p, widths[i].toInt()) }
            val h = texts.maxOf { it.height } + 6f * scale
            out += Piece(h, keep) { c ->
                texts.forEachIndexed { i, t -> c.withTranslation(lefts[i], 2f) { t.draw(this) } }
                c.drawLine(0f, h - 1f, INNER.toFloat(), h - 1f, line(RULE, .6f))
            }
        }
        row(b.header, head, true)
        b.rows.forEach { row(it, body, false) }
    }

    private fun picture(c: Canvas, file: File, box: RectF) {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, bounds)
        var sample = 1
        while (max(bounds.outWidth, bounds.outHeight) / (sample * 2) >= 1000) sample *= 2
        val image = BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = sample })
        if (image == null) {
            c.drawRect(box, line(RULE, 1f))
            return
        }
        val fit = minOf(box.width() / image.width, box.height() / image.height)
        c.drawBitmap(image, null, RectF(box.left, box.top, box.left + image.width * fit, box.top + image.height * fit), Paint(Paint.FILTER_BITMAP_FLAG))
    }

    private fun text(value: String, p: TextPaint, width: Int): StaticLayout =
        StaticLayout.Builder.obtain(value, 0, value.length, p, width).setAlignment(Layout.Alignment.ALIGN_NORMAL).setIncludePad(false).build()

    private fun paint(size: Float, face: Typeface, ink: Int = INK) = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = size; typeface = face; color = ink }
    private fun line(ink: Int, width: Float) = Paint().apply { color = ink; strokeWidth = width; style = Paint.Style.STROKE }
    private fun fill(ink: Int) = Paint().apply { color = ink }

    private companion object {
        const val WIDTH = 595
        const val HEIGHT = 842
        const val MARGIN = 42f
        const val FOOT = 14f
        const val INNER = 511
        const val INK = 0xFF1D2426.toInt()
        const val FADED = 0xFF586160.toInt()
        const val RULE = 0xFFCBC2AC.toInt()
        const val AMBER = 0xFFE09A35.toInt()
        const val MARGIN_RED = 0xFFC9776C.toInt()
    }
}
