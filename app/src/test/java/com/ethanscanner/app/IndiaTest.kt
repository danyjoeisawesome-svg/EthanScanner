package com.ethanscanner.app

import com.ethanscanner.app.core.*
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate

class IndiaTest {
    @Test fun moneyUsesLakhs() {
        assertEquals("1,23,45,678.90", Money.plain(1234567890)); assertEquals("999.00", Money.plain(99900))
        assertEquals("₹1,00,000", Money.rupees(10000000)); assertEquals("0.05", Money.plain(5))
    }
    @Test fun moneyParses() {
        assertEquals(12345650L, Money.parse("₹ 1,23,456.5")); assertEquals(45000L, Money.parse("Rs. 450/-"))
        assertNull(Money.parse("abc")); assertNull(Money.parse("")); assertEquals("450.5".let { "450.50" }, Money.input(45050))
    }
    @Test fun gstin() {
        assertTrue(Gstin.isValid("27AAPFU0939F1ZV")); assertFalse(Gstin.isValid("27AAPFU0939F1ZA"))
        assertEquals("27AAPFU0939F1ZV", Gstin.find("GSTIN: 27AAPFUO939F1ZV")) // letter O read for zero
        assertNull(Gstin.find("29ABCDE1234F1Z0"))
    }
    @Test fun financialYear() {
        assertEquals(2025, Dates.fyStart(LocalDate.of(2026, 3, 31))); assertEquals(2026, Dates.fyStart(LocalDate.of(2026, 4, 1)))
        assertEquals("FY 2026-27", Dates.fyLabel(2026))
    }
    @Test fun typedDates() {
        assertEquals("2026-11-14", Dates.fromDigits("14112026")); assertEquals("14112026", Dates.digits("2026-11-14"))
        assertNull(Dates.fromDigits("31022026")); assertNull(Dates.fromDigits("1411")); assertEquals("", Dates.digits(null))
    }
    private fun w(t: String, x: Float) = Word(t, Box(x, 0.5f, 0.1f, 0.03f))
    @Test fun aadhaarMasksFirstEightOnly() {
        // Well-known UIDAI sample-style number with a valid checksum, not a person's.
        val n = (0..9).map { "23412341234$it" }.single(Aadhaar::isValid)
        val boxes = Aadhaar.maskBoxes(listOf(w("UID", 0f), w(n.take(4), 0.2f), w(n.substring(4, 8), 0.4f), w(n.takeLast(4), 0.6f)))
        assertEquals(1, boxes.size); assertTrue(boxes[0].x <= 0.2f && boxes[0].x + boxes[0].w in 0.5f..0.6f)
        // Groups found separately, in any order, are still recognised.
        assertEquals(1, Aadhaar.maskBoxes(listOf(w(n.takeLast(4), 0.6f), w(n.take(4), 0.2f), w(n.substring(4, 8), 0.4f))).size)
        assertTrue(Aadhaar.maskBoxes(listOf(w("2341", 0f), w("2341", .2f), w("0000", .4f))).isEmpty())
    }
    @Test fun turningABoxFourTimesIsIdentity() {
        val b = Box(.1f, .2f, .3f, .1f)
        assertEquals(Box(.7f, .1f, .1f, .3f).x, b.turned(1).x, 1e-5f)
        val r = b.turned(3).turned(-3); assertEquals(b.x, r.x, 1e-5f); assertEquals(b.y, r.y, 1e-5f)
    }
}
