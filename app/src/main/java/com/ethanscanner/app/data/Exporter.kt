package com.ethanscanner.app.data

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.FileProvider
import com.ethanscanner.app.core.ClaimCase
import com.ethanscanner.app.core.ClaimRules
import com.ethanscanner.app.core.Doc
import com.ethanscanner.app.core.PdfWriter
import com.ethanscanner.app.core.Reports
import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

enum class SizeLimit(val label: String, val bytes: Long) {
    BEST("Best quality", Long.MAX_VALUE), MB5("Under 5 MB", 5_000_000), MB2("Under 2 MB", 2_000_000), KB500("Under 500 KB", 500_000)
}

/** What to do with an exported copy. */
enum class To { SAVE, SHARE, ETHAN_SHARE }

private const val ETHAN_SHARE = "app.ethanshare.mobile"

/** Unencrypted copies are made only when the person exports, and are wiped on the next export or app start. */
class Exporter(private val context: Context, private val vault: Vault) {
    private val temp = File(context.cacheDir, "share")

    fun clearTemp() { temp.deleteRecursively(); File(context.cacheDir, "camera").deleteRecursively() }
    private fun fresh(name: String): File { temp.deleteRecursively(); temp.mkdirs(); return File(temp, safe(name)) }

    // Longest side in pixels, JPEG quality. Tried in order until the file fits.
    private val steps = listOf(Pictures.MAX_SIDE to 88, 2000 to 72, 1700 to 60, 1400 to 50, 1150 to 42, 900 to 34)

    /** Returns the file and whether it met the limit. */
    fun pdf(name: String, docs: List<Doc>, limit: SizeLimit, case: ClaimCase? = null): Pair<File, Boolean> =
        fresh("$name.pdf").let { it to fit(it, docs, limit, case) }

    /** One PDF per paper. The flag is false if any of them could not meet the limit. */
    fun separate(docs: List<Doc>, limit: SizeLimit): Pair<List<File>, Boolean> {
        fresh("x")
        val names = fileNames(docs)
        var fits = true
        return docs.map { d -> File(temp, names.getValue(d.id)).also { if (!fit(it, listOf(d), limit, null)) fits = false } } to fits
    }

    /** Everything, as one ZIP that keeps the folders: name of folder to its papers. */
    fun zip(name: String, folders: List<Pair<String, List<Doc>>>): File {
        val out = fresh("$name.zip"); val one = File(temp, "page.tmp"); val used = HashSet<String>()
        ZipOutputStream(out.outputStream().buffered()).use { zip ->
            for ((folder, docs) in folders) {
                val dir = unique(safe(folder), used); val names = fileNames(docs)
                for (d in docs) {
                    fit(one, listOf(d), SizeLimit.BEST, null)
                    zip.putNextEntry(ZipEntry("$dir/${names.getValue(d.id)}")); one.inputStream().use { it.copyTo(zip) }; zip.closeEntry()
                }
            }
        }
        one.delete()
        return out
    }

    private fun fileNames(docs: List<Doc>): Map<String, String> {
        val used = HashSet<String>()
        return docs.associate { d -> d.id to unique(safe(listOfNotNull(d.fields.date, d.title, d.type.label.takeIf { it != d.title }).joinToString(" ")), used) + ".pdf" }
    }
    private fun unique(name: String, used: MutableSet<String>): String {
        var n = name; var i = 2
        while (!used.add(n.lowercase())) n = "$name (${i++})"
        return n
    }

    private fun fit(file: File, docs: List<Doc>, limit: SizeLimit, case: ClaimCase?): Boolean {
        for ((side, quality) in steps) {
            file.outputStream().buffered().use { writePdf(it, docs, side, quality, case) }
            if (file.length() <= limit.bytes) return true
        }
        return false
    }

