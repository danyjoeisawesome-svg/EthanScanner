package com.ethanscanner.app.data

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.Context
import android.graphics.Bitmap
import com.ethanscanner.app.core.Box
import com.ethanscanner.app.core.Word
import java.nio.FloatBuffer
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** On-device OCR with the bundled PaddleOCR models: find lines of text, then read each one. */
class TextReader(private val context: Context) {
    private class Reader(val session: OrtSession, val chars: List<String>)
    /** [bend] is the line's own curve: how far its middle lies above or below [y] + [h] / 2, from its left end (-1) to its right end (1). */
    private class Line(val x: Float, val y: Float, val w: Float, val h: Float, val slope: Float, val bend: FloatArray) {
        fun drop(at: Float): Float { val t = (2 * (at - x) / w - 1).coerceIn(-1f, 1f); return bend[0] + t * (bend[1] + t * (bend[2] + t * bend[3])) }
    }
    private class ReadLine(val words: List<Word>, val sure: Float)

    private val env = OrtEnvironment.getEnvironment()
    private val finder by lazy { session("detect") }
    private val main by lazy { reader("read") }
    private val hindi by lazy { reader("hindi") } // only loaded when a page needs it

    private fun session(name: String): OrtSession = OrtSession.SessionOptions().use { o ->
        o.setIntraOpNumThreads(min(4, Runtime.getRuntime().availableProcessors()))
        env.createSession(context.assets.open("ocr/$name.onnx").use { it.readBytes() }, o)
    }
    private fun reader(name: String) = Reader(session(name),
        // Model output is: blank, the dictionary, then space.
        listOf("") + context.assets.open("ocr/$name.txt").use { it.readBytes().decodeToString() }.split("\n") + " ")

    @Synchronized
    fun read(page: Bitmap): List<Word> {
        val w = page.width; val h = page.height
        val px = IntArray(w * h); page.getPixels(px, 0, w, 0, 0, w, h)
        return lines(page).flatMap { line ->
            val strip = strip(px, w, h, line)
            val first = recognise(main, strip, line, w, h)
            if (first.sure >= 0.75f) return@flatMap first.words
            // The main model has no Hindi letters, so it is unsure on them. Keep whichever model is surer.
            val second = recognise(hindi, strip, line, w, h)
            val best = if (second.sure > first.sure) second else first
            if (best.sure >= 0.5f) best.words else emptyList()
        }
    }

    /** Typical slope of the long lines of print, or 0 when there are too few to tell. */
    @Synchronized
    fun tilt(page: Bitmap): Float {
        val s = lines(page).filter { it.w > 5 * it.h }.map { it.slope }.sorted()
        return if (s.size < 3) 0f else s[s.size / 2]
    }

    private fun lines(page: Bitmap): List<Line> {
        val s = min(1f, 1600f / max(page.width, page.height))
        fun fit(v: Int) = max(32, (v * s / 32).roundToInt() * 32)
        val w = fit(page.width); val h = fit(page.height)
        val px = IntArray(w * h)
        Bitmap.createScaledBitmap(page, w, h, true).getPixels(px, 0, w, 0, 0, w, h)
        val input = FloatBuffer.allocate(3 * w * h)
        // Blue, green, red, as the model was trained.
        for ((c, mean, std) in listOf(Triple(0, 0.485f, 0.229f), Triple(8, 0.456f, 0.224f), Triple(16, 0.406f, 0.225f)))
            for (p in px) input.put((((p shr c) and 255) / 255f - mean) / std)
        input.rewind()
        val prob = FloatArray(w * h)
        run(finder, input, longArrayOf(1, 3, h.toLong(), w.toLong())) { out, _ -> out.get(prob) }

        val kx = page.width.toFloat() / w; val ky = page.height.toFloat() / h
        val seen = BooleanArray(prob.size); val queue = IntArray(prob.size)
        val found = mutableListOf<Line>()
        for (start in prob.indices) {
            if (seen[start] || prob[start] <= 0.2f) continue
            var n = 1; var i = 0; queue[0] = start; seen[start] = true
            var score = 0.0; var x0 = w; var x1 = 0; var y0 = h; var y1 = 0
            var sx = 0.0; var sy = 0.0; var sxx = 0.0; var sxy = 0.0
            while (i < n) {
                val at = queue[i++]; val x = at % w; val y = at / w
                score += prob[at]; x0 = min(x0, x); x1 = max(x1, x); y0 = min(y0, y); y1 = max(y1, y)
                sx += x; sy += y; sxx += x.toDouble() * x; sxy += x.toDouble() * y
                for (yy in max(0, y - 1)..min(h - 1, y + 1)) for (xx in max(0, x - 1)..min(w - 1, x + 1)) {
                    val j = yy * w + xx
                    if (!seen[j] && prob[j] > 0.2f) { seen[j] = true; queue[n++] = j }
                }
            }
            val bw = x1 - x0 + 1; val bh = y1 - y0 + 1
            if (n < 12 || min(bw, bh) < 3 || score / n < 0.4) continue
            val spread = sxx - sx * sx / n
            val slope = if (bw > 3 * bh && spread > 0) ((sxy - sx * sy / n) / spread).toFloat() else 0f
            val mid = (x0 + x1) / 2f
            // Paper in a pile or a book curves, so a long line is followed along its curve and not only its slope.
            val half = max(1f, bw / 2f)
            fun distances(b: FloatArray) = FloatArray(n) { k -> val t = (queue[k] % w - mid) / half; queue[k] / w - (b[0] + t * (b[1] + t * (b[2] + t * b[3]))) }.also { it.sort() }
            fun FloatArray.spread(skip: Int) = this[n - 1 - skip] - this[skip] + 1
            var bend = floatArrayOf((sy / n).toFloat(), slope * half, 0f, 0f); var off = distances(bend); var stray = 0
            if (bw > 60 && bw > 4 * bh) {
                // Straight print reads best as a straight line, so the curve must fit clearly better.
                val c = curve(queue, n, w, mid, half); val d = distances(c)
                if (off.spread(n / 100) > 1.2f * d.spread(n / 100)) { bend = c; off = d; stray = n / 100 } // a few loose dots must not make the line taller
            }
            val lo = off[stray]; val th = off.spread(stray)
            val grow = bw * th * 1.4f / (2 * (bw + th)) // the model marks only the core of each line
            // The curve is kept for the line's full width, a little wider than the marked core.
            val wide = 1 + grow / half; var stretch = 1f
            for (k in 1..3) { stretch *= wide; bend[k] *= stretch }
            val top = bend[0] + lo - grow; bend[0] = 0f
            for (k in 0..3) bend[k] *= ky
            found += Line((x0 - grow) * kx, top * ky, (bw + 2 * grow) * kx, (th + 2 * grow) * ky, slope * ky / kx, bend)
        }
        return found.sortedBy { it.y }
    }

