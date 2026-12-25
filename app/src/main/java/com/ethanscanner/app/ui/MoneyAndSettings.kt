package com.ethanscanner.app.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.ethanscanner.app.AppModel
import com.ethanscanner.app.Screen
import com.ethanscanner.app.core.*
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private fun day(ms: Long): LocalDate = Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).toLocalDate()
private fun day(d: Doc): LocalDate = Dates.parseIso(d.fields.date) ?: day(d.created)

@Composable
fun ExpensesScreen(model: AppModel, s: VaultState) {
    val bills = s.docs.filter { it.type.isBill }
    val years = (bills.map { Dates.fyStart(day(it)) } + Dates.fyStart(LocalDate.now())).distinct().sortedDescending()
    var year by rememberSaveable { mutableStateOf(years.first()) }
    var month by rememberSaveable { mutableStateOf(0) } // 0 is the whole year
    var category by rememberSaveable { mutableStateOf<Category?>(null) }
    var export by remember { mutableStateOf(false) }
    fun monthName(m: Int) = if (m == 0) "Whole year" else LocalDate.of(if (m >= 4) year else year + 1, m, 1).format(DateTimeFormatter.ofPattern("MMM yyyy", Locale.ENGLISH))
    val period = bills.filter { Dates.fyStart(day(it)) == year && (month == 0 || day(it).monthValue == month) }
    val shown = period.filter { category == null || it.category == category }.sortedByDescending { day(it) }
    val heading = (if (month == 0) Dates.fyLabel(year) else monthName(month)) + (category?.let { ", ${it.label}" } ?: "")
    Frame("Expenses", actions = if (shown.isEmpty()) emptyList() else listOf("Export" to { export = true })) {
        if (bills.isEmpty()) Middle("No bills yet", "Bills and invoices you scan are added up here by month, category and GST.")
        else LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(14.dp)) {
            item {
                Choice("Year", year, years, Dates::fyLabel) { year = it }
                Choice("Month", month, listOf(0) + (4..12) + (1..3), ::monthName) { month = it }
                Panel("Spent", Modifier.padding(top = 12.dp)) {
                    Big(Money.rupees(shown.sumOf { it.fields.total ?: 0 }))
                    Say("${shown.size} ${if (shown.size == 1) "bill" else "bills"}, GST ${Money.rupees(shown.sumOf { it.fields.gst })}")
                    val twice = ClaimRules.duplicates(shown).size
                    if (twice > 0) Say("CHECK: $twice ${if (twice == 1) "bill looks" else "bills look"} scanned twice, so the total is too high.", Modifier.padding(top = 8.dp), Crt.Yellow)
                }
                val sums = period.groupBy { it.category }.mapValues { e -> e.value.sumOf { it.fields.total ?: 0 } }.toList().sortedByDescending { it.second }
                val top = sums.maxOfOrNull { it.second }?.coerceAtLeast(1) ?: 1
                if (sums.isNotEmpty()) Panel("By category", Modifier.padding(vertical = 14.dp)) {
                    sums.forEach { (c, v) ->
                        val on = category == c
                        Column(Modifier.fillMaxWidth().background(if (on) Crt.Cyan else Color.Transparent).press(if (on) "Show all" else "Show only ${c.label}") { category = if (on) null else c }.padding(6.dp, 8.dp)) {
                            Row { Say(c.label, Modifier.weight(1f), if (on) Crt.Black else Crt.White); Say(Money.rupees(v), color = if (on) Crt.Black else Crt.Yellow) }
                            Blocks(((v * 20 + top - 1) / top).toInt(), 20, Modifier.padding(top = 5.dp), if (on) Crt.White else Crt.Cyan, 10.dp)
                        }
                    }
                }
            }
            items(shown, { it.id }) { d -> PaperRow(model, d) { model.open(Screen.Paper(d.id)) } }
        }
    }
    if (export) Pop("Export", { export = false }) {
        var csv by remember { mutableStateOf(false) }
        Say(heading)
        PopTick("PDF report", !csv) { csv = false }; PopTick("Excel sheet (CSV)", csv) { csv = true }
        Spacer(Modifier.height(10.dp))
        SendKeys(model) { to -> export = false; model.exportExpenses(heading, shown, csv, to) }
    }
}

