package com.ethanscanner.app.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.input.*
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.ethanscanner.app.AppModel
import com.ethanscanner.app.core.*
import com.ethanscanner.app.data.SizeLimit
import com.ethanscanner.app.data.To

// ---- drawing ----

/** Two thin rules with a gap, like the box characters on an old text screen. */
fun Modifier.doubleRule(color: Color) = drawBehind {
    val t = 1.5.dp.toPx(); val gap = 4.dp.toPx()
    for (i in listOf(t / 2, t / 2 + gap)) drawRect(color, Offset(i, i), Size(size.width - 2 * i, size.height - 2 * i), style = Stroke(t))
}

/** The size must be given: by default drawRect stops at the box's own edge. */
fun Modifier.hardShadow(by: Dp) = drawBehind { drawRect(Crt.Black, Offset(by.toPx(), by.toPx()), size) }

fun Modifier.ruleBelow(color: Color = Crt.Dim.copy(alpha = .45f)) = drawBehind { drawRect(color, Offset(0f, size.height - 1.dp.toPx()), Size(size.width, 1.dp.toPx())) }

/** Whole-row press feedback: the row flips colour, as a selected line did. */
fun Modifier.press(label: String? = null, role: Role? = Role.Button, enabled: Boolean = true, hold: (() -> Unit)? = null, onClick: () -> Unit) = composed {
    val src = remember { MutableInteractionSource() }; val down by src.collectIsPressedAsState()
    background(if (down) Color(0x6655FFFF) else Color.Transparent).combinedClickable(src, null, enabled, label, role, onLongClickLabel = hold?.let { "Options" }, onLongClick = hold, onClick = onClick)
}

// ---- text ----

@Composable
fun Say(text: String, modifier: Modifier = Modifier, color: Color = LocalContentColor.current, small: Boolean = false, right: Boolean = false, lines: Int = Int.MAX_VALUE) =
    Text(text, modifier, color, style = if (small) Type.small else Type.body, textAlign = if (right) TextAlign.End else null, maxLines = lines, overflow = TextOverflow.Ellipsis)

@Composable
fun Note(text: String, modifier: Modifier = Modifier) = Say(text, modifier, if (LocalContentColor.current == Crt.Black) Crt.Black else Crt.Dim, small = true)

@Composable
fun Big(text: String, modifier: Modifier = Modifier) = Text(text, modifier, Crt.Yellow, style = Type.big, maxLines = 1)

// ---- frame of a screen ----

@Composable
fun Frame(title: String, back: (() -> Unit)? = null, actions: List<Pair<String, () -> Unit>> = emptyList(), bottom: @Composable () -> Unit = {}, content: @Composable ColumnScope.() -> Unit) =
    Column(Modifier.fillMaxSize().background(Crt.Blue)) {
        Row(Modifier.fillMaxWidth().background(Crt.Grey).statusBarsPadding().height(48.dp), verticalAlignment = Alignment.CenterVertically) {
            CompositionLocalProvider(LocalContentColor provides Crt.Black) {
                if (back != null) { BarKey("<", "Back", back); Box(Modifier.width(2.dp).fillMaxHeight().background(Crt.Black)) }
                Say(title.uppercase(), Modifier.weight(1f).padding(horizontal = 14.dp).semantics { heading() }, lines = 1)
                actions.forEach { (name, go) -> Box(Modifier.width(2.dp).fillMaxHeight().background(Crt.Black)); BarKey(name, name, go) }
            }
        }
        Column(Modifier.weight(1f).fillMaxWidth(), content = content)
        bottom()
    }

@Composable
private fun BarKey(text: String, says: String, go: () -> Unit) =
    Box(Modifier.fillMaxHeight().widthIn(min = 48.dp).press(says, onClick = go).clearAndSetSemantics { contentDescription = says; role = Role.Button; onClick { go(); true } }.padding(horizontal = 12.dp), Alignment.Center) { Say(text.uppercase()) }

