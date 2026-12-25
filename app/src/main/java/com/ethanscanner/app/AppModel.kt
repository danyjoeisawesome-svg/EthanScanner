package com.ethanscanner.app

import android.app.Application
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.util.LruCache
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.ethanscanner.app.core.*
import com.ethanscanner.app.data.Pictures
import com.ethanscanner.app.data.SizeLimit
import com.ethanscanner.app.data.To
import com.ethanscanner.app.data.Vault
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.util.UUID

sealed interface Screen {
    data object Papers : Screen
    data object Claims : Screen
    data object Expenses : Screen
    data object Settings : Screen
    data class Paper(val id: String) : Screen
    data class Corners(val docId: String, val pageId: String) : Screen
    data class Claim(val id: String) : Screen
    data class EditClaim(val id: String?) : Screen
    data class InFolder(val id: String) : Screen
}

/** Where the next scan goes: a new paper, a new paper in a claim or folder, or extra pages of a paper. */
data class ScanTarget(val docId: String? = null, val caseId: String? = null, val folderId: String? = null)

class AppModel(app: Application) : AndroidViewModel(app) {
    private val vault = (app as EthanApp).vault
    private val reader = (app as EthanApp).reader
    private val exporter = (app as EthanApp).exporter

    private val _state = MutableStateFlow<VaultState?>(null)
    /** Null until the vault has been opened. */
    val state: StateFlow<VaultState?> = _state
    val broken = MutableStateFlow<String?>(null)
    val busy = MutableStateFlow<String?>(null)
    val stack = MutableStateFlow<List<Screen>>(listOf(Screen.Papers))
    val unlocked = MutableStateFlow(false)
    private val _messages = Channel<String>(Channel.BUFFERED)
    val messages = _messages.receiveAsFlow()
    private val _shares = Channel<Intent>(Channel.BUFFERED)
    val shares = _shares.receiveAsFlow()
    var target = ScanTarget()
    var leftAt = 0L

    private val saving = Mutex()
    private val pictures = object : LruCache<String, Bitmap>(24 * 1024) { override fun sizeOf(k: String, v: Bitmap) = v.byteCount / 1024 }

    init {
        viewModelScope.launch {
            try { _state.value = withContext(Dispatchers.IO) { exporter.clearTemp(); vault.loadState() } }
            catch (e: Exception) { broken.value = e.message ?: "The vault could not be opened." }
        }
    }

    // ---- moving around ----

    fun open(s: Screen) { stack.value += s }
    fun tab(s: Screen) { stack.value = if (s == Screen.Papers) listOf(s) else listOf(Screen.Papers, s) }
    fun back() { if (stack.value.size > 1) stack.value = stack.value.dropLast(1) }
    /** Closes the screen of something being deleted. Deleting from a list leaves the list open. */
    private fun leave(s: Screen) { if (stack.value.last() == s) back() }
    fun say(text: String) { _messages.trySend(text) }

    // ---- doing work ----

    private suspend fun change(f: (VaultState) -> VaultState) = saving.withLock {
        val old = _state.value ?: throw IOException("The vault is not open.")
        val new = f(old)
        withContext(Dispatchers.IO) { vault.saveState(new) }
        _state.value = new
    }

    private fun work(label: String?, f: suspend () -> Unit) {
        if (label != null) { if (busy.value != null) { say("Please wait, still working."); return }; busy.value = label }
        viewModelScope.launch {
            try { withContext(Dispatchers.Default) { f() } }
            catch (e: CancellationException) { throw e }
            catch (e: SecurityException) { say("That app did not let EthanScanner open the file. Save it to your phone first, then add it.") }
            catch (e: OutOfMemoryError) { say("The phone ran out of memory. Try fewer pages.") }
            catch (e: Exception) { say(e.message?.takeIf { e is IOException } ?: "Something went wrong (${e.javaClass.simpleName}). Please try again.") }
            finally { if (label != null) busy.value = null }
        }
    }

    private fun changeDoc(id: String, f: (Doc) -> Doc): (VaultState) -> VaultState = { s -> s.copy(docs = s.docs.map { if (it.id == id) f(it) else it }) }
    private fun doc(id: String) = _state.value?.docs?.find { it.id == id } ?: throw IOException("That paper is no longer here.")

