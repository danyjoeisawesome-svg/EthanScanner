package com.ethanscanner.app.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.ethanscanner.app.AppModel
import com.ethanscanner.app.ScanTarget
import com.ethanscanner.app.Screen
import com.ethanscanner.app.core.*
import com.ethanscanner.app.data.Pictures
import com.ethanscanner.app.data.SizeLimit
import com.ethanscanner.app.data.To

@Composable
fun PapersScreen(model: AppModel, s: VaultState, scan: StartScan) {
    var find by rememberSaveable { mutableStateOf("") }
    var view by rememberSaveable { mutableStateOf("Folders") }
    var naming by rememberSaveable { mutableStateOf(false) }
    val foldersOnly = view == "Folders" && find.isBlank()
    val shown = remember(s.docs, find, view) {
        val q = find.trim().lowercase()
        s.docs.filter { d ->
            (view != "To check" || (!d.checked && d.type.isBill)) && (!foldersOnly || (d.caseId == null && d.folderId == null)) &&
                (q.isEmpty() || q in "${d.title} ${d.type.label} ${d.fields.vendor} ${d.fields.billNo} ${d.fields.gstin} ${d.details.orEmpty().joinToString(" ") { it.label + " " + it.value }}".lowercase() ||
                    d.pages.any { p -> q in p.words.joinToString(" ") { it.text }.lowercase() })
        }.sortedByDescending { it.created }
    }
    val empty = s.docs.isEmpty() && s.cases.isEmpty() && s.folders.isEmpty()
    Frame("EthanScanner", actions = listOf("Setup" to { model.open(Screen.Settings) })) {
        if (empty) Middle("Vault empty", "Scan a hospital bill, invoice or any paper. It is cleaned, read and locked on this phone only.", "Scan a paper") { scan(ScanTarget()) }
        else {
            Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
                Row(Modifier.fillMaxWidth().padding(vertical = 12.dp).background(Crt.Deep).border(2.dp, Crt.White).height(48.dp).padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Say("FIND", color = Crt.Cyan)
                    BasicTextField(find, { find = it }, Modifier.weight(1f).padding(horizontal = 10.dp).semantics { contentDescription = "Search your papers" }, singleLine = true, textStyle = Type.body.copy(color = Crt.White), cursorBrush = SolidColor(Crt.Yellow))
                    if (find.isNotEmpty()) Say("CLEAR", Modifier.press("Clear search") { find = "" }.padding(6.dp, 12.dp), Crt.Yellow)
                }
                Cells(listOf("Folders", "All papers", "To check"), view, { it }) { view = it }
                LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(top = 6.dp, bottom = 12.dp)) {
                    if (foldersOnly) {
                        items(s.folders.sortedBy { it.name.lowercase() }, { "f" + it.id }) { f -> FolderRow(f.name, s.docs.filter { it.folderId == f.id }, false, { model.deleteFolder(f.id) }) { model.open(Screen.InFolder(f.id)) } }
                        items(s.cases.sortedByDescending { it.created }, { "c" + it.id }) { c -> FolderRow(c.title, s.docs.filter { it.caseId == c.id }, true, { model.deleteCase(c.id) }) { model.open(Screen.Claim(c.id)) } }
                        if (shown.isNotEmpty()) item { Say("LOOSE PAPERS", Modifier.padding(top = 16.dp, bottom = 4.dp), Crt.Cyan) }
                    } else if (shown.isEmpty()) item { Say(if (find.isBlank()) "Nothing to check." else "Nothing found.", Modifier.padding(vertical = 18.dp)) }
                    items(shown, { it.id }) { d -> PaperRow(model, d) { model.open(Screen.Paper(d.id)) } }
                }
            }
            Row(Modifier.padding(14.dp, 8.dp), Arrangement.spacedBy(8.dp)) {
                Key("New folder", Modifier.weight(1f), main = false) { naming = true }
                Key("Scan", Modifier.weight(1f)) { scan(ScanTarget()) }
            }
        }
    }
    if (naming) NamePop("New folder", "", "Create", { naming = false }) { model.saveFolder(null, it) }
}

