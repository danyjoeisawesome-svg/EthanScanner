package com.ethanscanner.app.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.ethanscanner.app.AppModel
import com.ethanscanner.app.ScanTarget
import com.ethanscanner.app.Screen
import com.ethanscanner.app.core.*

private fun due(days: Long?) = when {
    days == null -> null; days < 0 -> "Last date passed ${-days} days ago"; days == 0L -> "Last date is today"; days == 1L -> "1 day left to submit"; else -> "$days days left to submit"
}

@Composable
private fun Line(label: String, value: String, strong: Boolean = false) = Row(Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
    Say(label, Modifier.width(96.dp), Crt.Cyan); Say(value, Modifier.weight(1f), if (strong) Crt.Yellow else Crt.White)
}

@Composable
fun ClaimsScreen(model: AppModel, s: VaultState) = Frame("Claims") {
    if (s.cases.isEmpty()) Middle("No claims yet", "Keep one hospital visit's papers together, see what is missing, and send the insurer one PDF.", "Start a claim") { model.open(Screen.EditClaim(null)) }
    else {
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(14.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            items(s.cases.sortedByDescending { it.created }, { it.id }) { c ->
                val r = ClaimRules.review(c, s.docs.filter { it.caseId == c.id })
                var held by remember { mutableStateOf(false) }
                if (held) HeldMenu(Kind.CLAIM, c.title, { held = false }, { model.open(Screen.Claim(c.id)) }) { model.deleteCase(c.id) }
                Panel(c.patient, Modifier.press("Open claim", hold = { held = true }) { model.open(Screen.Claim(c.id)) }) {
                    if (c.hospital.isNotBlank()) Line("Hospital", c.hospital)
                    Line("Bills", Money.rupees(r.claimed), true)
                    Line("Status", c.status.label)
                    if (c.status == ClaimStatus.COLLECTING) {
                        Line("Papers", if (r.missing == 0) "All collected" else "${r.needed - r.missing} of ${r.needed}")
                        Blocks(r.needed - r.missing, r.needed, Modifier.padding(top = 6.dp))
                        due(r.daysLeft)?.let { Say(it, Modifier.padding(top = 8.dp), Crt.Yellow) }
                    }
                }
            }
        }
        Key("New claim", Modifier.fillMaxWidth().padding(14.dp, 8.dp)) { model.open(Screen.EditClaim(null)) }
    }
}

@Composable
fun ClaimScreen(model: AppModel, s: VaultState, c: ClaimCase, scan: StartScan) {
    val docs = s.docs.filter { it.caseId == c.id }
    val r = remember(c, docs) { ClaimRules.review(c, docs) }
    var export by remember { mutableStateOf(false) }
    var drop by remember { mutableStateOf(false) }
    var pick by remember { mutableStateOf(false) }
    var received by rememberSaveable { mutableStateOf(if (c.received == 0L) "" else Money.input(c.received)) }
    Frame(c.patient, model::back, listOf("Edit" to { model.open(Screen.EditClaim(c.id)) }, "Delete" to { drop = true }),
        { Dock { Key("Send claim", Modifier.weight(1f), enabled = docs.isNotEmpty()) { export = true } } }) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(14.dp), Arrangement.spacedBy(14.dp)) {
            Panel("Total of ${docs.count { it.type.isBill }} bills") {
                Big(Money.rupees(r.claimed))
                due(r.daysLeft)?.takeIf { c.status == ClaimStatus.COLLECTING }?.let { Say(it, Modifier.padding(vertical = 4.dp), Crt.Yellow) }
                if (c.hospital.isNotBlank()) Line("Hospital", c.hospital)
                if (c.insurer.isNotBlank()) Line("Insurer", c.insurer)
                Line("Type", c.kind.label)
                Spacer(Modifier.height(8.dp))
                Choice("Status", c.status, ClaimStatus.entries, { it.label }) { model.saveCase(c.copy(status = it), false) }
                if (c.status == ClaimStatus.PAID || c.status == ClaimStatus.APPROVED) {
                    val v = Money.parse(received)
                    Field("Received ₹", received, KeyboardType.Decimal, error = if (received.isNotBlank() && v == null) "Not an amount" else null) { received = it }
                    if ((v ?: 0) != c.received && (v != null || received.isBlank())) Key("Save amount", Modifier.fillMaxWidth().padding(top = 6.dp)) { model.saveCase(c.copy(received = v ?: 0), false) }
                    if (c.received > 0) Say(if (c.received < r.claimed) "${Money.rupees(r.claimed - c.received)} not paid. Ask the insurer for the deduction list." else "Paid in full.", Modifier.padding(top = 6.dp))
                }
            }
            if (r.warnings.isNotEmpty()) Alarm("Fix before you submit", r.warnings)
            Panel(if (r.missing == 0) "All papers collected" else "${r.missing} papers missing") {
                Blocks(r.needed - r.missing, r.needed)
                Note("Commonly asked for in India. Your insurer's own list decides, so skip rows that do not apply.", Modifier.padding(vertical = 8.dp))
                r.rows.forEach { row ->
                    val have = row.state == CheckRow.State.HAVE; val off = row.state == CheckRow.State.NOT_NEEDED
                    Row(Modifier.fillMaxWidth().ruleBelow().heightIn(min = 54.dp).padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Say(if (have) "[X]" else if (off) "[-]" else "[ ]", Modifier.padding(end = 10.dp).semantics { contentDescription = if (have) "Added" else if (off) "Not needed" else "Missing" }, if (have) Crt.Yellow else Crt.White)
                        Column(Modifier.weight(1f)) { Say(row.label, color = if (off) Crt.Dim else Crt.White); if (!have) Note(if (off) "Not needed" else row.why) }
                        if (!have) Say(if (off) "UNDO" else "SKIP", Modifier.press(if (off) "${row.label} is needed" else "${row.label} is not needed") { model.saveCase(c.copy(notNeeded = if (off) c.notNeeded - row.key else c.notNeeded + row.key), false) }.padding(10.dp, 13.dp), Crt.Cyan)
                    }
                }
            }
            Panel("In this claim") {
                if (docs.isEmpty()) Say("No papers yet.", Modifier.padding(bottom = 8.dp))
                ClaimRules.packetOrder(docs).forEach { d -> PaperRow(model, d) { model.open(Screen.Paper(d.id)) } }
                Row(Modifier.padding(top = 12.dp), Arrangement.spacedBy(8.dp)) {
                    Key("Scan", Modifier.weight(1f), main = docs.isEmpty()) { scan(ScanTarget(caseId = c.id)) }
                    if (s.docs.any { it.caseId == null }) Key("From vault", Modifier.weight(1f), main = false) { pick = true }
                }
            }
        }
    }
    if (drop) Ask("Delete claim", Kind.CLAIM.warning, "Delete", { drop = false }) { model.deleteCase(c.id) }
    if (export) ExportPop(model, "Send claim", listOf("pdf" to "One indexed PDF", "each" to "One PDF per paper"), { export = false }) { kind, limit, to ->
        if (kind == "each") model.exportEach("Claim ${c.patient}", ClaimRules.packetOrder(docs), limit, to) else model.exportPdf("Claim ${c.patient}", docs, limit, to, c)
    }
    if (pick) PickPapers(model, s.docs.filter { it.caseId == null }, { pick = false }) { model.moveTo(it, c.id, null) }
}