    /** The photo matters most: if its text cannot be read on this phone, the scan is still kept. */
    private fun <T> unlessItFails(otherwise: T, f: () -> T): T =
        try { f() } catch (e: Exception) { unread(e); otherwise } catch (e: LinkageError) { unread(e); otherwise }
    private fun unread(e: Throwable) {
        android.util.Log.e("EthanScanner", "Reading failed", e)
        say("The photo is safe, but its text could not be read (${e.javaClass.simpleName}). You can type the details.")
    }

    /** Cleans, masks, reads and stores one page. Returns the page with its text. */
    private fun build(page: Page, original: Bitmap): Page {
        val done = Pictures.finish(original, page)
        val words = unlessItFails(emptyList()) { reader.read(done) }
        vault.write("${page.id}.${Vault.FINISHED}", Pictures.jpeg(done, 88))
        vault.write("${page.id}.${Vault.THUMB}", Pictures.jpeg(Pictures.shrink(done, 320), 80))
        return page.copy(words = words, rev = page.rev + 1)
    }

    private fun newPage(b: Bitmap, look: Look): Page {
        val page = Page(UUID.randomUUID().toString(), look)
        vault.write("${page.id}.${Vault.ORIGINAL}", Pictures.jpeg(b, 92))
        return build(page, b)
    }

    // ---- scanning ----

    fun addFiles(uris: List<Uri>, to: ScanTarget = target) {
        target = ScanTarget()
        if (uris.isEmpty()) return
        work("Cleaning and reading") {
            val pages = mutableListOf<Page>()
            try {
                val r = getApplication<Application>().contentResolver
                for (u in uris) {
                    if (r.getType(u) == "application/pdf") Pictures.pdfPages(r, u) { pages += newPage(it, Look.PHOTO); progress(pages.size) }
                    else {
                        val b = try { Pictures.load(r, u) } catch (e: IOException) { throw IOException("One of the pictures could not be opened.") }
                        pages += newPage(Pictures.level(b, unlessItFails(0f) { reader.tilt(b) }), if (Pictures.isFaded(b)) Look.FADED else Look.CLEAN); progress(pages.size)
                    }
                }
                if (to.docId != null) {
                    doc(to.docId)
                    change(changeDoc(to.docId) { d ->
                        // The back of a card often has more, so its details join the ones already there.
                        val more = d.details?.let { old -> old + DetailReader.read(pages.map { it.words }, d.type).filter { n -> old.none { it.label == n.label } } }
                        d.copy(pages = d.pages + pages, details = more)
                    })
                } else {
                    val got = unlessItFails(Reading(DocType.OTHER, Category.OTHER, BillFields(), DocType.OTHER.label)) { BillReader.read(pages.map { it.words }) }
                    val d = Doc(UUID.randomUUID().toString(), got.title, got.type,
                        System.currentTimeMillis(), pages, got.fields, got.details, got.category, to.caseId, to.folderId)
                    change { it.copy(docs = it.docs + d) }
                    open(Screen.Paper(d.id))
                }
            } catch (e: Throwable) { pages.forEach { vault.deletePage(it.id) }; throw e }
        }
    }
    private fun progress(n: Int) { busy.value = if (n == 1) "Cleaning and reading" else "Cleaning and reading, $n pages done" }

    // ---- pages ----

    fun changePage(docId: String, pageId: String, label: String, f: (Page) -> Page) = work(label) {
        val old = doc(docId).pages.first { it.id == pageId }
        val page = build(f(old), Pictures.decode(vault.read("$pageId.${Vault.ORIGINAL}")))
        change(changeDoc(docId) { d -> d.copy(pages = d.pages.map { if (it.id == pageId) page else it }) })
    }

    fun hideAadhaar(docId: String) = work("Hiding Aadhaar numbers") {
        for (p in doc(docId).pages) {
            val boxes = Aadhaar.maskBoxes(p.words)
            if (boxes.isEmpty()) continue
            val page = build(p.copy(masks = p.masks + boxes.map { it.turned(-p.turns) }), Pictures.decode(vault.read("${p.id}.${Vault.ORIGINAL}")))
            change(changeDoc(docId) { d -> d.copy(pages = d.pages.map { if (it.id == p.id) page else it }) })
        }
        say("First 8 digits hidden. The full number stays only in your vault's original.")
    }