    private fun writePdf(out: OutputStream, docs: List<Doc>, side: Int, quality: Int, case: ClaimCase?) {
        val pdf = PdfWriter(out)
        val list = if (case != null) ClaimRules.packetOrder(docs) else docs
        if (case != null) Reports.claimIndex(pdf, case, list)
        val total = pdf.pageCount + list.sumOf { it.pages.size }
        list.forEachIndexed { i, d ->
            if (case != null || list.size > 1) pdf.bookmark(if (d.title == d.type.label) d.title else "${d.type.label}: ${d.title}")
            for (p in d.pages) {
                val saved = vault.read("${p.id}.${Vault.FINISHED}")
                val b = Pictures.shrink(Pictures.decode(saved), side)
                val bytes = if (side == Pictures.MAX_SIDE) saved else Pictures.jpeg(b, quality)
                pdf.scan(PdfWriter.Jpeg(bytes, b.width, b.height), p.words,
                    if (case != null) "Page ${pdf.pageCount + 1} of $total  |  Item ${i + 1}: ${d.type.label}" else null)
            }
        }
        pdf.finish()
    }

    fun images(name: String, doc: Doc): List<File> {
        fresh(name)
        return doc.pages.mapIndexed { i, p ->
            File(temp, safe(if (doc.pages.size == 1) "$name.jpg" else "$name - ${i + 1}.jpg")).apply { writeBytes(vault.read("${p.id}.${Vault.FINISHED}")) }
        }
    }

    fun expensePdf(name: String, heading: String, docs: List<Doc>): File = fresh("$name.pdf").apply {
        outputStream().buffered().use { val p = PdfWriter(it); Reports.expenses(p, heading, docs); p.finish() }
    }

    fun text(name: String, body: String): File = fresh(name).apply { writeText(body) }

    /** Copies into Pictures or Downloads, where any app can see it. [folder] keeps a set of files together. */
    fun saveToPhone(files: List<File>, folder: String? = null): String {
        val sub = "/EthanScanner" + (folder?.let { "/" + safe(it) } ?: "")
        val r = context.contentResolver
        for (f in files) {
            val image = f.extension == "jpg"
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, f.name)
                put(MediaStore.MediaColumns.MIME_TYPE, mime(f))
                put(MediaStore.MediaColumns.RELATIVE_PATH, (if (image) Environment.DIRECTORY_PICTURES else Environment.DIRECTORY_DOWNLOADS) + sub)
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            val uri = r.insert(if (image) MediaStore.Images.Media.EXTERNAL_CONTENT_URI else MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: throw IOException("The phone did not allow saving this file.")
            try {
                (r.openOutputStream(uri) ?: throw IOException("The phone did not allow saving this file.")).use { o -> f.inputStream().use { it.copyTo(o) } }
                r.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
            } catch (e: Exception) { r.delete(uri, null, null); throw e }
        }
        val where = (if (files.first().extension == "jpg") "Pictures" else "Downloads") + sub
        temp.deleteRecursively()
        return where
    }

    fun hasEthanShare() = runCatching { context.packageManager.getPackageInfo(ETHAN_SHARE, 0) }.isSuccess

    /** [direct] goes straight to EthanShare instead of showing the list of apps. */
    fun shareIntent(files: List<File>, direct: Boolean = false): Intent {
        val uris = files.map { FileProvider.getUriForFile(context, context.packageName + ".files", it) }
        val send = (if (uris.size == 1) Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, uris[0])
        else Intent(Intent.ACTION_SEND_MULTIPLE).putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList<Uri>(uris)))
            .setType(mime(files[0])).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        send.clipData = android.content.ClipData.newRawUri("", uris[0]).apply { uris.drop(1).forEach { addItem(android.content.ClipData.Item(it)) } }
        return if (direct) send.setPackage(ETHAN_SHARE) else Intent.createChooser(send, null)
    }

    private fun mime(f: File) = when (f.extension) { "pdf" -> "application/pdf"; "jpg" -> "image/jpeg"; "zip" -> "application/zip"; else -> "text/csv" }
    private fun safe(s: String) = s.replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), "-").trim(' ', '.').takeLast(100).ifEmpty { "scan" }
}
