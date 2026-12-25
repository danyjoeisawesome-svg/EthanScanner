package com.ethanscanner.app.core

import java.io.ByteArrayOutputStream
import java.io.OutputStream
import java.util.zip.DeflaterOutputStream

/**
 * Small streaming PDF writer. Pages go straight out as JPEG (Android's own PdfDocument stores
 * raw pixels, which makes scans far too big for insurer portals), with invisible searchable text on top.
 */
class PdfWriter(private val out: OutputStream) {
    class Jpeg(val bytes: ByteArray, val width: Int, val height: Int)
    data class Text(val x: Float, val y: Float, val size: Float, val text: String, val bold: Boolean = false, val right: Boolean = false)

    private var pos = 0L
    private val offsets = HashMap<Int, Long>()
    private var next = 5 // 1 catalog, 2 page tree, 3 and 4 fonts
    private val pages = mutableListOf<Int>()
    private val marks = mutableListOf<Pair<String, Int>>()

    init {
        raw("%PDF-1.5\n%\u00e2\u00e3\u00cf\u00d3\n")
        obj(3, "<</Type/Font/Subtype/Type1/BaseFont/Helvetica/Encoding/WinAnsiEncoding>>")
        obj(4, "<</Type/Font/Subtype/Type1/BaseFont/Helvetica-Bold/Encoding/WinAnsiEncoding>>")
    }

    val pageCount get() = pages.size

    /** Adds a named bookmark pointing at the next page to be written. */
    fun bookmark(title: String) { marks += title to pages.size }

    /** A scan, fitted to an A4 page (turned sideways for wide scans). [footer] is printed under it. */
    fun scan(jpeg: Jpeg, words: List<Word>, footer: String? = null) {
        val wide = jpeg.width > jpeg.height
        val pw = if (wide) A4_H else A4_W
        val ph = if (wide) A4_W else A4_H
        val bottom = if (footer != null) 24f else 0f
        val s = minOf(pw / jpeg.width, (ph - bottom) / jpeg.height)
        val iw = jpeg.width * s; val ih = jpeg.height * s
        val ox = (pw - iw) / 2; val oy = bottom + (ph - bottom - ih) / 2
        val img = next++
        begin(img)
        raw("<</Type/XObject/Subtype/Image/Width ${jpeg.width}/Height ${jpeg.height}/ColorSpace/DeviceRGB/BitsPerComponent 8/Filter/DCTDecode/Length ${jpeg.bytes.size}>>\nstream\n")
        bytes(jpeg.bytes); raw("\nendstream\nendobj\n")

        val c = StringBuilder("q ${n(iw)} 0 0 ${n(ih)} ${n(ox)} ${n(oy)} cm /I Do Q\n")
        if (words.isNotEmpty()) {
            c.append("BT 3 Tr\n")
            for (w in words) {
                val size = w.box.h * ih * 0.8f
                val natural = width(w.text, size)
                if (size < 1 || natural <= 0) continue
                val stretch = (w.box.w * iw / natural * 100).coerceIn(10f, 400f)
                c.append("/F1 ${n(size)} Tf ${n(stretch)} Tz 1 0 0 1 ${n(ox + w.box.x * iw)} ${n(oy + (1 - w.box.y - w.box.h * 0.82f) * ih)} Tm (${esc(w.text + " ")}) Tj\n")
            }
            c.append("ET\n")
        }
        if (footer != null) c.append("BT 0 Tr 100 Tz /F1 8 Tf 0.35 g 1 0 0 1 ${n((pw - width(footer, 8f)) / 2)} 9 Tm (${esc(footer)}) Tj ET\n")
        page(pw, ph, c.toString(), "/XObject<</I $img 0 R>>")
    }

    /** A typed A4 page. Coordinates run from the top-left. [lines] are horizontal rules: x1, x2, y. */
    fun typed(texts: List<Text>, lines: List<Triple<Float, Float, Float>> = emptyList()) {
        val c = StringBuilder("0.75 G 0.6 w\n")
        lines.forEach { (a, b, y) -> c.append("${n(a)} ${n(A4_H - y)} m ${n(b)} ${n(A4_H - y)} l S\n") }
        c.append("BT 0 g\n")
        texts.forEach { t ->
            val x = if (t.right) t.x - width(t.text, t.size, t.bold) else t.x
            c.append("/F${if (t.bold) 2 else 1} ${n(t.size)} Tf 1 0 0 1 ${n(x)} ${n(A4_H - t.y)} Tm (${esc(t.text)}) Tj\n")
        }
        c.append("ET\n")
        page(A4_W, A4_H, c.toString(), "")
    }