    suspend fun original(pageId: String): Bitmap = withContext(Dispatchers.IO) { Pictures.decode(vault.read("$pageId.${Vault.ORIGINAL}")) }

    fun crop(docId: String, pageId: String, corners: List<Pair<Float, Float>>) = work("Straightening") {
        val old = doc(docId).pages.first { it.id == pageId }
        val before = Pictures.decode(vault.read("$pageId.${Vault.ORIGINAL}")).copy(Bitmap.Config.ARGB_8888, true)
        Pictures.paint(before, old.masks) // hidden areas stay hidden after the page changes shape
        val flat = Pictures.flatten(before, corners)
        // A new id keeps the old files intact until the list points at the new ones.
        val page = Page(UUID.randomUUID().toString(), old.look, old.turns, rev = old.rev)
        vault.write("${page.id}.${Vault.ORIGINAL}", Pictures.jpeg(flat, 92))
        val built = build(page, flat)
        change(changeDoc(docId) { d -> d.copy(pages = d.pages.map { if (it.id == pageId) built else it }) })
        vault.deletePage(pageId)
        withContext(Dispatchers.Main) { back() }
    }

    fun deletePage(docId: String, pageId: String) = work(null) {
        change(changeDoc(docId) { d -> d.copy(pages = d.pages.filter { it.id != pageId }) }); vault.deletePage(pageId)
    }

    suspend fun picture(page: Page, full: Boolean): Bitmap? {
        val key = "${page.id}/${page.rev}/$full"
        pictures.get(key)?.let { return it }
        return withContext(Dispatchers.IO) {
            runCatching { Pictures.decode(vault.read("${page.id}.${if (full) Vault.FINISHED else Vault.THUMB}"), if (full) 1500 else 320) }.getOrNull()
        }?.also { pictures.put(key, it) }
    }

    // ---- papers and claims ----

    fun saveDoc(d: Doc, note: String? = "Saved") = work(null) { change(changeDoc(d.id) { old -> d.copy(pages = old.pages) }); if (note != null) say(note) }
    /** With [keepPhoto] the cleaned photo is saved to the phone first. If that fails, nothing is deleted. */
    fun deleteDoc(d: Doc, keepPhoto: Boolean) = work(if (keepPhoto) "Saving the photo" else null) {
        val kept = if (keepPhoto) exporter.saveToPhone(exporter.images(d.title, d)) else null
        withContext(Dispatchers.Main) { leave(Screen.Paper(d.id)) }
        change { s -> s.copy(docs = s.docs.filter { it.id != d.id }) }; d.pages.forEach { vault.deletePage(it.id) }
        if (kept != null) say("Paper deleted. Its photo is in $kept.")
    }

    fun saveCase(c: ClaimCase, new: Boolean) = work(null) {
        val made = if (new) c.copy(id = UUID.randomUUID().toString(), created = System.currentTimeMillis()) else c
        change { s -> s.copy(cases = if (new) s.cases + made else s.cases.map { if (it.id == c.id) made else it }) }
        withContext(Dispatchers.Main) { if (stack.value.last() is Screen.EditClaim) { back(); if (new) open(Screen.Claim(made.id)) } }
    }
    /** Papers are kept; only the folder goes. */
    fun deleteCase(id: String) { leave(Screen.Claim(id)); work(null) { change { s -> s.copy(cases = s.cases.filter { it.id != id }, docs = s.docs.map { if (it.caseId == id) it.copy(caseId = null) else it }) } } }
    /** A null place means loose in the vault. */
    fun moveTo(ids: Set<String>, caseId: String?, folderId: String?) = work(null) { change { s -> s.copy(docs = s.docs.map { if (it.id in ids) it.copy(caseId = caseId, folderId = folderId) else it }) } }

