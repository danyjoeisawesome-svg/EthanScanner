package com.ethanscanner.app

import com.ethanscanner.app.core.*
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate

class BillReaderTest {
    private val today = LocalDate.of(2026, 12, 23)
    private fun read(s: String) = BillReader.readRows(s.trimIndent().lines(), today)

    @Test fun hospitalBill() {
        val r = read("""
            SUNRISE MULTISPECIALITY HOSPITAL
            Final Bill No: IP/2026/004512
            Admission Date: 10/11/2026 Discharge: 14/11/2026
            Patient: Ramesh Kumar Bill Date: 14/11/2026
            Room Rent 4 days 24,000.00
            Sub Total 1,55,078.50
            Discount 4,000.00
            Net Payable ₹ 1,51,078.50
            Advance Paid 50,000.00""")
        assertEquals(DocType.HOSPITAL_BILL, r.type); assertEquals(15107850L, r.fields.total)
        assertEquals("IP/2026/004512", r.fields.billNo); assertEquals("2026-11-14", r.fields.date)
        assertEquals("SUNRISE MULTISPECIALITY HOSPITAL", r.fields.vendor); assertEquals(Category.MEDICAL, r.category)
    }
    @Test fun netPayableAloneIsATotal() {
        val r = read("SUNRISE HOSPITAL\nBill Date: 14/11/2026\nNursing Charges 6,400.00\nNet Payable ₹ 1,51,078.50")
        assertEquals(DocType.HOSPITAL_BILL, r.type); assertEquals(15107850L, r.fields.total)
    }
    @Test fun letterheadDecidesTheKindOfBill() {
        val items = "\nPharmacy and Consumables 27,318.50\nLaboratory Investigations 9,860.00\nNet Payable 37,178.50"
        assertEquals(DocType.HOSPITAL_BILL, read("SUNRISE HOSPITAL\nMain Road$items").type)
        assertEquals(DocType.PHARMACY_BILL, read("SUNRISE HOSPITAL PHARMACY\nMain Road$items").type)
        assertEquals(DocType.LAB_BILL, read("CITY DIAGNOSTICS\nMain Road$items").type)
    }
    /** Thin receipt letters: l, I and 1 look the same to the reader. */
    @Test fun misreadLettersInLabelsAreUnderstood() {
        val f = read("HOTEL ANNAPURNA\nBil1 No 5521 Date: 21 Oct 2026\nMasala Dosa 2 180.00\nTota1 ₹756.00").fields
        assertEquals("5521", f.billNo); assertEquals(75600L, f.total); assertEquals("HOTEL ANNAPURNA", f.vendor)
        assertEquals("A-17", read("SHOP ONE\nlnvoice No: A-17\nTotal 90.00").fields.billNo)
        assertEquals("", read("SHOP ONE\nMobil1 No 5521\nTotal 90.00").fields.billNo)
    }
    /** "No" alone is the bill number only when the date comes right under it. */
    @Test fun billNumberWithItsLabelCutOff() {
        fun no(s: String) = read("SHOP ONE\n$s\nTotal 90.00").fields.billNo
        assertEquals("F0201234", no("No F0201234 Admission Date 05/11/2026\nDate 20/12/2026"))
        assertEquals("F0201234", no("ill No F0201234\nll Date 20/12/2026")); assertEquals("5521", no("No. 5521\nDate: 21/10/2026"))
        assertEquals("", no("No 125 Main Road\nDate 20/12/2026")); assertEquals("", no("No 5521\nMasala Dosa 90.00")); assertEquals("", no("NO Particulars Amount\nDate 20/12/2026"))
        assertEquals("A-17", no("No 5521\nDate 20/12/2026\nInvoice No A-17"))
    }
    @Test fun misreadHalfOfGstIsFilledIn() {
        val f = read("SHOP ONE\nCGST 9% 90.00\n5G5T 9% 90.00\nTotal 1,180.00").fields
        assertEquals(9000L, f.sgst); assertEquals(18000L, f.gst); assertNull(f.igst)
    }
    @Test fun aadhaarIsRecognised() = assertEquals(DocType.AADHAAR, read("Government of India\nSAMPLE PERSON\n2341 2341 2346").type)
    @Test fun pharmacyBillWithGst() {
        val r = read("""
            SRI BALAJI MEDICALS
            D.L. No: KA-B21-104233 Ph: 080 2345 6789
            GSTIN 27AAPFU0939F1ZV Invoice No: A-10877
            Dr. S. Iyer Date 03-12-2026
            Tab Paracetamol 650mg Exp 01/2028 30.24
            CGST 6% 36.05
            SGST @ 6 % 36.05
            Grand Total 673.00""")
        assertEquals(DocType.PHARMACY_BILL, r.type); assertEquals(67300L, r.fields.total)
        assertEquals(3605L, r.fields.cgst); assertEquals(3605L, r.fields.sgst); assertNull(r.fields.igst)
        assertEquals("27AAPFU0939F1ZV", r.fields.gstin); assertEquals("2026-12-03", r.fields.date); assertEquals("A-10877", r.fields.billNo)
    }
    @Test fun restaurantAndAmountOnNextRow() {
        val r = read("HOTEL ANNAPURNA\nFSSAI 11223344556677\nDate: 21 Oct 2026\nTotal Qty 9\nTotal\n₹ 756.00")
        assertEquals(75600L, r.fields.total); assertEquals(Category.FOOD, r.category); assertEquals("2026-10-21", r.fields.date)
    }
    @Test fun clinicalPapersAreNotBills() {
        assertEquals(DocType.DISCHARGE_SUMMARY, read("City Hospital\nDISCHARGE SUMMARY\nTotal bilirubin 1.2").type)
        assertEquals(DocType.PRESCRIPTION, read("Dr. Rao\nRx\nTab Dolo 650\nCap Omez 20").type)
        assertEquals(DocType.LAB_REPORT, read("ABC Labs\nHaemoglobin 13.2 g/dL\nReference Range 12-15").type)
        assertNull(read("City Hospital\nDISCHARGE SUMMARY\nTotal 500").fields.total)
    }
    @Test fun neverUsesFutureOrExpiryDates() {
        assertNull(read("SHOP ONE\nExp: 12/05/2026\nValid till 01/01/2030\nTotal 20.00").fields.date)
    }
    /** A page that curves: each line climbs and falls by more than the space between two lines. */
    @Test fun linesOnACurvedPageAreNotMixedUp() {
        val lines = listOf("1) I have understood and agree with the treatment medication billing process and all the charges there to",
            "2) All my queries are satisfied till now and in case of any further query I shall raise the same before discharge",
            "3) I have no complaint against the bill amount treatment medication or for any reason and I accept the amount",
            "Linen and gown for the patient|640.00", "Nursing charges|3,150.00", "4) I will clear the interim bill within one day of presentation failing which I will take my patient away at my own risk",
            "Biomedical waste charges|1,350.00", "Total treatment charges|1,27,225.00")
        for (bend in listOf(-.03f, .03f)) {
            fun lift(x: Float) = bend * kotlin.math.sin(x * 3.4f) - bend * .6f * x
            val found = lines.flatMapIndexed { n, line -> line.split("|").mapIndexed { cell, t ->
                var x = if (cell == 0) .06f else .85f
                t.split(" ").map { w -> val wide = w.length * .0075f; Word(w, Box(x, .5f + n * .0125f + lift(x + wide / 2), wide, .011f)).also { x += wide + .006f } }
            } }.sortedBy { cell -> cell[cell.size / 2].box.y } // the reader gives whole lines, from the top down
            assertEquals(lines.map { it.replace("|", " ") }, BillReader.rows(found.flatten()))
        }
    }
    @Test fun rowsJoinFarApartWords() {
        fun w(t: String, x: Float, y: Float) = Word(t, Box(x, y, .1f, .02f))
        assertEquals(listOf("Net Payable 500.00", "Thanks"), BillReader.rows(listOf(w("500.00", .8f, .302f), w("Net", .1f, .30f), w("Payable", .2f, .299f), w("Thanks", .1f, .34f))))
    }
}