/** The grey bar that holds a screen's main key. */
@Composable
fun Dock(content: @Composable RowScope.() -> Unit) = Row(Modifier.fillMaxWidth().background(Crt.Grey).navigationBarsPadding().padding(12.dp, 8.dp), Arrangement.spacedBy(10.dp), content = content)

@Composable
fun Tabs(names: List<String>, on: Int, go: (Int) -> Unit) = Row(Modifier.fillMaxWidth().background(Crt.Grey).navigationBarsPadding().height(56.dp)) {
    names.forEachIndexed { i, n ->
        if (i > 0) Box(Modifier.width(2.dp).fillMaxHeight().background(Crt.Black))
        Box(Modifier.weight(1f).fillMaxHeight().background(if (i == on) Crt.Black else Crt.Grey).selectable(i == on, role = Role.Tab, interactionSource = null, indication = null) { go(i) }, Alignment.Center) {
            Say(n.uppercase(), color = if (i == on) Crt.Yellow else Crt.Black)
        }
    }
}

// ---- boxes and keys ----

@Composable
fun Panel(title: String?, modifier: Modifier = Modifier, line: Color = Crt.White, fill: Color = Crt.Blue, content: @Composable ColumnScope.() -> Unit) = Box(modifier.fillMaxWidth()) {
    Column(Modifier.fillMaxWidth().padding(top = if (title != null) 11.dp else 0.dp).background(fill).doubleRule(line).padding(14.dp, if (title != null) 18.dp else 14.dp, 14.dp, 14.dp), content = content)
    if (title != null) Say(title.uppercase(), Modifier.padding(start = 14.dp).background(fill).padding(horizontal = 8.dp).semantics { heading() }, line, lines = 1)
}