@Composable
private fun NamePop(title: String, start: String, yes: String, close: () -> Unit, go: (String) -> Unit) = Pop(title, close) {
    var name by rememberSaveable { mutableStateOf(start) }
    PopField("Folder name", name) { name = it.take(60) }
    Row(Modifier.padding(top = 14.dp), Arrangement.spacedBy(10.dp)) {
        Key("Cancel", Modifier.weight(1f), main = false, onClick = close)
        Key(yes, Modifier.weight(1f), enabled = name.isNotBlank()) { close(); go(name) }
    }
}

@Composable
fun FolderScreen(model: AppModel, s: VaultState, f: Folder, scan: StartScan) {
    val docs = s.docs.filter { it.folderId == f.id }.sortedByDescending { it.created }
    val loose = s.docs.filter { it.folderId == null && it.caseId == null }
    var pop by remember { mutableStateOf("") }
    Frame(f.name, model::back, listOf("Name" to { pop = "name" }, "Delete" to { pop = "delete" }),
        { Dock { Key("Send whole folder", Modifier.weight(1f), enabled = docs.isNotEmpty()) { pop = "send" } } }) {
        LazyColumn(Modifier.weight(1f).padding(horizontal = 14.dp), contentPadding = PaddingValues(vertical = 14.dp)) {
            item {
                Row(Modifier.padding(bottom = 6.dp), Arrangement.spacedBy(8.dp)) {
                    Key("Scan", Modifier.weight(1f), main = docs.isEmpty()) { scan(ScanTarget(folderId = f.id)) }
                    if (loose.isNotEmpty()) Key("From vault", Modifier.weight(1f), main = false) { pop = "pick" }
                }
                if (docs.isEmpty()) Say("This folder is empty.", Modifier.padding(vertical = 14.dp))
            }
            items(docs, { it.id }) { d -> PaperRow(model, d) { model.open(Screen.Paper(d.id)) } }
        }
    }
    when (pop) {
        "name" -> NamePop("Rename folder", f.name, "Rename", { pop = "" }) { model.saveFolder(f.id, it) }
        "delete" -> Ask("Delete folder", Kind.FOLDER.warning, "Delete", { pop = "" }) { model.deleteFolder(f.id) }
        "pick" -> PickPapers(model, loose, { pop = "" }) { model.moveTo(it, null, f.id) }
        "send" -> ExportPop(model, "Send ${docs.size} ${if (docs.size == 1) "paper" else "papers"}", listOf("each" to "One PDF per paper", "pdf" to "All in one PDF"), { pop = "" }) { kind, limit, to ->
            if (kind == "each") model.exportEach(f.name, docs, limit, to) else model.exportPdf(f.name, docs, limit, to)
        }
    }
}

@Composable
fun PaperScreen(model: AppModel, s: VaultState, d: Doc, scan: StartScan) {
    var dropPaper by remember { mutableStateOf(false) }
    var dropPage by remember { mutableStateOf<Page?>(null) }
    var export by remember { mutableStateOf(false) }
    val pager = rememberPagerState { d.pages.size }
    val page = d.pages.getOrNull(pager.currentPage.coerceAtMost(d.pages.lastIndex.coerceAtLeast(0)))
    val aadhaar = remember(d.pages) { d.pages.any { Aadhaar.maskBoxes(it.words).isNotEmpty() } }

    Frame(d.title, model::back, listOf("Delete" to { dropPaper = true }), { Dock { Key("Save or share", Modifier.weight(1f), enabled = d.pages.isNotEmpty()) { export = true } } }) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(14.dp)) {
            Panel("Page ${pager.currentPage + 1} of ${d.pages.size}") {
                HorizontalPager(pager, Modifier.fillMaxWidth().height(340.dp).background(Crt.Black), pageSpacing = 8.dp) { i ->
                    d.pages.getOrNull(i)?.let { Picture(model, it, true, Modifier.fillMaxSize().padding(6.dp), ContentScale.Fit, "Page ${i + 1}") }
                }
                if (page != null) {
                    Row(Modifier.fillMaxWidth().padding(top = 12.dp), Arrangement.spacedBy(6.dp)) {
                        Key("Turn", Modifier.weight(1f), false) { model.changePage(d.id, page.id, "Turning the page") { it.copy(turns = (it.turns + 1) % 4) } }
                        Key("Crop", Modifier.weight(1f), false) { model.open(Screen.Corners(d.id, page.id)) }
                        Key("Add", Modifier.weight(1f), false) { scan(ScanTarget(docId = d.id)) }
                        if (d.pages.size > 1) Key("Cut", Modifier.weight(1f), false) { dropPage = page }
                    }
                    Say("Clean-up", Modifier.padding(top = 10.dp, bottom = 6.dp), Crt.Cyan)
                    Cells(Look.entries, page.look, { it.label }) { l -> if (page.look != l) model.changePage(d.id, page.id, "Cleaning the photo") { it.copy(look = l) } }
                }
            }
            if (aadhaar) Alarm("Aadhaar number visible", listOf("Hide the first 8 digits before sharing, unless the full number was asked for."), "Hide first 8 digits") { model.hideAadhaar(d.id) }
            Details(model, s, remember(d.id, d.details, d.pages) { DetailReader.complete(d) })
        }
    }
    if (dropPaper) AskDelete(Kind.PAPER, d.title, d.pages.isNotEmpty(), { dropPaper = false }) { model.deleteDoc(d, it) }
    dropPage?.let { p -> Ask("Cut this page", "The page is deleted for good.", "Cut page", { dropPage = null }) { model.deletePage(d.id, p.id) } }
    if (export) ExportPop(model, "Save or share", listOf("pdf" to "PDF", "jpg" to "Pictures (JPG)"), { export = false }) { kind, limit, to -> if (kind == "pdf") model.exportPdf(d.title, listOf(d), limit, to) else model.exportImages(d, to) }
}