@Composable
fun EditClaimScreen(model: AppModel, old: ClaimCase?) {
    val start = old ?: ClaimCase("", "")
    var patient by rememberSaveable { mutableStateOf(start.patient) }
    var hospital by rememberSaveable { mutableStateOf(start.hospital) }
    var insurer by rememberSaveable { mutableStateOf(start.insurer) }
    var policy by rememberSaveable { mutableStateOf(start.policyNo) }
    var claim by rememberSaveable { mutableStateOf(start.claimNo) }
    var kind by rememberSaveable { mutableStateOf(start.kind) }
    var admitted by rememberSaveable { mutableStateOf(Dates.digits(start.admitted)) }
    var discharged by rememberSaveable { mutableStateOf(Dates.digits(start.discharged)) }
    var by by rememberSaveable { mutableStateOf(Dates.digits(start.submitBy)) }
    var pre by rememberSaveable { mutableStateOf("${start.preDays}") }
    var post by rememberSaveable { mutableStateOf("${start.postDays}") }
    var accident by rememberSaveable { mutableStateOf(start.accident) }
    var implant by rememberSaveable { mutableStateOf(start.implant) }
    val from = Dates.fromDigits(admitted); val to = Dates.fromDigits(discharged)
    val wrong = from != null && to != null && to < from
    fun days(v: String) = v.toIntOrNull()?.takeIf { it in 0..365 }
    val ok = patient.isNotBlank() && !wrong && days(pre) != null && days(post) != null && listOf(admitted, discharged, by).none(::dateBad)
    Frame(if (old == null) "New claim" else "Edit claim", model::back, bottom = {
        Dock {
            Key(if (old == null) "Start claim" else "Save claim", Modifier.weight(1f), enabled = ok) {
                model.saveCase(start.copy(patient = patient.trim(), hospital = hospital.trim(), insurer = insurer.trim(), policyNo = policy.trim(), claimNo = claim.trim(), kind = kind,
                    admitted = from, discharged = to, submitBy = Dates.fromDigits(by), preDays = days(pre)!!, postDays = days(post)!!, accident = accident, implant = implant), old == null)
            }
        }
    }) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(14.dp), Arrangement.spacedBy(14.dp)) {
            Panel("Hospital stay") {
                Field("Patient", patient) { patient = it }
                Field("Hospital", hospital) { hospital = it }
                DateField("Admitted", admitted) { admitted = it }
                DateField("Discharged", discharged) { discharged = it }
                if (wrong) Say("! Discharge cannot be before admission.", color = Crt.Yellow, small = true)
                Tick("This was an accident", accident) { accident = it }
                Tick("Implant used (stent, lens, joint)", implant) { implant = it }
            }
            Panel("Insurance") {
                Choice("Claim type", kind, ClaimKind.entries, { it.label }) { kind = it }
                Field("Insurer/TPA", insurer) { insurer = it }
                Field("Policy no.", policy, caps = true) { policy = it }
                Field("Claim no.", claim, caps = true) { claim = it }
                DateField("Last date", by) { by = it }
                Note("The last date your insurer accepts papers.")
            }
            Panel("Bills around the stay") {
                Note("30 days before and 60 days after is common. Check your policy.", Modifier.padding(bottom = 6.dp))
                Field("Days before", pre, KeyboardType.Number, error = if (days(pre) == null) "0 to 365" else null) { pre = it }
                Field("Days after", post, KeyboardType.Number, error = if (days(post) == null) "0 to 365" else null) { post = it }
            }
        }
    }
}