/** A key with a hard shadow that it covers when pressed. */
@Composable
fun Key(text: String, modifier: Modifier = Modifier, main: Boolean = true, enabled: Boolean = true, onClick: () -> Unit) {
    val src = remember { MutableInteractionSource() }; val down by src.collectIsPressedAsState()
    val drop = 4.dp
    Box(modifier.clickable(src, null, enabled, role = Role.Button, onClick = onClick).padding(end = drop, bottom = drop)) {
        val face = if (!enabled) Crt.Grey else if (main) Crt.Yellow else Crt.White
        Box(Modifier.fillMaxWidth().then(if (enabled && !down) Modifier.hardShadow(drop) else Modifier)
            .offset(if (down) drop else 0.dp, if (down) drop else 0.dp).background(face).border(2.dp, if (enabled) Crt.Black else Color(0xFF7A7A7A)).heightIn(min = 46.dp).padding(12.dp, 8.dp), Alignment.Center) {
            Text(text.uppercase(), color = if (enabled) Crt.Black else Color(0xFF555555), style = Type.body, textAlign = TextAlign.Center)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun <T> Cells(options: List<T>, on: T, name: (T) -> String, modifier: Modifier = Modifier, pick: (T) -> Unit) = FlowRow(modifier, Arrangement.spacedBy((-2).dp), Arrangement.spacedBy((-2).dp)) {
    options.forEach { o ->
        Box(Modifier.background(if (o == on) Crt.Cyan else Crt.Blue).border(2.dp, Crt.White).selectable(o == on, role = Role.RadioButton, interactionSource = null, indication = null) { pick(o) }.heightIn(min = 44.dp).padding(horizontal = 11.dp), Alignment.Center) {
            Say(name(o), color = if (o == on) Crt.Black else Crt.White)
        }
    }
}

/** Progress in whole blocks: one per paper. */
@Composable
fun Blocks(done: Int, all: Int, modifier: Modifier = Modifier, color: Color = Crt.Yellow, height: Dp = 16.dp) = Canvas(modifier.fillMaxWidth().height(height).clearAndSetSemantics {}) {
    val n = all.coerceAtLeast(1); val gap = 3.dp.toPx(); val w = (size.width - gap * (n - 1)) / n
    for (i in 0 until n) drawRect(if (i < done) color else Crt.Deep, Offset(i * (w + gap), 0f), Size(w, size.height))
}

// ---- forms ----

private val labelWidth = 118.dp

@Composable
private fun FormRow(label: String, error: String?, content: @Composable BoxScope.() -> Unit) = Column(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Say(label, Modifier.width(labelWidth).padding(end = 8.dp), Crt.Cyan)
        Box(Modifier.weight(1f).background(Crt.Deep).border(if (error != null) 2.dp else 1.dp, if (error != null) Crt.Yellow else Crt.Dim).heightIn(min = 46.dp), Alignment.CenterStart, content = content)
    }
    if (error != null) Say("! $error", Modifier.padding(start = labelWidth, top = 2.dp), Crt.Yellow, small = true)
}

@Composable
fun Field(label: String, value: String, keys: KeyboardType = KeyboardType.Text, caps: Boolean = false, error: String? = null, hint: String = "", look: VisualTransformation = VisualTransformation.None, onChange: (String) -> Unit) =
    FormRow(label, error) {
        if (value.isEmpty() && hint.isNotEmpty()) Say(hint, Modifier.padding(horizontal = 10.dp).clearAndSetSemantics {}, Crt.Dim)
        BasicTextField(value, onChange, Modifier.fillMaxWidth().padding(10.dp, 11.dp).semantics { contentDescription = label }, singleLine = true, visualTransformation = look,
            textStyle = Type.body.copy(color = Crt.White), cursorBrush = SolidColor(Crt.Yellow),
            keyboardOptions = KeyboardOptions(if (caps) KeyboardCapitalization.Characters else KeyboardCapitalization.Words, keyboardType = keys))
    }

/** One detail read from a paper. Long values wrap; X takes the detail off the list. */
@Composable
fun DetailField(label: String, value: String, remove: () -> Unit, onChange: (String) -> Unit) = FormRow(label, null) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        BasicTextField(value, onChange, Modifier.weight(1f).padding(10.dp, 11.dp).semantics { contentDescription = label }, textStyle = Type.body.copy(color = Crt.White), cursorBrush = SolidColor(Crt.Yellow),
            keyboardOptions = KeyboardOptions(KeyboardCapitalization.Words))
        Say("X", Modifier.press("Remove $label", onClick = remove).semantics { contentDescription = "Remove $label" }.padding(14.dp, 11.dp), Crt.Yellow)
    }
}

/** Typed as digits; the slashes appear by themselves. */
@Composable
fun DateField(label: String, digits: String, onChange: (String) -> Unit) =
    Field(label, digits, KeyboardType.Number, error = if (dateBad(digits)) "Use day, month, year" else null, hint = "DD/MM/YYYY", look = Slashes) { onChange(it.filter(Char::isDigit).take(8)) }

fun dateBad(digits: String) = digits.isNotEmpty() && Dates.fromDigits(digits) == null

private object Slashes : VisualTransformation {
    override fun filter(text: AnnotatedString): TransformedText {
        val d = text.text
        val shown = buildString { d.forEachIndexed { i, c -> if (i == 2 || i == 4) append('/'); append(c) } }
        return TransformedText(AnnotatedString(shown), object : OffsetMapping {
            override fun originalToTransformed(offset: Int) = (offset + (if (offset > 2) 1 else 0) + (if (offset > 4) 1 else 0)).coerceAtMost(shown.length)
            override fun transformedToOriginal(offset: Int) = (offset - (if (offset > 2) 1 else 0) - (if (offset > 5) 1 else 0)).coerceIn(0, d.length)
        })
    }
}

