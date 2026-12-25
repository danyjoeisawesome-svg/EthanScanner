package com.ethanscanner.app

import android.content.pm.PackageManager
import android.graphics.*
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.ethanscanner.app.core.*
import com.ethanscanner.app.data.*
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException

/** Uses its own vault folders, never the real one. */
@RunWith(AndroidJUnit4::class)
class OnPhoneTest {
    private val ctx = InstrumentationRegistry.getInstrumentation().targetContext
    private fun vault(n: String) = Vault(ctx, "test_$n", "test_$n")
    @Before fun wipe() { listOf("a", "b").forEach { File(ctx.filesDir, "test_$it").deleteRecursively() } }

    private fun photo(vararg rows: Pair<String, String>, size: Float = 34f): Bitmap {
        val b = Bitmap.createBitmap(1240, 200 + rows.size * 75, Bitmap.Config.ARGB_8888); val c = Canvas(b); c.drawColor(Color.rgb(250, 240, 215))
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = size; color = Color.rgb(50, 50, 60) }
        rows.forEachIndexed { i, (l, r) -> val y = 100f + i * 75; c.drawText(l, 70f, y, p); c.drawText(r, 1170f - p.measureText(r), y, p) }
        c.drawRect(0f, 0f, 1240f, b.height.toFloat(), Paint().apply { shader = LinearGradient(0f, 0f, 1240f, 300f, Color.argb(120, 0, 0, 0), Color.TRANSPARENT, Shader.TileMode.CLAMP) })
        return b
    }
    private fun words(b: Bitmap, look: Look = Look.CLEAN) = TextReader(ctx).read(Pictures.finish(b, Page("x", look)))

    @Test fun readsAPharmacyBillFromAShadowedPhoto() {
        val w = words(photo("SRI BALAJI MEDICALS" to "", "GSTIN 27AAPFU0939F1ZV" to "Invoice No: A-10877", "Dr. S. Iyer" to "Date 03-12-2026", "Tab Paracetamol 650mg" to "630.90", "CGST 6%" to "36.05", "SGST 6%" to "36.05", "Grand Total" to "₹ 1,73,703.00"))
        val r = BillReader.read(listOf(w), java.time.LocalDate.of(2026, 12, 23)); val all = BillReader.rows(w).joinToString("\n")
        assertEquals(all, DocType.PHARMACY_BILL, r.type); assertEquals(all, 17370300L, r.fields.total); assertEquals(all, 3605L, r.fields.cgst)
        assertEquals(all, "27AAPFU0939F1ZV", r.fields.gstin); assertEquals(all, "2026-12-03", r.fields.date); assertEquals(all, "A-10877", r.fields.billNo); assertEquals(all, "SRI BALAJI MEDICALS", r.fields.vendor)
    }
    /** The top of the first photo runs through the letters of the heading, so the name comes from the second page. */
    @Test fun nameCutInHalfComesFromAnotherPage() {
        fun bill(vararg rows: Pair<String, String>) = photo("ASHIRWAD MEDICAL COMPLEX" to "", "BILL OF SUPPLY" to "", *rows)
        val whole = bill("Linen" to "640.00", "Net Payable" to "₹ 12,845.00")
        for (cut in listOf(82, 88)) { // the letters stand on line 100 and are about 25 high
            val a = words(Bitmap.createBitmap(whole, 0, cut, whole.width, whole.height - cut)); val b = words(bill("Bed Charges" to "3,150.00"))
            val all = "cut $cut: " + a.take(8).joinToString { "${it.text} ${it.box}" }
            assertEquals(all, "ASHIRWAD MEDICAL COMPLEX", BillReader.read(listOf(a, b), java.time.LocalDate.of(2026, 12, 23)).title)
            if (cut == 88) assertNotEquals(all, "ASHIRWAD MEDICAL COMPLEX", BillReader.read(listOf(a), java.time.LocalDate.of(2026, 12, 23)).title) // half letters cannot be read
        }
    }
    /** Small print on a page that curves, as in a pile of papers. */
    @Test fun readsSmallPrintOnACurvedPage() {
        val print = listOf("1) I have understood and agree with the Treatment, Medication, Billing process and all the charges there to.",
            "2) All my queries are satisfied till now. In case of any further query, I shall raise the same before discharge.",
            "3) I have no complaint against the Bill amount, Treatment, Medication, Hospitalization or for any reason.",
            "4) I will clear the interim bill within 24hrs of presentation, failing which I will take away my patient.")
        val flat = Bitmap.createBitmap(1700, 2400, Bitmap.Config.ARGB_8888); val c = Canvas(flat); c.drawColor(Color.rgb(225, 225, 220))
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 25f; color = Color.rgb(40, 40, 45) }
        repeat(3) { block -> print.forEachIndexed { i, t -> c.drawText(t, 110f, 600f + block * 500 + i * 34, p) } }
        for (bend in listOf(-45f, 45f)) {
            val curved = Bitmap.createBitmap(1700, 2400, Bitmap.Config.ARGB_8888); val n = 40
            val mesh = FloatArray((n + 1) * 2 * 2) { k -> val x = (k / 2) % (n + 1) / n.toFloat(); if (k % 2 == 0) x * 1700 else (k / 2 / (n + 1)) * 2400 + bend * (kotlin.math.sin(x * 3.4f) - .6f * x) }
            Canvas(curved).apply { drawColor(Color.rgb(225, 225, 220)); drawBitmapMesh(flat, n, 1, mesh, 0, null, 0, null) }
            val rows = BillReader.rows(words(curved)); val got = rows.flatMap { it.split(" ") }
            val want = print.flatMap { it.split(" ") }.filter { it.length > 3 }
            val hit = want.sumOf { w -> minOf(3, got.count { it == w } / want.count { it == w }) }
            assertTrue("bend $bend: read $hit of ${want.size * 3}\n" + rows.joinToString("\n"), hit >= want.size * 3 * .9)
            assertEquals(rows.joinToString("\n"), 12, rows.size)
        }
    }
    @Test fun crookedPageIsLevelled() {
        val b = photo("SUNRISE MULTISPECIALITY HOSPITAL" to "", "Room Rent Semi Private 4 days" to "24,000.00", "Operation Theatre Charges" to "38,500.00", "Laboratory Investigations" to "9,860.00", "Pharmacy and Consumables" to "27,318.50")
        val t = TextReader(ctx); val crooked = Pictures.level(b, 0.05f)
        assertEquals(-0.05f, t.tilt(crooked), 0.008f); assertEquals(0f, t.tilt(Pictures.level(crooked, t.tilt(crooked))), 0.006f)
    }
    @Test fun readsHindi() {
        val all = words(photo("जिला अस्पताल लखनऊ" to "", "कुल राशि" to "1,250.00", size = 44f)).joinToString(" ") { it.text }
        assertTrue(all, "अस्पताल" in all && "राशि" in all && "1,250.00" in all)
    }
    @Test fun masksAadhaarSoItCannotBeReadAgain() {
        val n = (0..9).map { "23412341234$it" }.single(Aadhaar::isValid).chunked(4)
        val b = photo("Government of India" to "", n.joinToString(" ") to "", size = 44f)
        for (turns in 0..1) {
            // Turned pages are masked in the original's own coordinates.
            val src = if (turns == 0) b else Bitmap.createBitmap(b, 0, 0, b.width, b.height, Matrix().apply { postRotate(-90f) }, true)
            val page = Page("x", turns = turns); val w = TextReader(ctx).read(Pictures.finish(src, page)); val boxes = Aadhaar.maskBoxes(w)
            assertTrue("found in " + w.joinToString(" ") { it.text }, boxes.isNotEmpty())
            val after = TextReader(ctx).read(Pictures.finish(src, page.copy(masks = boxes.map { it.turned(-turns) }))).joinToString(" ") { it.text }
            assertFalse(after, n[0] in after); assertTrue(after, n[2] in after)
        }
    }
    @Test fun vaultFilesAreEncryptedAndTamperEvident() {
        val v = vault("a"); val secret = "HELLO-PATIENT-NAME".toByteArray()
        v.write("p1.o", secret); assertArrayEquals(secret, vault("a").read("p1.o"))
        val f = File(ctx.filesDir, "test_a/p1.o"); assertFalse("HELLO" in f.readBytes().toString(Charsets.ISO_8859_1))
        f.copyTo(File(ctx.filesDir, "test_a/p2.o")); assertThrows(Exception::class.java) { v.read("p2.o") }
        assertThrows(IllegalArgumentException::class.java) { v.write("../x.o", secret) }
    }
    @Test fun damagedListIsNeverReplacedByAnEmptyOne() {
        val v = vault("a"); v.saveState(VaultState(cases = listOf(ClaimCase("c", "Asha"))))
        assertEquals("Asha", vault("a").loadState().cases.single().patient)
        File(ctx.filesDir, "test_a/key.bin").delete(); assertThrows(IOException::class.java) { vault("a").loadState() }
    }
    private fun sample(v: Vault, id: String): Doc { listOf("o", "p", "t").forEach { v.write("$id.$it", Pictures.jpeg(photo("PAGE $id" to "10.00"), 80)) }; return Doc("d$id", "Bill $id", DocType.HOSPITAL_BILL, 1, listOf(Page(id, words = listOf(Word("PAGE", Box(.05f, .3f, .1f, .1f))))), BillFields("V", "7", "2026-11-14", total = 100000)) }
    @Test fun backupMovesToANewPhone() {
        val a = vault("a"); val b = vault("b"); val s = VaultState(docs = listOf(sample(a, "p1").copy(folderId = "f"), sample(a, "p2")), folders = listOf(Folder("f", "Home"))); val out = ByteArrayOutputStream()
        a.backup(out, "long password".toCharArray(), s)
        assertThrows(IOException::class.java) { b.restore(ByteArrayInputStream(out.toByteArray()), "wrong".toCharArray(), VaultState()) }
        assertEquals(0, b.loadState().docs.size)
        val r = b.restore(ByteArrayInputStream(out.toByteArray()), "long password".toCharArray(), VaultState())
        assertEquals(s.docs, r.docs); assertEquals(s.folders, r.folders); assertArrayEquals(a.read("p2.p"), b.read("p2.p"))
        assertEquals(2, b.restore(ByteArrayInputStream(out.toByteArray()), "long password".toCharArray(), r).docs.size)
    }
    @Test fun claimPdfOpensAndFitsTheLimit() {
        val v = vault("a"); val docs = List(4) { sample(v, "p$it") }
        val (f, fits) = Exporter(ctx, v).pdf("Claim: a/b", docs, SizeLimit.KB500, ClaimCase("c", "Asha", "City Hospital"))
        assertTrue(fits && f.length() <= 500_000)
        PdfRenderer(ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY)).use { r ->
            assertEquals(5, r.pageCount)
            for (i in 0..1) r.openPage(i).use { p -> val b = Bitmap.createBitmap(595, 842, Bitmap.Config.ARGB_8888); b.eraseColor(Color.WHITE); p.render(b, null, null, 1); val px = IntArray(595 * 842); b.getPixels(px, 0, 595, 0, 0, 595, 842); assertTrue("page $i is blank", px.count { it != Color.WHITE } > 1000); if (i == 1) assertTrue("no footer", px.drop(595 * 815).count { it != Color.WHITE } > 100) }
        }
    }
    @Test fun wholeFolderAndWholeVaultCanBeSent() {
        val v = vault("a"); val e = Exporter(ctx, v); val same = List(3) { sample(v, "p$it").copy(title = "City Hospital") }
        val (files, fits) = e.separate(same, SizeLimit.MB2)
        assertTrue(fits); assertEquals(3, files.map { it.name }.toSet().size) // same title and date, still three files
        val i = e.shareIntent(files, direct = true)
        assertEquals("app.ethanshare.mobile", i.`package`); assertEquals(android.content.Intent.ACTION_SEND_MULTIPLE, i.action); assertEquals(3, i.clipData!!.itemCount)
        val zip = java.util.zip.ZipFile(e.zip("all", listOf("Car/2026" to same.take(2), "Car-2026" to same.drop(2))))
        assertEquals(listOf("Car-2026", "Car-2026 (2)"), zip.entries().toList().map { it.name.substringBefore("/") }.distinct()); assertEquals(3, zip.size()); zip.close(); e.clearTemp()
    }
    @Test fun keptPhotoReachesTheGallery() {
        val v = vault("a"); val name = "EthanScanner test ${System.nanoTime()}"; val e = Exporter(ctx, v)
        assertEquals("Pictures/EthanScanner", e.saveToPhone(e.images(name, sample(v, "p1"))))
        val all = android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        val id = ctx.contentResolver.query(all, arrayOf("_id"), "_display_name = ?", arrayOf("$name.jpg"), null)!!.use { assertEquals(1, it.count); it.moveToFirst(); it.getLong(0) }
        val uri = android.content.ContentUris.withAppendedId(all, id)
        try { assertTrue(ctx.contentResolver.openInputStream(uri)!!.use { BitmapFactory.decodeStream(it) }.width > 100) } finally { ctx.contentResolver.delete(uri, null, null) }
    }
    @Test fun appHasNoInternetPermission() {
        val p = ctx.packageManager.getPackageInfo(ctx.packageName, PackageManager.GET_PERMISSIONS).requestedPermissions.orEmpty().toList()
        assertFalse("$p", p.any { "INTERNET" in it || "NETWORK" in it })
    }
}
