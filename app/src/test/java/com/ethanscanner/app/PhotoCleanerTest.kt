package com.ethanscanner.app

import com.ethanscanner.app.core.*
import org.junit.Assert.*
import org.junit.Test

class PhotoCleanerTest {
    private val w = 600; private val h = 800
    private fun ink(x: Int, y: Int) = y % 40 in 10..14 && x in 60..540 && x % 12 < 7
    private fun grey(v: Int) = (255 shl 24) or (v * 0x010101)
    /** Yellowish page, half of it in shadow. */
    private fun photo(inkLevel: Float) = IntArray(w * h) { i ->
        val x = i % w; val y = i / w; val light = 0.95f - 0.5f * x / w; val v = (if (ink(x, y)) inkLevel else 1f) * light * 255
        (255 shl 24) or (v.toInt() shl 16) or ((v * .95f).toInt() shl 8) or (v * .75f).toInt()
    }
    private fun lum(p: Int) = (((p shr 16) and 255) + ((p shr 8) and 255) + (p and 255)) / 3

    @Test fun shadowBecomesWhiteAndInkStaysDark() {
        for ((look, level) in listOf(Look.CLEAN to .25f, Look.TEXT to .25f, Look.GREY to .25f, Look.FADED to .7f)) {
            val out = PhotoCleaner.clean(photo(level), w, h, look)
            val paper = out.indices.filter { !ink(it % w, it / w) }.map { lum(out[it]) }.average()
            val text = out.indices.filter { ink(it % w, it / w) }.map { lum(out[it]) }.average()
            assertTrue("$look paper $paper", paper > 248); assertTrue("$look ink $text", text < 70)
        }
    }
    @Test fun palePrintIsNoticed() {
        assertTrue(PhotoCleaner.isFaded(photo(.7f), w, h)); assertFalse(PhotoCleaner.isFaded(photo(.25f), w, h))
        assertFalse("blank page", PhotoCleaner.isFaded(IntArray(w * h) { grey(230) }, w, h))
    }
    /** A short bill in thin letters has very little ink, and soft edges round it. That is not pale print. */
    @Test fun thinPrintIsNotPalePrint() {
        fun page(core: Float, edge: Float) = IntArray(w * h) { i ->
            val x = i % w; val y = i / w; val row = y % 80
            grey(((if (x !in 60..300 || x % 12 > 4 || row !in 10..12) 1f else if (row == 11) core else edge) * 220).toInt())
        }
        assertFalse(PhotoCleaner.isFaded(page(.35f, .75f), w, h)); assertTrue(PhotoCleaner.isFaded(page(.72f, .85f), w, h))
    }
    /** Dark pictures, panels or a finger on the page say nothing about how pale the print is. */
    @Test fun darkAreasAreNotPalePrint() {
        assertFalse(PhotoCleaner.isFaded(IntArray(w * h) { val x = it % w; val y = it / w; grey(if (x > 400 && y > 300) 45 else if (ink(x, y)) 50 else 215) }, w, h))
    }
    @Test fun solidBlackStaysBlack() {
        val out = PhotoCleaner.clean(IntArray(w * h) { if (it / w in 200..500) grey(8) else grey(230) }, w, h, Look.CLEAN)
        assertTrue(lum(out[350 * w + 300]) < 40)
    }
    @Test fun findsPageCorners() {
        val c = PhotoCleaner.findCorners(IntArray(200 * 300) { if (it % 200 in 30..170 && it / 200 in 40..260) grey(220) else grey(60) }, 200, 300)!!
        assertEquals(.15f, c[0].first, .02f); assertEquals(.13f, c[0].second, .02f); assertEquals(.85f, c[2].first, .02f)
        assertNull(PhotoCleaner.findCorners(IntArray(200 * 300) { grey(200) }, 200, 300))
    }

    /** Light falling from one side must not make the bright half of a page look like the whole page. */
    @Test fun unevenLightIsNotMistakenForAPage() {
        val w = 200; val h = 140
        val px = IntArray(w * h) { val x = it % w; val y = it / w; grey((90 + 0.75 * x - 0.35 * y).toInt().coerceIn(0, 255)) }
        assertNull(PhotoCleaner.findCorners(px, w, h))
    }
    /** A page shot at an angle is still a page. */
    @Test fun findsPageShotAtAnAngle() {
        val w = 200; val h = 280
        val c = PhotoCleaner.findCorners(IntArray(w * h) { val x = it % w; val y = it / w; val inset = 20 + (250 - y) * 0.1; if (y in 30..250 && x > inset && x < w - inset) grey(215) else grey(70) }, w, h)!!
        assertEquals(.21f, c[0].first, .03f); assertEquals(.10f, c[3].first, .03f)
    }
}