@Composable
fun <T> Choice(label: String, value: T, options: List<T>, name: (T) -> String, onChange: (T) -> Unit) {
    var open by remember { mutableStateOf(false) }
    FormRow(label, null) {
        Row(Modifier.fillMaxWidth().press("Change $label") { open = true }.padding(10.dp, 11.dp)) { Say(name(value), Modifier.weight(1f), lines = 2); Say("...", color = Crt.Yellow) }
    }
    if (open) Pop(label, { open = false }) {
        Column(Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState())) {
            options.forEach { o ->
                Say(name(o), Modifier.fillMaxWidth().background(if (o == value) Crt.Black else Color.Transparent).press { open = false; onChange(o) }.padding(12.dp, 12.dp), if (o == value) Crt.Yellow else Crt.Black)
            }
        }
    }
}

@Composable
fun Tick(text: String, on: Boolean, change: (Boolean) -> Unit) = Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(on, role = Role.Checkbox, onValueChange = change), verticalAlignment = Alignment.CenterVertically) {
    Say(if (on) "[X]" else "[ ]", Modifier.padding(end = 10.dp).clearAndSetSemantics {}, Crt.Yellow); Say(text)
}

// ---- pop-ups ----

@Composable
fun Pop(title: String, close: () -> Unit, content: @Composable ColumnScope.() -> Unit) = Dialog(close, DialogProperties(usePlatformDefaultWidth = false)) {
    CompositionLocalProvider(LocalContentColor provides Crt.Black) {
        Box(Modifier.padding(18.dp).fillMaxWidth().hardShadow(8.dp)) { Panel(title, line = Crt.Black, fill = Crt.Grey, content = content) }
    }
}

@Composable
fun Ask(title: String, body: String, yes: String, close: () -> Unit, onYes: () -> Unit) = Pop(title, close) {
    Say(body, Modifier.padding(bottom = 16.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { Key("Cancel", Modifier.weight(1f), main = false, onClick = close); Key(yes, Modifier.weight(1f)) { close(); onYes() } }
}

/** What can be deleted from a list or its own screen, and what the person is told first. */
enum class Kind(val label: String, val warning: String) {
    PAPER("paper", "The paper is removed from your vault for good."),
    FOLDER("folder", "The folder goes, but its papers stay in your vault."),
    CLAIM("claim", "The claim folder goes, but its papers stay in your vault."),
}

/** Opened by a long press on a row. Deleting always asks once more. */
@Composable
fun HeldMenu(kind: Kind, name: String, close: () -> Unit, open: () -> Unit, savePhoto: (() -> Unit)? = null, delete: (keepPhoto: Boolean) -> Unit) {
    var sure by remember { mutableStateOf(false) }
    if (sure) AskDelete(kind, name, savePhoto != null, close, delete)
    else Pop(kind.label, close) {
        Say(name, Modifier.padding(bottom = 14.dp), lines = 2)
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Key("Open", Modifier.fillMaxWidth()) { close(); open() }
            if (savePhoto != null) Key("Save photo to phone", Modifier.fillMaxWidth(), main = false) { close(); savePhoto() }
            Key("Delete", Modifier.fillMaxWidth(), main = false) { sure = true }
            Key("Cancel", Modifier.fillMaxWidth(), main = false, onClick = close)
        }
    }
}

@Composable
fun AskDelete(kind: Kind, name: String, hasPhoto: Boolean, close: () -> Unit, delete: (keepPhoto: Boolean) -> Unit) = Pop("Delete ${kind.label}", close) {
    var keep by remember { mutableStateOf(false) }
    Say(name, lines = 2)
    Say(kind.warning, Modifier.padding(vertical = 10.dp))
    if (hasPhoto) {
        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(keep, role = Role.Checkbox, onValueChange = { keep = it }), verticalAlignment = Alignment.CenterVertically) {
            Say(if (keep) "[X]" else "[ ]", Modifier.padding(end = 10.dp).clearAndSetSemantics {}); Say("Keep the photo on this phone")
        }
        Note(if (keep) "Saved in Pictures/EthanScanner. It is not locked there, so other apps can see it." else "The photo is deleted too.")
    }
    Row(Modifier.padding(top = 16.dp), Arrangement.spacedBy(10.dp)) { Key("Cancel", Modifier.weight(1f), main = false, onClick = close); Key("Delete", Modifier.weight(1f)) { close(); delete(keep) } }
}

