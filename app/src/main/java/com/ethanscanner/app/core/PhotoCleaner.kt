package com.ethanscanner.app.core

import kotlin.math.hypot
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** Removes shadows and yellow light, whitens paper and strengthens ink. Works on ARGB pixels. */
object PhotoCleaner {

    fun clean(px: IntArray, w: Int, h: Int, look: Look): IntArray {
        if (look == Look.PHOTO) return px
        val hist = IntArray(256)
        val out = evenLight(px, w, h, hist)

        // Pass 2: stretch so the darkest ink is black and near-white paper is pure white.
        val black = percentile(hist, if (look == Look.FADED) 0.02 else 0.005)
        val white = if (look == Look.FADED) 238 else 226
        val lo = min(black, if (look == Look.FADED) 190 else 110)
        val curve = IntArray(256) { v ->
            val t = ((v - lo).toFloat() / (white - lo)).coerceIn(0f, 1f)
            val s = when (look) {
                Look.TEXT -> smooth((t - 0.42f) / 0.3f)
                Look.FADED -> smooth((t - 0.35f) / 0.5f)
                else -> t
            }
            (s * 255 + 0.5f).toInt()
        }
        for (i in out.indices) {
            val rgb = out[i]
            out[i] = if (look == Look.CLEAN) {
                (255 shl 24) or (curve[(rgb shr 16) and 255] shl 16) or (curve[(rgb shr 8) and 255] shl 8) or curve[rgb and 255]
            } else (255 shl 24) or (curve[luma(rgb)] * 0x010101)
        }
        return out
    }

    /** True when even the darkest print is pale, as on old thermal receipts. */
    fun isFaded(px: IntArray, w: Int, h: Int): Boolean {
        val hist = IntArray(256)
        evenLight(px, w, h, hist)
        // Judge the print by itself: a short bill in thin letters has very little of it.
        val print = hist.take(225).sum()
        if (print < px.size / 500) return false // a blank page
        return percentile(hist, 0.05 * print / px.size) > 164
    }

    /** Pass 1: divide by the paper level so lit and shaded paper both become white. Fills [hist] with brightness. */
    private fun evenLight(px: IntArray, w: Int, h: Int, hist: IntArray): IntArray {
        val cell = max(8, max(w, h) / 48)
        val gw = (w + cell - 1) / cell
        val gh = (h + cell - 1) / cell
        val paper = Array(3) { c -> paperLevel(px, w, h, cell, gw, gh, 16 - 8 * c) }

        val out = IntArray(px.size)
        val fx = IntArray(w); val ix = IntArray(w)
        for (x in 0 until w) {
            val g = ((x + 0.5f) / cell - 0.5f).coerceIn(0f, gw - 1f)
            ix[x] = min(g.toInt(), max(0, gw - 2)); fx[x] = ((g - ix[x]) * 256).toInt()
        }
        for (y in 0 until h) {
            val g = ((y + 0.5f) / cell - 0.5f).coerceIn(0f, gh - 1f)
            val iy = min(g.toInt(), max(0, gh - 2)); val fy = ((g - iy) * 256).toInt()
            val r0 = iy * gw; val r1 = min(iy + 1, gh - 1) * gw
            for (x in 0 until w) {
                val i = y * w + x
                val a = ix[x]; val b = min(a + 1, gw - 1); val f = fx[x]
                var rgb = 0
                for (c in 0..2) {
                    val p = paper[c]
                    val top = p[r0 + a] * (256 - f) + p[r0 + b] * f
                    val bot = p[r1 + a] * (256 - f) + p[r1 + b] * f
                    val level = ((top * (256 - fy).toLong() + bot * fy.toLong()) shr 16).toInt().coerceAtLeast(1)
                    val v = ((px[i] ushr (16 - 8 * c)) and 255) * 255 / level
                    rgb = (rgb shl 8) or min(255, v)
                }
                out[i] = rgb
                hist[luma(rgb)]++
            }
        }
        return out
    }

    private fun smooth(t: Float): Float { val c = t.coerceIn(0f, 1f); return c * c * (3 - 2 * c) }
    private fun luma(rgb: Int) = (((rgb shr 16) and 255) * 77 + ((rgb shr 8) and 255) * 150 + (rgb and 255) * 29) shr 8

    private fun percentile(hist: IntArray, p: Double): Int {
        val want = (hist.sumOf { it.toLong() } * p).toLong()
        var seen = 0L
        for (v in 0..255) { seen += hist[v]; if (seen > want) return v }
        return 255
    }