    fun saveFolder(id: String?, name: String) = work(null) {
        val f = Folder(id ?: UUID.randomUUID().toString(), name.trim(), System.currentTimeMillis())
        change { s -> s.copy(folders = if (id == null) s.folders + f else s.folders.map { if (it.id == id) it.copy(name = f.name) else it }) }
        if (id == null) withContext(Dispatchers.Main) { open(Screen.InFolder(f.id)) }
    }
    /** Papers are kept, loose; only the folder goes. */
    fun deleteFolder(id: String) { leave(Screen.InFolder(id)); work(null) { change { s -> s.copy(folders = s.folders.filter { it.id != id }, docs = s.docs.map { if (it.folderId == id) it.copy(folderId = null) else it }) } } }

    // ---- exporting ----

    val hasEthanShare get() = exporter.hasEthanShare()

    private suspend fun give(files: List<File>, to: To, note: String = "", folder: String? = null) {
        if (to == To.SAVE) say("Saved to ${exporter.saveToPhone(files, folder)}.$note") else _shares.send(exporter.shareIntent(files, to == To.ETHAN_SHARE))
    }
    private fun size(files: List<File>) = "%.1f MB".format(files.sumOf { it.length() } / 1e6)

    fun exportPdf(name: String, docs: List<Doc>, limit: SizeLimit, to: To, case: ClaimCase? = null) = work("Making the PDF") {
        val (f, fits) = exporter.pdf(name, docs, limit, case)
        if (!fits) say("The smallest readable version is ${size(listOf(f))}, which is over the limit.")
        give(listOf(f), to, " Size ${size(listOf(f))}")
    }
    /** A whole folder, one PDF per paper. */
    fun exportEach(folder: String, docs: List<Doc>, limit: SizeLimit, to: To) = work("Making ${docs.size} PDFs") {
        val (files, fits) = exporter.separate(docs, limit)
        if (!fits) say("Some papers could not be made small enough for the limit.")
        give(files, to, " ${files.size} files, ${size(files)}", folder)
    }
    fun exportImages(d: Doc, to: To) = work("Making pictures") { give(exporter.images(d.title, d), to) }
    fun exportExpenses(heading: String, docs: List<Doc>, csv: Boolean, to: To) = work("Making the report") {
        val name = "Expenses $heading"
        give(listOf(if (csv) exporter.text("$name.csv", Expenses.csv(docs)) else exporter.expensePdf(name, heading, docs)), to)
    }
    /** The whole vault as one ZIP, folders kept. */
    fun exportAll(to: To) = work("Packing all papers") {
        val s = _state.value ?: return@work
        val groups = s.cases.map { c -> "Claim ${c.title}" to s.docs.filter { it.caseId == c.id } } + s.folders.map { f -> f.name to s.docs.filter { it.folderId == f.id } } +
            listOf("Loose papers" to s.docs.filter { it.caseId == null && it.folderId == null })
        val zip = exporter.zip("EthanScanner papers ${java.time.LocalDate.now()}", groups.filter { it.second.isNotEmpty() })
        give(listOf(zip), to, " Size ${size(listOf(zip))}")
    }

    // ---- settings ----

    fun setLock(on: Boolean) = work(null) { change { it.copy(settings = it.settings.copy(lock = on)) } }

    fun backup(to: Uri, password: String) = work("Making a backup") {
        val s = _state.value ?: return@work
        val r = getApplication<Application>().contentResolver
        (r.openOutputStream(to, "wt") ?: throw IOException("That place cannot be written to.")).use { vault.backup(it, password.toCharArray(), s) }
        change { it.copy(settings = it.settings.copy(lastBackup = System.currentTimeMillis())) }
        say("Backup saved. Keep the password safe: nobody can recover it.")
    }
    fun restore(from: Uri, password: String) = work("Restoring") {
        val r = getApplication<Application>().contentResolver
        saving.withLock {
            val now = _state.value ?: throw IOException("The vault is not open.")
            val new = (r.openInputStream(from) ?: throw IOException("That file cannot be opened.")).use { vault.restore(it, password.toCharArray(), now) }
            _state.value = new
            say("Restored ${new.docs.size - now.docs.size} papers and ${new.cases.size - now.cases.size} claims.")
        }
    }
}