@Composable
private fun Details(model: AppModel, s: VaultState, d: Doc) {
    var title by rememberSaveable { mutableStateOf(d.title) }
    var type by rememberSaveable { mutableStateOf(d.type) }
    var category by rememberSaveable { mutableStateOf(d.category) }
    var place by rememberSaveable { mutableStateOf(d.caseId?.let { "c$it" } ?: d.folderId?.let { "f$it" } ?: "") }
    var no by rememberSaveable { mutableStateOf(d.fields.billNo) }
    var date by rememberSaveable { mutableStateOf(Dates.digits(d.fields.date)) }
    var gstin by rememberSaveable { mutableStateOf(d.fields.gstin) }
    var total by rememberSaveable { mutableStateOf(Money.input(d.fields.total)) }
    var cgst by rememberSaveable { mutableStateOf(Money.input(d.fields.cgst)) }
    var sgst by rememberSaveable { mutableStateOf(Money.input(d.fields.sgst)) }
    var igst by rememberSaveable { mutableStateOf(Money.input(d.fields.igst)) }
    var details by rememberSaveable(stateSaver = DetailSaver) { mutableStateOf(d.details.orEmpty()) }
    var adding by remember { mutableStateOf(false) }
    var allText by remember { mutableStateOf(false) }
    // Pages added while this is open can bring new details.
    LaunchedEffect(d.details) { details = details + d.details.orEmpty().filter { n -> details.none { it.label == n.label } } }
    val money = type.isBill || type == DocType.PAYMENT_RECEIPT
    fun bad(v: String) = if (v.isNotBlank() && Money.parse(v) == null) "Not an amount" else null

    Panel(if (d.checked) "Details" else "Details to check", Modifier.padding(top = 14.dp)) {
        if (!d.checked) Note("Read from the photo. Correct anything wrong, then confirm.", Modifier.padding(bottom = 8.dp))
        Field(if (money) "Billed by" else "Name", title) { title = it }
        Choice("Paper", type, DocType.entries, { it.label }) { t ->
            val words = d.pages.map { it.words }
            // Another kind of paper has other details. Anything typed by hand is kept.
            val before = DetailReader.read(words, type); val after = DetailReader.read(words, t)
            details = after.map { n -> details.find { it.label == n.label } ?: n } + details.filter { o -> o !in before && after.none { it.label == o.label } }
            type = t; if (t.medical) category = Category.MEDICAL
            // The amounts were skipped if the app first took this for something other than a bill.
            if ((t.isBill || t == DocType.PAYMENT_RECEIPT) && total.isBlank()) BillReader.read(words, known = t).fields.let { f ->
                total = Money.input(f.total); cgst = Money.input(f.cgst); sgst = Money.input(f.sgst); igst = Money.input(f.igst)
                if (no.isBlank()) no = f.billNo; if (gstin.isBlank()) gstin = f.gstin
            }
        }
        DateField("Date", date) { date = it }
        if (money) {
            Field("Total ₹", total, KeyboardType.Decimal, error = bad(total)) { total = it }
            Field("Bill no.", no, caps = true) { no = it }
        }
        if (type.isBill) {
            Choice("Category", category, Category.entries, { it.label }) { category = it }
            Field("GSTIN", gstin, caps = true, error = if (gstin.isNotBlank() && !Gstin.isValid(gstin)) "Not a valid GSTIN" else null) { gstin = it.uppercase().trim() }
            Field("CGST ₹", cgst, KeyboardType.Decimal, error = bad(cgst)) { cgst = it }
            Field("SGST ₹", sgst, KeyboardType.Decimal, error = bad(sgst)) { sgst = it }
            Field("IGST ₹", igst, KeyboardType.Decimal, error = bad(igst)) { igst = it }
        }
        Say("Also on this paper", Modifier.padding(top = 14.dp, bottom = 4.dp), Crt.Yellow)
        if (details.isEmpty()) Note("No other details found. Add your own, or open all the text.", Modifier.padding(bottom = 4.dp))
        details.forEach { one -> key(one.label) { DetailField(one.label, one.value, { details = details.filter { it.label != one.label } }) { v -> details = details.map { if (it.label == one.label) it.copy(value = v) else it } } } }
        Row(Modifier.padding(top = 6.dp, bottom = 10.dp), Arrangement.spacedBy(8.dp)) {
            Key("Add detail", Modifier.weight(1f), main = false) { adding = true }
            Key("All text", Modifier.weight(1f), main = false) { allText = true }
        }
        val places = listOf("" to "No folder") + s.cases.map { "c${it.id}" to "Claim: ${it.title}" } + s.folders.map { "f${it.id}" to it.name }
        if (places.size > 1) Choice("Keep in", place, places.map { it.first }, { p -> places.find { it.first == p }?.second ?: "No folder" }) { place = it }
        Key(if (d.checked) "Save details" else "Details are correct", Modifier.fillMaxWidth().padding(top = 12.dp), main = !d.checked, enabled = !dateBad(date) && listOf(total, cgst, sgst, igst).all { bad(it) == null }) {
            val name = title.trim().ifBlank { type.label }
            model.saveDoc(d.copy(title = name, details = details.map { it.copy(value = it.value.trim()) }.filter { it.value.isNotEmpty() }, type = type, category = category, checked = true,
                caseId = place.takeIf { it.startsWith("c") }?.drop(1), folderId = place.takeIf { it.startsWith("f") }?.drop(1),
                fields = BillFields(if (money) name else "", no.trim(), Dates.fromDigits(date), gstin, Money.parse(cgst), Money.parse(sgst), Money.parse(igst), Money.parse(total))))
        }
    }
    if (adding) AddDetailPop(details.map { it.label }, { adding = false }) { details = details + it }
    if (allText) AllTextPop(model, d) { allText = false }
}