@Composable
fun Alarm(title: String, body: List<String>, action: String? = null, go: () -> Unit = {}) = Panel(title, Modifier.padding(top = 12.dp), Crt.White, Crt.Red) {
    body.forEach { Say("* $it", Modifier.padding(bottom = 4.dp)) }
    if (action != null) Key(action, Modifier.fillMaxWidth().padding(top = 6.dp), onClick = go)
}

// ---- papers ----

@Composable
fun Picture(model: AppModel, page: Page, full: Boolean, modifier: Modifier, scale: ContentScale, label: String?) {
    val bmp by produceState<android.graphics.Bitmap?>(null, page.id, page.rev, full) { value = model.picture(page, full) }
    Box(modifier, contentAlignment = Alignment.Center) { bmp?.let { Image(it.asImageBitmap(), label, Modifier.fillMaxSize(), contentScale = scale) } }
}

@Composable
fun PaperRow(model: AppModel, d: Doc, mark: String? = null, onClick: () -> Unit) {
    val ink = LocalContentColor.current; val onGrey = ink == Crt.Black
    var held by remember { mutableStateOf(false) }
    if (held) HeldMenu(Kind.PAPER, d.title, { held = false }, onClick, if (d.pages.isEmpty()) null else ({ model.exportImages(d, To.SAVE) })) { model.deleteDoc(d, it) }
    Row(Modifier.fillMaxWidth().ruleBelow(if (onGrey) Crt.Black else Crt.Dim.copy(alpha = .45f)).press(hold = if (mark == null) ({ held = true }) else null, onClick = onClick).padding(vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
        if (mark != null) Say(mark, Modifier.padding(end = 10.dp))
        val thumb = Modifier.size(42.dp, 54.dp).background(Crt.White).border(2.dp, if (onGrey) Crt.Black else Crt.White)
        d.pages.firstOrNull()?.let { Picture(model, it, false, thumb, ContentScale.Crop, null) } ?: Box(thumb)
        Column(Modifier.weight(1f).padding(start = 12.dp)) {
            Say(d.title, lines = 1)
            Row {
                Note(if (d.type.label != d.title) d.type.label else if (d.pages.size > 1) "${d.pages.size} pages" else "1 page", Modifier.weight(1f))
                d.fields.total?.let { Say(Money.rupees(it), color = if (onGrey) Crt.Black else Crt.Yellow) }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Note(Dates.show(d.fields.date).ifEmpty { "No date" }, Modifier.weight(1f))
                if (!d.checked && d.type.isBill) Say("CHECK", Modifier.background(Crt.Red).padding(horizontal = 6.dp), Crt.White, small = true)
            }
        }
    }
}

/** A folder or claim, drawn as a square-cornered folder. */
@Composable
fun FolderRow(name: String, docs: List<Doc>, claim: Boolean, delete: () -> Unit, onClick: () -> Unit) {
    var held by remember { mutableStateOf(false) }
    if (held) HeldMenu(if (claim) Kind.CLAIM else Kind.FOLDER, name, { held = false }, onClick) { delete() }
    FolderLine(name, docs, claim, { held = true }, onClick)
}

@Composable
private fun FolderLine(name: String, docs: List<Doc>, claim: Boolean, hold: () -> Unit, onClick: () -> Unit) = Row(Modifier.fillMaxWidth().ruleBelow().press("Open folder", hold = hold, onClick = onClick).padding(vertical = 11.dp), verticalAlignment = Alignment.CenterVertically) {
    Canvas(Modifier.size(42.dp, 34.dp)) {
        val u = size.width / 14
        drawRect(Crt.Yellow, Offset(0f, 0f), Size(6 * u, 3 * u)); drawRect(Crt.Yellow, Offset(0f, 2 * u), Size(size.width, size.height - 2 * u))
        drawRect(Crt.Black, Offset(u, 4 * u), Size(size.width - 2 * u, u / 2))
    }
    Column(Modifier.weight(1f).padding(start = 12.dp)) {
        Say(name, lines = 1)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Note(if (docs.size == 1) "1 paper" else "${docs.size} papers")
            if (claim) Say("CLAIM", Modifier.padding(start = 10.dp).background(Crt.Cyan).padding(horizontal = 6.dp), Crt.Black, small = true)
            val sum = docs.filter { it.type.isBill }.sumOf { it.fields.total ?: 0 }
            Say(if (sum > 0) Money.rupees(sum) else "", Modifier.weight(1f), Crt.Yellow, right = true)
        }
    }
}