    /** Brightness of the bare paper on a coarse grid; dark print and photos do not pull it down. */
    private fun paperLevel(px: IntArray, w: Int, h: Int, cell: Int, gw: Int, gh: Int, shift: Int): IntArray {
        var g = IntArray(gw * gh)
        val step = max(1, cell / 16)
        for (gy in 0 until gh) for (gx in 0 until gw) {
            val hist = IntArray(256); var n = 0
            var y = gy * cell
            while (y < min(h, (gy + 1) * cell)) {
                var x = gx * cell
                while (x < min(w, (gx + 1) * cell)) { hist[(px[y * w + x] ushr shift) and 255]++; n++; x += step }
                y += step
            }
            var left = n / 10; var v = 255
            while (v > 0 && left >= hist[v]) { left -= hist[v]; v-- }
            g[gy * gw + gx] = v
        }
        g = grid(g, gw, gh) { it.max() }                    // paper wins over ink-filled cells
        repeat(2) { g = grid(g, gw, gh) { v -> v.sum() / v.size } }
        // Never brighten beyond about 4x: solid black areas stay black instead of turning to noise.
        val floor = max(48, g.max() / 4)
        return IntArray(g.size) { max(g[it], floor) }
    }

    private inline fun grid(g: IntArray, gw: Int, gh: Int, f: (List<Int>) -> Int): IntArray {
        val out = IntArray(g.size)
        for (y in 0 until gh) for (x in 0 until gw) {
            val v = ArrayList<Int>(9)
            for (yy in max(0, y - 1)..min(gh - 1, y + 1)) for (xx in max(0, x - 1)..min(gw - 1, x + 1)) v += g[yy * gw + xx]
            out[y * gw + x] = f(v)
        }
        return out
    }

    /**
     * Corners of a light page on a darker table: top-left, top-right, bottom-right, bottom-left as
     * fractions. Null when no clear page is seen. Pass a small image (about 200 px) for speed.
     */
    fun findCorners(px: IntArray, w: Int, h: Int): List<Pair<Float, Float>>? {
        val lum = IntArray(px.size) { luma(px[it]) }
        val hist = IntArray(256); lum.forEach { hist[it]++ }
        var best = 0.0; var cut = 127; var wb = 0L; var sb = 0L
        val all = hist.indices.sumOf { it.toLong() * hist[it] }
        for (t in 0..254) {
            wb += hist[t]; sb += t.toLong() * hist[t]
            val wf = px.size - wb
            if (wb == 0L || wf == 0L) continue
            val d = sb.toDouble() / wb - (all - sb).toDouble() / wf
            val v = wb.toDouble() * wf * d * d
            if (v > best) { best = v; cut = t }
        }
        val seen = BooleanArray(px.size); val stack = IntArray(px.size)
        var top = emptyList<Int>(); var size = 0
        for (s in px.indices) {
            if (seen[s] || lum[s] <= cut) continue
            var n = 0; var count = 0
            stack[n++] = s; seen[s] = true
            var tl = s; var tr = s; var br = s; var bl = s
            while (n > 0) {
                val i = stack[--n]; val x = i % w; val y = i / w; count++
                if (x + y < tl % w + tl / w) tl = i
                if (x - y > tr % w - tr / w) tr = i
                if (x + y > br % w + br / w) br = i
                if (x - y < bl % w - bl / w) bl = i
                fun go(j: Int) { if (!seen[j] && lum[j] > cut) { seen[j] = true; stack[n++] = j } }
                if (x > 0) go(i - 1); if (x < w - 1) go(i + 1); if (y > 0) go(i - w); if (y < h - 1) go(i + w)
            }
            if (count > size) { size = count; top = listOf(tl, tr, br, bl) }
        }
        if (top.isEmpty()) return null
        val c = top.map { (it % w).toFloat() / (w - 1) to (it / w).toFloat() / (h - 1) }
        var area = 0f
        for (i in 0..3) { val a = c[i]; val b = c[(i + 1) % 4]; area += a.first * b.second - b.first * a.second }
        area /= 2
        val filled = size.toFloat() / px.size
        // A real page fills its own outline and most of the shot, but not the whole shot.
        return if (area in 0.2f..0.97f && filled > area * 0.75f && pageShaped(top, w)) c else null
    }

    /** False for lopsided outlines, which come from light falling unevenly on the paper, not from its edges. */
    private fun pageShaped(corners: List<Int>, w: Int): Boolean {
        val sides = List(4) { val a = corners[it]; val b = corners[(it + 1) % 4]; (b % w - a % w).toDouble() to (b / w - a / w).toDouble() }
        val long = sides.map { hypot(it.first, it.second) }
        if (long.any { it < 1 }) return false
        val even = (0..1).all { minOf(long[it], long[it + 2]) / maxOf(long[it], long[it + 2]) > 0.6 }
        // cos of each corner: within about 25 degrees of a right angle.
        val square = (0..3).all { val a = sides[it]; val b = sides[(it + 1) % 4]; abs(a.first * b.first + a.second * b.second) / (long[it] * long[(it + 1) % 4]) < 0.42 }
        return even && square
    }
}