private val DetailSaver = listSaver<List<Detail>, String>({ l -> l.flatMap { listOf(it.label, it.value) } }, { l -> l.chunked(2) { Detail(it[0], it[1]) } })

@Composable
private fun AddDetailPop(taken: List<String>, close: () -> Unit, add: (Detail) -> Unit) = Pop("Add detail", close) {
    var label by rememberSaveable { mutableStateOf("") }
    var value by rememberSaveable { mutableStateOf("") }
    val twice = taken.any { it.equals(label.trim(), true) }
    PopField("Name, like Policy no.", label) { label = it.take(40) }
    PopField("Detail", value) { value = it }
    if (twice) Note("That name is already on the list.")
    Row(Modifier.padding(top = 14.dp), Arrangement.spacedBy(10.dp)) {
        Key("Cancel", Modifier.weight(1f), main = false, onClick = close)
        Key("Add", Modifier.weight(1f), enabled = label.isNotBlank() && value.isNotBlank() && !twice) { close(); add(Detail(label.trim(), value.trim())) }
    }
}

/** Everything the reader saw, for papers whose details are not laid out as labels. */
@Composable
private fun AllTextPop(model: AppModel, d: Doc, close: () -> Unit) = Pop("All text", close) {
    val text = remember(d.pages) { d.pages.joinToString("\n\n") { p -> BillReader.rows(p.words).joinToString("\n") } }
    val context = LocalContext.current
    Column(Modifier.heightIn(max = 440.dp).verticalScroll(rememberScrollState())) {
        SelectionContainer { Say(text.ifBlank { "No text was found on this paper." }) }
    }
    Row(Modifier.padding(top = 14.dp), Arrangement.spacedBy(10.dp)) {
        Key("Close", Modifier.weight(1f), main = false, onClick = close)
        Key("Copy all", Modifier.weight(1f), enabled = text.isNotBlank()) {
            context.getSystemService(android.content.ClipboardManager::class.java).setPrimaryClip(android.content.ClipData.newPlainText("Paper text", text))
            close(); model.say("Text copied.")
        }
    }
}