/** The ways out of the vault, at the foot of every export pop-up. */
@Composable
fun SendKeys(model: AppModel, go: (To) -> Unit) = Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
    val direct = remember { model.hasEthanShare }
    Note("These copies are not locked. The ones in your vault stay locked.")
    if (direct) Key("Send to EthanShare", Modifier.fillMaxWidth()) { go(To.ETHAN_SHARE) }
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Key("Save", Modifier.weight(1f), main = false) { go(To.SAVE) }
        Key(if (direct) "Other app" else "Share", Modifier.weight(1f), main = !direct) { go(To.SHARE) }
    }
}

@Composable
fun PopField(label: String, value: String, secret: Boolean = false, change: (String) -> Unit) = Column(Modifier.padding(vertical = 4.dp)) {
    Say(label)
    BasicTextField(value, change, Modifier.fillMaxWidth().background(Crt.Deep).border(2.dp, Crt.Black).padding(12.dp).semantics { contentDescription = label }, singleLine = true, textStyle = Type.body.copy(color = Crt.White),
        cursorBrush = SolidColor(Crt.Yellow), visualTransformation = if (secret) PasswordVisualTransformation('*') else VisualTransformation.None,
        keyboardOptions = KeyboardOptions(KeyboardCapitalization.Sentences, keyboardType = if (secret) KeyboardType.Password else KeyboardType.Text))
}

/** Tick papers from elsewhere in the vault to bring them into a claim or folder. */
@Composable
fun PickPapers(model: AppModel, docs: List<Doc>, close: () -> Unit, add: (Set<String>) -> Unit) = Pop("Add from vault", close) {
    var on by remember { mutableStateOf(setOf<String>()) }
    LazyColumn(Modifier.heightIn(max = 420.dp)) {
        items(docs.sortedByDescending { it.created }, { it.id }) { d -> PaperRow(model, d, if (d.id in on) "[X]" else "[ ]") { on = if (d.id in on) on - d.id else on + d.id } }
    }
    Row(Modifier.padding(top = 14.dp), Arrangement.spacedBy(10.dp)) {
        Key("Cancel", Modifier.weight(1f), main = false, onClick = close)
        Key("Add ${on.size}", Modifier.weight(1f), enabled = on.isNotEmpty()) { close(); add(on) }
    }
}

@Composable
fun SizeChoice(limit: SizeLimit, pick: (SizeLimit) -> Unit) = Column { SizeLimit.entries.forEach { l -> PopTick(l.label, limit == l) { pick(l) } } }

/** One-of-many row inside a grey pop-up. */
@Composable
fun PopTick(text: String, on: Boolean, pick: () -> Unit) = Row(Modifier.fillMaxWidth().heightIn(min = 44.dp).selectable(on, role = Role.RadioButton, interactionSource = null, indication = null, onClick = pick), verticalAlignment = Alignment.CenterVertically) {
    Say(if (on) "(*)" else "( )", Modifier.padding(end = 10.dp).clearAndSetSemantics {}); Say(text)
}
