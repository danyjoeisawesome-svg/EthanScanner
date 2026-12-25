package com.ethanscanner.app.core

import java.time.LocalDate
import java.time.temporal.ChronoUnit

data class CheckRow(val key: String, val label: String, val why: String, val state: State) {
    enum class State { HAVE, MISSING, NOT_NEEDED }
}

data class ClaimReview(
    val rows: List<CheckRow>,
    val warnings: List<String>,
    val claimed: Long,
    val daysLeft: Long?,
) {
    val missing get() = rows.count { it.state == CheckRow.State.MISSING }
    val needed get() = rows.count { it.state != CheckRow.State.NOT_NEEDED }
}

/**
 * Papers Indian health insurers and TPAs commonly ask for. Each insurer has its own list,
 * so any row can be marked "not needed" and the app never claims the list is final.
 */
object ClaimRules {
    private val ids = arrayOf(DocType.AADHAAR, DocType.PAN, DocType.PASSPORT, DocType.LICENCE, DocType.VOTER_ID, DocType.ID_PROOF)

    fun review(case: ClaimCase, docs: List<Doc>, today: LocalDate = LocalDate.now()): ClaimReview {
        val types = docs.map { it.type }.toSet()
        val rows = mutableListOf<CheckRow>()
        fun need(key: String, label: String, why: String, vararg ok: DocType) {
            rows += CheckRow(key, label, why, when {
                ok.any { it in types } -> CheckRow.State.HAVE
                key in case.notNeeded -> CheckRow.State.NOT_NEEDED
                else -> CheckRow.State.MISSING
            })
        }
        need("form", "Claim form, signed", "Part A from you, Part B from the hospital", DocType.CLAIM_FORM)
        need("discharge", "Discharge summary", "Signed and stamped by the hospital", DocType.DISCHARGE_SUMMARY)
        if (case.kind == ClaimKind.CASHLESS)
            need("settlement", "Cashless approval or settlement letter", "Links this claim to the cashless one", DocType.SETTLEMENT)
        else {
            need("bill", "Final hospital bill with break-up", "A lump-sum bill is often sent back", DocType.HOSPITAL_BILL)
            need("receipt", "Payment receipts", "Proof that you paid the hospital", DocType.PAYMENT_RECEIPT)
        }
        need("rx", "Doctor's prescriptions", "Medicine and test bills need one", DocType.PRESCRIPTION)
        if (DocType.LAB_BILL in types || case.kind == ClaimKind.REIMBURSEMENT)
            need("report", "Test reports", "One for each test billed", DocType.LAB_REPORT)
        need("policy", "Policy copy or health card", "Shows the policy number", DocType.POLICY)
        need("id", "ID proof", "PAN and address proof are usually needed above ₹1 lakh", *ids)
        need("bank", "Cancelled cheque", "For the bank transfer; name should be printed", DocType.BANK_PROOF)
        if (case.implant) need("implant", "Implant sticker and invoice", "For stents, lenses, joints", DocType.IMPLANT)
        if (case.accident) need("mlc", "MLC or FIR copy", "Asked for in accident cases", DocType.ACCIDENT)

        val bills = docs.filter { it.type.isBill }
        val warnings = mutableListOf<String>()
        val from = Dates.parseIso(case.admitted)?.minusDays(case.preDays.toLong())
        val to = Dates.parseIso(case.discharged)?.plusDays(case.postDays.toLong())
        for (b in bills) {
            val date = Dates.parseIso(b.fields.date)
            if (b.fields.total == null) warnings += "${b.title}: no amount, so it is not in the claim total."
            if (date == null) warnings += "${b.title}: no bill date."
            else if (from != null && date < from) warnings += "${b.title}: dated more than ${case.preDays} days before admission."
            else if (to != null && date > to) warnings += "${b.title}: dated more than ${case.postDays} days after discharge."
        }
        duplicates(bills).forEach { warnings += "${it.title}: same bill number and amount as another bill. Counted twice?" }
        docs.count { !it.checked && (it.type.isBill || it.type == DocType.PAYMENT_RECEIPT) }.let {
            if (it > 0) warnings += if (it == 1) "1 bill has details you have not checked yet." else "$it bills have details you have not checked yet."
        }
        return ClaimReview(rows, warnings, bills.sumOf { it.fields.total ?: 0 },
            Dates.parseIso(case.submitBy)?.let { ChronoUnit.DAYS.between(today, it) })
    }

    fun duplicates(bills: List<Doc>): List<Doc> = bills
        .filter { it.fields.billNo.isNotBlank() && it.fields.total != null }
        .groupBy { Triple(it.fields.billNo.lowercase(), it.fields.total, it.fields.date) }
        .values.flatMap { it.drop(1) }

    /** Order an assessor reads in: forms, clinical papers, bills by date, proofs. */
    fun packetOrder(docs: List<Doc>): List<Doc> {
        val order = listOf(DocType.CLAIM_FORM, DocType.POLICY, DocType.SETTLEMENT, DocType.DISCHARGE_SUMMARY,
            DocType.HOSPITAL_BILL, DocType.PAYMENT_RECEIPT, DocType.IMPLANT, DocType.DOCTOR_BILL, DocType.PRESCRIPTION,
            DocType.PHARMACY_BILL, DocType.LAB_BILL, DocType.LAB_REPORT, DocType.ACCIDENT, DocType.INVOICE,
            DocType.RECEIPT, DocType.OTHER, DocType.BANK_PROOF, *ids)
        return docs.sortedWith(compareBy({ d -> order.indexOf(d.type).let { if (it < 0) order.indexOf(DocType.OTHER) else it } }, { it.fields.date ?: "9999" }, { it.created }))
    }
}

object Expenses {
    fun csv(docs: List<Doc>): String {
        val head = "Date,Vendor,Type,Category,Bill no,GSTIN,CGST,SGST,IGST,Total,Checked"
        val lines = docs.sortedBy { it.fields.date ?: "9999" }.map { d ->
            val f = d.fields
            fun m(v: Long?) = v?.let { "${it / 100}.${(it % 100).toString().padStart(2, '0')}" } ?: ""
            listOf(f.date ?: "", f.vendor.ifBlank { d.title }, d.type.label, d.category.label, f.billNo, f.gstin,
                m(f.cgst), m(f.sgst), m(f.igst), m(f.total), if (d.checked) "Yes" else "No").joinToString(",", transform = ::cell)
        }
        return "\uFEFF" + (listOf(head) + lines).joinToString("\r\n") + "\r\n"
    }

    /** Quotes the cell and stops spreadsheets running scanned text as a formula. */
    private fun cell(s: String): String {
        val safe = if (s.isNotEmpty() && s[0] in "=+-@\t\r") "'$s" else s
        return if (safe.any { it in ",\"\r\n" }) "\"" + safe.replace("\"", "\"\"") + "\"" else safe
    }
}