@Composable
fun SettingsScreen(model: AppModel, s: VaultState, unlock: (() -> Unit) -> Unit, canLock: () -> Boolean) {
    var ask by rememberSaveable { mutableStateOf<String?>(null) } // "backup" or "restore"
    var password by remember { mutableStateOf("") }
    var sendAll by remember { mutableStateOf(false) }
    var licences by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { u -> if (u != null) model.backup(u, password); password = "" }
    val load = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { u -> if (u != null) model.restore(u, password); password = "" }
    Frame("Setup", model::back) {
        Column(Modifier.weight(1f).navigationBarsPadding().verticalScroll(rememberScrollState()).padding(14.dp), Arrangement.spacedBy(14.dp)) {
            Panel("Vault lock") {
                Say("Ask for fingerprint or PIN. Also hides papers from screenshots and recent apps.", Modifier.padding(bottom = 10.dp))
                Cells(listOf(true, false), s.settings.lock, { if (it) "  ON  " else "  OFF  " }) { on ->
                    if (on != s.settings.lock) { if (on && !canLock()) model.say("Set a screen lock on this phone first.") else unlock { model.unlocked.value = true; model.setLock(on) } }
                }
            }
            Panel("Backup") {
                Say("Your papers are only on this phone. If it is lost or reset, a backup is the only way to get them back.")
                Say(if (s.settings.lastBackup == 0L) "NEVER BACKED UP" else "Last backup ${Dates.show(day(s.settings.lastBackup).toString())}", Modifier.padding(vertical = 10.dp), Crt.Yellow)
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { Key("Restore", Modifier.weight(1f), main = false) { ask = "restore" }; Key("Back up", Modifier.weight(1f), enabled = s.docs.isNotEmpty() || s.cases.isNotEmpty()) { ask = "backup" } }
            }
            if (s.docs.isNotEmpty()) Panel("Send everything") {
                Say("All ${s.docs.size} papers in one ZIP, with your folders inside.", Modifier.padding(bottom = 10.dp))
                Key("Send all papers", Modifier.fillMaxWidth(), main = false) { sendAll = true }
            }
            Panel("Privacy") {
                Say("No internet permission, no account, no ads. Papers are cleaned, read and encrypted on this phone.")
                Note("The camera screen with edge detection is Google's. It runs in Google Play services, under Google's terms.", Modifier.padding(vertical = 8.dp))
                Key("Open-source licences", Modifier.fillMaxWidth(), main = false) { licences = true }
            }
        }
    }
    ask?.let { what ->
        var again by remember { mutableStateOf("") }
        val new = what == "backup"; val close = { ask = null; password = "" }
        Pop(if (new) "New backup password" else "Backup password", close) {
            if (new) Say("At least 8 characters. If you forget it, the backup cannot be opened.", Modifier.padding(bottom = 10.dp))
            PopField("Password", password, true) { password = it }
            if (new) PopField("Type it again", again, true) { again = it }
            Row(Modifier.padding(top = 14.dp), Arrangement.spacedBy(10.dp)) {
                Key("Cancel", Modifier.weight(1f), main = false, onClick = close)
                Key("Next", Modifier.weight(1f), enabled = if (new) password.length >= 8 && password == again else password.isNotEmpty()) { ask = null; if (new) save.launch("EthanScanner-${LocalDate.now()}.ethan") else load.launch(arrayOf("*/*")) }
            }
        }
    }
    if (sendAll) Pop("Send everything", { sendAll = false }) { SendKeys(model) { to -> sendAll = false; model.exportAll(to) } }
    if (licences) Pop("Licences", { licences = false }) {
        Note(remember { listOf("ocr/NOTICE.txt", "ocr/APACHE-2.0.txt", "font/OFL.txt").joinToString("\n\n") { f -> context.assets.open(f).use { it.readBytes().decodeToString() } } }, Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState()))
        Key("Close", Modifier.fillMaxWidth().padding(top = 12.dp)) { licences = false }
    }
}
