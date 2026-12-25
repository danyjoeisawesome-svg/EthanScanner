package com.ethanscanner.app

import com.ethanscanner.app.core.*
import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.time.LocalDate

class ClaimAndFilesTest {
    private var n = 0
    private fun doc(t: DocType, total: Long? = null, date: String? = null, no: String = "", checked: Boolean = true) =
        Doc("d${n++}", t.label, t, n.toLong(), listOf(Page("p$n")), BillFields("V", no, date, total = total), checked = checked)
    private val case = ClaimCase("c", "Asha", admitted = "2026-11-10", discharged = "2026-11-14", submitBy = "2026-12-30")
    private val today = LocalDate.of(2026, 12, 23)

    @Test fun receiptsAreNotCountedTwice() {
        val r = ClaimRules.review(case, listOf(doc(DocType.HOSPITAL_BILL, 100000, "2026-11-14"), doc(DocType.PAYMENT_RECEIPT, 100000, "2026-11-14")), today)
        assertEquals(100000L, r.claimed); assertEquals(7L, r.daysLeft); assertTrue(r.warnings.isEmpty())
        assertEquals(CheckRow.State.HAVE, r.rows.first { it.key == "bill" }.state); assertEquals(CheckRow.State.MISSING, r.rows.first { it.key == "form" }.state)
    }
    @Test fun windowDuplicatesAndGapsAreFlagged() {
        val r = ClaimRules.review(case, listOf(doc(DocType.PHARMACY_BILL, 100, "2026-10-10", "A1"), doc(DocType.PHARMACY_BILL, 100, "2026-10-10", "a1"),
            doc(DocType.LAB_BILL, null, "2027-01-14", checked = false)), today)
        assertEquals(2, r.warnings.count { "before admission" in it }); assertEquals(1, r.warnings.count { "after discharge" in it })
        assertEquals(1, r.warnings.count { "same bill number" in it }); assertEquals(1, r.warnings.count { "no amount" in it })
    }
    @Test fun notNeededRowsLeaveTheCount() {
        val a = ClaimRules.review(case, emptyList(), today); val b = ClaimRules.review(case.copy(notNeeded = setOf("bank")), emptyList(), today)
        assertEquals(a.missing - 1, b.missing)
    }
    @Test fun csvIsSafe() {
        val d = doc(DocType.INVOICE, 12345, "2026-05-01").let { it.copy(fields = it.fields.copy(vendor = "=HYPERLINK(\"x\"),y")) }
        val row = Expenses.csv(listOf(d)).lines()[1]
        assertTrue(row, row.startsWith("2026-05-01,\"'=HYPERLINK(\"\"x\"\"),y\"")); assertTrue("123.45" in row)
    }
    @Test fun pdfOffsetsAreExact() {
        val out = ByteArrayOutputStream(); val p = PdfWriter(out)
        val docs = List(20) { doc(DocType.PHARMACY_BILL, 1000) }
        Reports.claimIndex(p, case, docs); assertEquals(Reports.claimIndexPages(20), p.pageCount)
        p.bookmark("Scan (1)"); p.scan(PdfWriter.Jpeg(byteArrayOf(1, 2, 3), 100, 50), listOf(Word("a)b", Box(.1f, .1f, .2f, .1f))), "₹5"); p.finish()
        val s = out.toString("ISO-8859-1"); val x = s.substringAfterLast("startxref\n").substringBefore("\n").toInt()
        assertTrue(s.startsWith("xref", x))
        s.substring(x).lines().drop(3).takeWhile { it.endsWith(" n ") }.forEachIndexed { i, l -> assertTrue(s.startsWith("${i + 1} 0 obj", l.take(10).toInt())) }
    }
    @Test fun indexPageCountMatchesForManySizes() {
        for (k in listOf(1, 16, 17, 42, 43, 60)) { val p = PdfWriter(ByteArrayOutputStream()); Reports.claimIndex(p, case, List(k) { doc(DocType.OTHER) }); assertEquals("$k", Reports.claimIndexPages(k), p.pageCount) }
    }
    @Test fun sealedStream() {
        val data = ByteArray(600_000) { (it * 31).toByte() }; val o = ByteArrayOutputStream()
        SealedStream.writer(o, "secret".toCharArray()).use { it.write(data) }
        val f = o.toByteArray()
        fun open(b: ByteArray, p: String) = SealedStream.reader(ByteArrayInputStream(b), p.toCharArray()).readBytes()
        assertArrayEquals(data, open(f, "secret"))
        assertThrows(WrongPassword::class.java) { open(f, "wrong") }
        assertThrows(WrongPassword::class.java) { open(f.copyOf(f.size - 100_000), "secret") }
        assertThrows(WrongPassword::class.java) { open(f.clone().also { it[300_000] = (it[300_000] + 1).toByte() }, "secret") }
    }
}
