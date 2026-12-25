package com.ethanscanner.app.core

import com.ethanscanner.app.core.PdfWriter.Text

/** Lays out the typed pages: the claim index and the expense report. */
object Reports {
    private const val L = 40f
    private const val R = 555f
    private const val PER_PAGE = 26

    fun claimIndexPages(items: Int) = 1 + (maxOf(0, items - 16) + PER_PAGE - 1) / PER_PAGE

    /** Writes the index, listing where each document starts in the finished packet. */
    fun claimIndex(pdf: PdfWriter, case: ClaimCase, docs: List<Doc>) {
        pdf.bookmark("Index")
        val claimed = docs.filter { it.type.isBill }.sumOf { it.fields.total ?: 0 }
        var page = claimIndexPages(docs.size) + 1
        val starts = docs.map { d -> page.also { page += d.pages.size } }
        val t = mutableListOf<Text>(); val rules = mutableListOf<Triple<Float, Float, Float>>()
        t += Text(L, 58f, 20f, "Health insurance claim file", bold = true)
        t += Text(L, 78f, 10f, "${docs.size} documents, ${page - 1} pages including this index")
        var y = 108f
        val stay = listOf(Dates.show(case.admitted), Dates.show(case.discharged)).filter { it.isNotEmpty() }.joinToString(" to ")
        listOf("Patient" to case.patient, "Hospital" to case.hospital, "Stay" to stay, "Insurer / TPA" to case.insurer,
            "Policy no." to case.policyNo, "Claim no." to case.claimNo, "Claim type" to case.kind.label)
            .filter { it.second.isNotBlank() }.forEach { (k, v) ->
                t += Text(L, y, 10f, k); t += Text(140f, y, 10f, PdfWriter.fit(v, 10f, 400f), bold = true); y += 17f
            }
        t += Text(L, y + 10, 12f, "Total of bills", bold = true)
        t += Text(R, y + 10, 14f, "Rs. " + Money.plain(claimed), bold = true, right = true)
        y += 34f
        var room = 16
        fun header() {
            listOf(L to "No.", 68f to "Document", 330f to "Bill no.", 415f to "Date").forEach { t += Text(it.first, y, 9f, it.second, bold = true) }
            t += Text(525f, y, 9f, "Amount", bold = true, right = true); t += Text(R, y, 9f, "Page", bold = true, right = true)
            rules += Triple(L, R, y + 6); y += 22f
        }
        header()
        docs.forEachIndexed { i, d ->
            if (room == 0) {
                pdf.typed(t.toList(), rules.toList()); t.clear(); rules.clear()
                y = 58f; room = PER_PAGE; header()
            }
            t += Text(L, y, 9f, "${i + 1}")
            t += Text(68f, y, 9f, PdfWriter.fit(d.type.label + if (d.title != d.type.label) ": ${d.title}" else "", 9f, 255f))
            t += Text(330f, y, 9f, PdfWriter.fit(d.fields.billNo, 9f, 80f))
            t += Text(415f, y, 9f, Dates.show(d.fields.date))
            // Receipts prove payment of a bill already listed, so they are shown but not added up.
            d.fields.total?.let { t += Text(525f, y, 9f, if (d.type.isBill) Money.plain(it) else "(${Money.plain(it)})", right = true) }
            t += Text(R, y, 9f, "${starts[i]}", right = true)
            rules += Triple(L, R, y + 7); y += 25f; room--
        }
        if (docs.any { !it.type.isBill && it.fields.total != null })
            t += Text(L, y + 4, 8f, "Amounts in brackets are payment receipts and are not added to the total.")
        pdf.typed(t, rules)
    }

    fun expenses(pdf: PdfWriter, heading: String, docs: List<Doc>) {
        val rows = docs.sortedBy { it.fields.date ?: "9999" }
        val t = mutableListOf<Text>(); val rules = mutableListOf<Triple<Float, Float, Float>>()
        t += Text(L, 58f, 20f, "Expense report", bold = true)
        t += Text(L, 78f, 10f, PdfWriter.fit("$heading, ${rows.size} bills", 10f, 500f))
        var y = 108f
        rows.groupBy { it.category }.toSortedMap().forEach { (c, ds) ->
            t += Text(L, y, 10f, c.label); t += Text(R, y, 10f, Money.plain(ds.sumOf { it.fields.total ?: 0 }), right = true); y += 17f
        }
        t += Text(L, y, 10f, "GST shown on bills"); t += Text(R, y, 10f, Money.plain(rows.sumOf { it.fields.gst }), right = true)
        y += 22f
        t += Text(L, y, 12f, "Total", bold = true)
        t += Text(R, y, 14f, "Rs. " + Money.plain(rows.sumOf { it.fields.total ?: 0 }), bold = true, right = true)
        y += 32f
        fun header() {
            listOf(L to "Date", 105f to "Vendor", 290f to "GSTIN", 390f to "Category").forEach { t += Text(it.first, y, 9f, it.second, bold = true) }
            t += Text(R, y, 9f, "Amount", bold = true, right = true); rules += Triple(L, R, y + 6); y += 22f
        }
        header()
        for (d in rows) {
            if (y > 800f) { pdf.typed(t.toList(), rules.toList()); t.clear(); rules.clear(); y = 58f; header() }
            t += Text(L, y, 9f, Dates.show(d.fields.date))
            t += Text(105f, y, 9f, PdfWriter.fit(d.fields.vendor.ifBlank { d.title }, 9f, 178f))
            t += Text(290f, y, 8f, d.fields.gstin)
            t += Text(390f, y, 9f, d.category.label)
            t += Text(R, y, 9f, d.fields.total?.let(Money::plain) ?: "not read", right = true)
            rules += Triple(L, R, y + 7); y += 22f
        }
        pdf.typed(t, rules)
    }
}