/** [kinds] are the shapes the export can take: a key for the caller and what the person reads. */
@Composable
fun ExportPop(model: AppModel, title: String, kinds: List<Pair<String, String>>, close: () -> Unit, go: (String, SizeLimit, To) -> Unit) = Pop(title, close) {
    var kind by remember { mutableStateOf(kinds.first().first) }
    var limit by remember { mutableStateOf(SizeLimit.BEST) }
    kinds.forEach { (k, name) -> PopTick(name, kind == k) { kind = k } }
    Box(Modifier.fillMaxWidth().padding(vertical = 8.dp).height(2.dp).background(Crt.Black))
    if (kind != "jpg") {
        Say(if (kind == "each") "SIZE OF EACH PDF" else "PDF SIZE"); Note("Insurer websites often refuse large files.")
        SizeChoice(limit) { limit = it }
        Box(Modifier.fillMaxWidth().padding(vertical = 8.dp).height(2.dp).background(Crt.Black))
    }
    SendKeys(model) { to -> close(); go(kind, limit, to) }
}

@Composable
fun CornersScreen(model: AppModel, at: Screen.Corners) {
    val whole = listOf(0f to 0f, 1f to 0f, 1f to 1f, 0f to 1f)
    var c by remember { mutableStateOf(whole) }
    val bmp by produceState<android.graphics.Bitmap?>(null, at.pageId) {
        value = runCatching { model.original(at.pageId) }.onFailure { model.say("This photo could not be opened.") }.getOrNull()?.also { b -> Pictures.findCorners(b)?.let { c = it } }
    }
    Frame("Crop", model::back, bottom = {
        Dock {
            Key("Whole photo", Modifier.weight(1f), main = false) { c = whole }
            Key("Straighten", Modifier.weight(1f), enabled = bmp != null && convex(c)) { model.crop(at.docId, at.pageId, c) }
        }
    }) {
        Say("Drag each square to a corner of the paper.", Modifier.padding(14.dp))
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth().padding(24.dp), Alignment.Center) {
            val b = bmp ?: return@BoxWithConstraints
            val k = minOf(maxWidth / b.width, maxHeight / b.height)
            Box(Modifier.size(k * b.width, k * b.height)) {
                Image(b.asImageBitmap(), "Original photo", Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds)
                Canvas(Modifier.fillMaxSize().pointerInput(Unit) {
                    var i = -1
                    detectDragGestures({ p -> i = c.indices.minBy { (Offset(c[it].first * size.width, c[it].second * size.height) - p).getDistanceSquared() } }) { ch, by ->
                        ch.consume()
                        c = c.mapIndexed { j, v -> if (j == i) (v.first + by.x / size.width).coerceIn(0f, 1f) to (v.second + by.y / size.height).coerceIn(0f, 1f) else v }
                    }
                }) {
                    val p = c.map { Offset(it.first * size.width, it.second * size.height) }
                    for (i in 0..3) { drawLine(Crt.Black, p[i], p[(i + 1) % 4], 6.dp.toPx()); drawLine(Crt.Yellow, p[i], p[(i + 1) % 4], 2.dp.toPx()) }
                    fun square(at: Offset, side: Float, color: androidx.compose.ui.graphics.Color) = drawRect(color, at - Offset(side / 2, side / 2), Size(side, side))
                    p.forEach { square(it, 26.dp.toPx(), Crt.Black); square(it, 20.dp.toPx(), Crt.Yellow) }
                }
            }
        }
    }
}

private fun convex(c: List<Pair<Float, Float>>) = c.indices.all { i ->
    val a = c[i]; val b = c[(i + 1) % 4]; val d = c[(i + 2) % 4]
    (b.first - a.first) * (d.second - b.second) - (b.second - a.second) * (d.first - b.first) > 0.002f
}