    fun finish() {
        var outline = ""
        if (marks.isNotEmpty()) {
            val root = next++
            val ids = marks.map { next++ }
            obj(root, "<</Type/Outlines/First ${ids.first()} 0 R/Last ${ids.last()} 0 R/Count ${ids.size}>>")
            marks.forEachIndexed { i, (title, page) ->
                val link = (if (i > 0) "/Prev ${ids[i - 1]} 0 R" else "") + (if (i < ids.lastIndex) "/Next ${ids[i + 1]} 0 R" else "")
                obj(ids[i], "<</Title(${esc(title)})/Parent $root 0 R$link/Dest[${pages[page.coerceAtMost(pages.lastIndex)]} 0 R/Fit]>>")
            }
            outline = "/Outlines $root 0 R/PageMode/UseOutlines"
        }
        obj(1, "<</Type/Catalog/Pages 2 0 R$outline>>")
        obj(2, "<</Type/Pages/Count ${pages.size}/Kids[${pages.joinToString(" ") { "$it 0 R" }}]>>")
        val start = pos
        raw("xref\n0 $next\n0000000000 65535 f \n")
        for (i in 1 until next) raw(offsets.getValue(i).toString().padStart(10, '0') + " 00000 n \n")
        raw("trailer\n<</Size $next/Root 1 0 R>>\nstartxref\n$start\n%%EOF\n")
        out.flush()
    }

    private fun page(w: Float, h: Float, content: String, extra: String) {
        val z = ByteArrayOutputStream().also { b -> DeflaterOutputStream(b).use { it.write(content.toByteArray(Charsets.ISO_8859_1)) } }.toByteArray()
        val cid = next++; val pid = next++
        begin(cid); raw("<</Filter/FlateDecode/Length ${z.size}>>\nstream\n"); bytes(z); raw("\nendstream\nendobj\n")
        obj(pid, "<</Type/Page/Parent 2 0 R/MediaBox[0 0 ${n(w)} ${n(h)}]/Contents $cid 0 R/Resources<</Font<</F1 3 0 R/F2 4 0 R>>$extra>>>>")
        pages += pid
    }

    private fun begin(id: Int) { offsets[id] = pos; raw("$id 0 obj\n") }
    private fun obj(id: Int, body: String) { begin(id); raw("$body\nendobj\n") }
    private fun raw(s: String) = bytes(s.toByteArray(Charsets.ISO_8859_1))
    private fun bytes(b: ByteArray) { out.write(b); pos += b.size }

    companion object {
        const val A4_W = 595.28f
        const val A4_H = 841.89f
        private fun n(f: Float) = String.format(java.util.Locale.ROOT, "%.2f", f)

        /** The built-in PDF fonts have no rupee sign and no Indian scripts. */
        fun latin(s: String) = s.replace("₹", "Rs. ").replace('–', '-').replace('—', '-').replace('’', '\'').replace('‘', '\'')
            .replace('“', '"').replace('”', '"').map { if (it.code in 32..126 || it.code in 160..255) it else '?' }.joinToString("")

        private fun esc(s: String) = latin(s).replace("\\", "\\\\").replace("(", "\\(").replace(")", "\\)")

        private val widths = intArrayOf(278, 278, 355, 556, 556, 889, 667, 191, 333, 333, 389, 584, 278, 333, 278, 278,
            556, 556, 556, 556, 556, 556, 556, 556, 556, 556, 278, 278, 584, 584, 584, 556, 1015, 667, 667, 722, 722, 667, 611, 778,
            722, 278, 500, 667, 556, 833, 722, 778, 667, 778, 722, 667, 611, 722, 667, 944, 667, 667, 611, 278, 278, 278, 469, 556,
            333, 556, 556, 500, 556, 556, 278, 556, 556, 222, 222, 500, 222, 833, 556, 556, 556, 556, 333, 500, 278, 556, 500, 722,
            500, 500, 500, 334, 260, 334, 584)

        fun width(s: String, size: Float, bold: Boolean = false): Float =
            latin(s).sumOf { widths.getOrElse(it.code - 32) { 556 } } * size / 1000f * (if (bold) 1.06f else 1f)

        fun fit(s: String, size: Float, max: Float): String {
            val l = latin(s)
            if (width(l, size) <= max) return l
            var k = l.length
            while (k > 0 && width(l.take(k) + "...", size) > max) k--
            return l.take(k).trimEnd() + "..."
        }
    }
}