    /** The smooth curve (up to an S shape) that runs closest to all the marked points of one line. */
    private fun curve(at: IntArray, n: Int, w: Int, mid: Float, half: Float): FloatArray {
        val m = Array(4) { DoubleArray(5) }; val pow = DoubleArray(7)
        for (k in 0 until n) {
            val t = ((at[k] % w - mid) / half).toDouble(); val y = (at[k] / w).toDouble()
            var p = 1.0; for (i in 0..6) { pow[i] = p; p *= t }
            for (i in 0..3) { for (j in 0..3) m[i][j] += pow[i + j]; m[i][4] += pow[i] * y }
        }
        for (i in 0..3) {
            val best = (i..3).maxBy { kotlin.math.abs(m[it][i]) }; val r = m[i]; m[i] = m[best]; m[best] = r
            for (j in 0..3) if (j != i) { val f = m[j][i] / m[i][i]; for (k in i..4) m[j][k] -= f * m[i][k] }
        }
        return FloatArray(4) { (m[it][4] / m[it][it]).toFloat() }
    }

    /** The line, straightened and scaled to the 48-pixel height the reader expects. */
    private fun strip(px: IntArray, w: Int, h: Int, l: Line): FloatBuffer {
        val sw = (48 * l.w / l.h).roundToInt().coerceIn(16, 3200)
        val out = FloatArray(3 * 48 * sw)
        val drop = FloatArray(sw) { l.drop(l.x + (it + 0.5f) / sw * l.w) }
        for (y in 0 until 48) for (x in 0 until sw) {
            val u = (x + 0.5f) / sw * l.w
            val fx = (l.x + u).coerceIn(0f, w - 1f)
            val fy = (l.y + (y + 0.5f) / 48 * l.h + drop[x]).coerceIn(0f, h - 1f)
            val ix = fx.toInt(); val iy = fy.toInt(); val ax = fx - ix; val ay = fy - iy
            val jx = min(ix + 1, w - 1); val jy = min(iy + 1, h - 1)
            val a = px[iy * w + ix]; val b = px[iy * w + jx]; val c = px[jy * w + ix]; val d = px[jy * w + jx]
            for (ch in 0..2) {
                fun v(p: Int) = ((p shr (8 * ch)) and 255).toFloat()
                val mix = (v(a) * (1 - ax) + v(b) * ax) * (1 - ay) + (v(c) * (1 - ax) + v(d) * ax) * ay
                out[(ch * 48 + y) * sw + x] = mix / 127.5f - 1
            }
        }
        return FloatBuffer.wrap(out)
    }

    private fun recognise(r: Reader, strip: FloatBuffer, l: Line, w: Int, h: Int): ReadLine {
        strip.rewind()
        val sw = strip.capacity() / 144
        return run(r.session, strip, longArrayOf(1, 3, 48, sw.toLong())) { out, shape ->
            val steps = shape[1].toInt(); val classes = shape[2].toInt()
            val row = FloatArray(classes)
            val words = mutableListOf<Word>()
            var text = StringBuilder(); var from = 0; var to = 0
            var sum = 0f; var count = 0; var before = 0
            fun end() {
                if (text.isEmpty()) return
                val x = l.x + max(0f, from - 0.5f) / steps * l.w
                val x2 = l.x + min(steps.toFloat(), to + 1.5f) / steps * l.w
                val y = l.y + l.drop((x + x2) / 2)
                val bx = (x / w).coerceIn(0f, 1f); val by = (y / h).coerceIn(0f, 1f)
                words += Word(text.toString(), Box(bx, by, (x2 / w).coerceIn(bx, 1f) - bx, ((y + l.h) / h).coerceIn(by, 1f) - by))
                text = StringBuilder()
            }
            for (t in 0 until steps) {
                out.get(row)
                var k = 0
                for (c in 1 until classes) if (row[c] > row[k]) k = c
                if (k != 0 && k != before) {
                    sum += row[k]; count++
                    val s = r.chars.getOrElse(k) { "" }
                    if (s.isBlank()) end() else { if (text.isEmpty()) from = t; text.append(s); to = t }
                } else if (k != 0 && text.isNotEmpty()) to = t
                before = k
            }
            end()
            ReadLine(words, if (count == 0) 0f else sum / count)
        }
    }

    private fun <T> run(s: OrtSession, data: FloatBuffer, shape: LongArray, use: (FloatBuffer, LongArray) -> T): T =
        OnnxTensor.createTensor(env, data, shape).use { t ->
            s.run(mapOf(s.inputNames.first() to t)).use { r ->
                val o = r[0] as OnnxTensor
                use(o.floatBuffer, o.info.shape)
            }
        }
}
