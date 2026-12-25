package com.ethanscanner.app.core

import java.time.LocalDate
import kotlin.math.abs
import kotlin.math.min

data class Reading(val type: DocType, val category: Category, val fields: BillFields, val title: String = "", val details: List<Detail> = emptyList())

/** Turns OCR words from an Indian bill into fields. A best guess: the person always confirms it. */
object BillReader {

    /** Rejoins words into printed rows, so "Grand Total" and its far-right amount end up together. */
    fun rows(words: List<Word>): List<String> = wordRows(words).map { r -> r.joinToString(" ") { it.text } }

    fun wordRows(words: List<Word>): List<List<Word>> {
        // The reader gives each line's words together and in order, so those are never taken apart.
        val runs = mutableListOf<MutableList<Word>>()
        for (w in words) {
            val last = runs.lastOrNull()?.last()
            val follows = last != null && w.box.x > last.box.x + last.box.w / 2 && w.box.x - last.right < 4 * last.box.w / last.text.length.coerceAtLeast(1) &&
                abs(w.cy - last.cy) < 0.55f * min(w.box.h, last.box.h)
            if (follows) runs.last() += w else runs += mutableListOf(w)
        }
        val slopes = runs.filter { it.size >= 3 && it.last().right - it.first().box.x > .12f }.flatMap { r ->
            (2 until r.size).map { i -> val a = r[i - 2]; val b = r[i]; floatArrayOf((a.cx + b.cx) / 2, (a.cy + b.cy) / 2, (b.cy - a.cy) / (b.cx - a.cx).coerceAtLeast(.001f)) }
        }
        /** How steeply the print around a point runs. A page can curve differently at each side. */
        fun slope(x: Float, y: Float): Float {
            var sum = 0f; var all = 0f
            for ((sx, sy, s) in slopes) { val dx = (sx - x) / .08f; val dy = (sy - y) / .06f; val near = 1 / (.05f + dx * dx + dy * dy).let { it * it }; sum += near * s; all += near }
            return if (all == 0f) 0f else sum / all
        }
        // Each run is followed along the print to the middle of the page, where the runs of one row meet.
        class Run(val line: List<Word>) { // not called "words": that would be read as the whole page's words
            val h = line.maxOf { it.box.h }; val from = line.first().box.x; val to = line.maxOf { it.right }
            val y = line.minBy { abs(it.cx - .5f) }.let { w -> var y = w.cy; val step = (.5f - w.cx) / 12; repeat(12) { i -> y += step * slope(w.cx + (i + .5f) * step, y) }; y }
        }
        val rows = mutableListOf<MutableList<Run>>()
        for (r in runs.map(::Run).sortedBy { it.y }) {
            // Two runs above each other are never one row, however close they are.
            val row = rows.takeLast(3).filter { row ->
                abs(r.y - row.sumOf { it.y.toDouble() } / row.size) < 0.55 * min(r.h, row.maxOf { it.h }) && row.none { min(it.to, r.to) - maxOf(it.from, r.from) > .4f * min(it.to - it.from, r.to - r.from) }
            }.minByOrNull { row -> abs(r.y - row.sumOf { it.y.toDouble() } / row.size) }
            if (row != null) row += r else rows += mutableListOf(r)
        }
        return rows.map { row -> row.flatMap { it.line }.sortedBy { it.box.x } }
    }
    private val Word.cx get() = box.x + box.w / 2
    private val Word.cy get() = box.y + box.h / 2
    private val Word.right get() = box.x + box.w

    /** [known] is set when the person has corrected the kind of paper. */
    fun read(pages: List<List<Word>>, today: LocalDate = LocalDate.now(), known: DocType? = null): Reading =
        readRows(pages.flatMap(::rows), today, known).let { r ->
            val details = DetailReader.read(pages, r.type)
            val vendor = wholeHeading(pages) ?: r.fields.vendor
            r.copy(fields = r.fields.copy(vendor = vendor), details = details, title = DetailReader.title(r.type, details, vendor))
        }

    /** In thin receipt letters l, I and 1 look the same, so "Bil1 No" and "Tota1" are put right before reading. */
    private val misread = listOf("bi[l1|]{2}" to "Bill", "tota[1|]" to "Total", "[l1|]nvoice" to "Invoice")
        .map { (k, v) -> Regex("(?<![\\w|])$k(?![\\w|])", RegexOption.IGNORE_CASE) to v }

    fun readRows(raw: List<String>, today: LocalDate, known: DocType? = null): Reading {
        val rows = raw.map { r -> misread.fold(r) { t, (k, v) -> k.replace(t, v) } }
        val text = rows.joinToString("\n")
        val gstin = Gstin.find(text) ?: ""
        val type = known ?: classify(rows, gstin)
        val money = type.isBill || type == DocType.PAYMENT_RECEIPT
        val cgst = if (money) tax(rows, "c\\.?gst") else null
        val sgst = if (money) tax(rows, "(?:s|ut)\\.?gst") else null
        val fields = BillFields(
            vendor = vendor(rows),
            billNo = if (money) billNo(rows) else "",
            date = date(rows, today, if (type.isBill) 15 else 60)?.toString(),
            gstin = gstin,
            // The two halves are always equal, so one misread half can be filled from the other.
            cgst = cgst ?: sgst,
            sgst = sgst ?: cgst,
            igst = if (money) tax(rows, "i\\.?gst") else null,
            total = if (money) total(rows) else null,
        )
        return Reading(type, category(type, text), fields)
    }

    // ---- kind of paper ----

    private fun classify(rows: List<String>, gstin: String): DocType {
        val t = rows.joinToString("\n").lowercase()
        val head = rows.take(12).joinToString("\n").lowercase()
        fun has(vararg k: String) = k.any { it in t }
        fun top(vararg k: String) = k.any { it in head }
        val letterhead = rows.take(3).filterNot { Regex("\\d\\.\\d{2}\\b").containsMatchIn(it) }.joinToString("\n").lowercase()
        fun name(vararg k: String) = k.any { it in letterhead }
        val hasTotal = Regex("total|payable|net amt|net amount|bill amount|amount paid").containsMatchIn(t)
        fun word(p: String, s: String = t) = Regex("\\b(?:$p)\\b").containsMatchIn(s)
        val aadhaar = Regex("(?<!\\d)\\d{4} ?\\d{4} ?\\d{4}(?!\\d)").findAll(t).any { Aadhaar.isValid(it.value.replace(" ", "")) }
        return when {
            top("agreement", "sale deed", "gift deed", "lease deed", "affidavit", "power of attorney", "memorandum of understanding") && !has("policy no") -> DocType.AGREEMENT
            (aadhaar && !hasTotal && rows.size < 40) || has("unique identification authority") -> DocType.AADHAAR
            has("election commission of india") -> DocType.VOTER_ID
            has("driving licence", "driving license", "licence to drive") && !hasTotal -> DocType.LICENCE
            (has("republic of india") && has("passport", "surname")) || has("p<ind") -> DocType.PASSPORT
            has("chassis") && !has("premium", "policy no") && (word("registration certificate|certificate of registration|regn?\\.? ?(?:no|number|date)|registration (?:no|number|mark)")) && !hasTotal -> DocType.VEHICLE_RC
            word("form (?:no\\.? ?)?(?:16a?|26as)|income tax return|itr-?[1-7v]") || (has("assessment year") && has("acknowledg", "income")) -> DocType.TAX_PAPER
            has("income tax department", "permanent account number card") -> DocType.PAN
            word("mark ?sheet|marks sheet|statement of marks|memorandum of marks|grade (?:sheet|card)|marks obtained") -> DocType.MARKSHEET
            word("(?:salary|pay|wage) ?slip|pay advice|salary statement") || (has("net pay") && has("basic") && has("deduction")) -> DocType.SALARY_SLIP
            top("discharge summary", "discharge card") -> DocType.DISCHARGE_SUMMARY
            top("claim form") -> DocType.CLAIM_FORM
            top("medico legal", "first information report") -> DocType.ACCIDENT
            has("claim settlement", "settlement letter", "claim has been approved") -> DocType.SETTLEMENT
            top("health card", "policy schedule", "certificate of insurance", "insurance policy", "certificate cum policy") || (has("policy no", "policy number") && has("sum insured", "sum assured", "period of insurance", "insured's declared")) -> DocType.POLICY
            has("ifsc") && has("or bearer", "or order") -> DocType.BANK_PROOF
            top("statement of account", "account statement", "passbook", "pass book") || (has("ifsc") && has("opening balance", "closing balance", "withdrawal")) -> DocType.BANK_STATEMENT
            top("warranty card", "guarantee card", "warranty certificate") -> DocType.WARRANTY
            word("pnr|boarding pass|e-?ticket|electronic reservation slip") || (word("booking (?:id|no|ref\\w*)") && word("check[- ]?in|flight|bus|train|seats?")) -> DocType.TICKET
            word("consumer (?:no|number|id)|units? (?:consumed|billed)|electricity bill|water bill|telephone bill|postpaid bill|broadband bill") && (hasTotal || has("due date")) -> DocType.UTILITY_BILL
            (Regex("\\bsub(?:ject)?\\.? ?[:-]").containsMatchIn(t) && word("dear|sir|madam|faithfully|sincerely")) && !has("tax invoice") -> DocType.LETTER
            !hasTotal && (top("certificate") || has("certify that", "certified that")) && !word("reference range|specimen") -> DocType.CERTIFICATE
            top("payment receipt", "money receipt", "advance receipt", "deposit receipt") ||
                has("received with thanks") -> DocType.PAYMENT_RECEIPT
            // The letterhead decides: hospital bills also list pharmacy and laboratory charges.
            hasTotal && (name("pharmacy", "medical store", "chemist", "druggist", "medicals") ||
                (has("drug lic", "d.l. no", "dl no") && !has("room rent", "bed charges"))) -> DocType.PHARMACY_BILL
            hasTotal && name("diagnostic", "patholog", "laborator", "imaging", "scan centre", " labs") -> DocType.LAB_BILL
            hasTotal && has("hospital", "nursing home", "room rent", "bed charges", "inpatient") -> DocType.HOSPITAL_BILL
            hasTotal && has("consultation") -> DocType.DOCTOR_BILL
            has("reference range", "biological ref", "impression:", "specimen", "ref. range") -> DocType.LAB_REPORT
            !hasTotal && (Regex("\\brx\\b").containsMatchIn(t) || Regex("\\b(tab|cap|syp|inj)\\.? ").findAll(t).count() >= 2) -> DocType.PRESCRIPTION
            !hasTotal && (word("dear|respected|yours|faithfully|sincerely|book post|speed post|registered post|regd\\.? post") || has("undelivered")) -> DocType.LETTER
            hasTotal && (gstin.isNotEmpty() || has("tax invoice")) -> DocType.INVOICE
            hasTotal || top("cash memo", "receipt") -> DocType.RECEIPT
            rows.size <= 14 && Regex("[\\w.+-]+@[\\w-]+\\.").containsMatchIn(t) && Regex("(?<!\\d)[6-9]\\d{4}[ -]?\\d{5}(?!\\d)|\\+91|\\b(?:ph|mob|tel)").containsMatchIn(t) -> DocType.VISITING_CARD
            else -> DocType.OTHER
        }
    }

    private fun category(type: DocType, text: String): Category {
        if (type.medical) return Category.MEDICAL
        if (type == DocType.TICKET) return Category.TRAVEL
        if (type == DocType.UTILITY_BILL) return Category.UTILITIES
        val t = text.lowercase()
        fun has(vararg k: String) = k.any { Regex("\\b" + Regex.escape(it)).containsMatchIn(t) }
        return when {
            has("petrol", "diesel", "fuel", "cab", "taxi", "irctc", "airlines", "toll", "fastag", "parking") -> Category.TRAVEL
            has("restaurant", "cafe", "bakery", "sweets", "dhaba", "fssai", "food") -> Category.FOOD
            has("electricity", "broadband", "prepaid", "postpaid", "water bill", "gas connection") -> Category.UTILITIES
            has("stationery", "printing", "software", "professional fee", "consultancy") -> Category.OFFICE
            type == DocType.RECEIPT || type == DocType.INVOICE -> Category.SHOPPING
            else -> Category.OTHER
        }
    }

    // ---- amounts ----

    // Needs paise, comma grouping or a currency sign to count as money unless it is on a "total" row.
    private val number = Regex("(?<![\\w.,/-])(?:₹|rs\\.?|inr)?\\s*(\\d{1,3}(?:,\\d{2,3})+(?:\\.\\d{1,2})?|\\d{1,8}(?:\\.\\d{1,2})?)(?:/-)?(?![\\w%/]|\\.\\d|,\\d|\\s*%)", RegexOption.IGNORE_CASE)

    private fun amounts(row: String): List<Long> =
        number.findAll(row).mapNotNull { Money.parse(it.groupValues[1]) }.toList()

    private val totalNames = listOf(
        "net payable|amount payable|net amount payable|total payable|amt payable|bill amount payable" to 0,
        "grand total" to 1,
        "net amount|net amt|net total|invoice total|total invoice value|bill total|total bill|bill amount" to 2,
        "total amount|amount paid|paid amount|amount received|received amount" to 3,
        "total" to 4,
    ).map { (p, rank) -> Regex("\\b(?:$p)\\b", RegexOption.IGNORE_CASE) to rank }
    private val notTotal = Regex(
        "sub ?-?total|total (?:qty|quantity|items|tax|gst|discount|savings?|saved)|in words|taxable|round|discount|\\b[csi]\\.?gst\\b",
        RegexOption.IGNORE_CASE)

    private fun total(rows: List<String>): Long? {
        var best: Long? = null
        var bestRank = 99
        rows.forEachIndexed { i, row ->
            if (notTotal.containsMatchIn(row)) return@forEachIndexed
            val (re, rank) = totalNames.firstOrNull { it.first.containsMatchIn(row) } ?: return@forEachIndexed
            val after = row.substring(re.find(row)!!.range.last + 1)
            // The amount is on the same row, or alone on the next one.
            val value = amounts(after).lastOrNull()
                ?: rows.getOrNull(i + 1)?.takeIf { r -> r.none { it.isLetter() } || r.trim().matches(Regex("(?i)(rs\\.?|inr).*")) }
                    ?.let { amounts(it).singleOrNull() }
                ?: return@forEachIndexed
            if (value == 0L) return@forEachIndexed
            if (rank < bestRank || (rank == bestRank && value >= (best ?: 0))) { best = value; bestRank = rank }
        }
        return best
    }

    private fun tax(rows: List<String>, name: String): Long? {
        val re = Regex("(?<![a-z])$name\\b", RegexOption.IGNORE_CASE)
        val hits = rows.mapNotNull { row ->
            // Column headings and combined "CGST SGST" rows are ambiguous, so they are left blank.
            if (Regex("[a-z]{1,2}\\.?gst\\b", RegexOption.IGNORE_CASE).findAll(row).count() != 1) return@mapNotNull null
            val m = re.find(row) ?: return@mapNotNull null
            val rest = row.substring(m.range.last + 1).replace(Regex("@?\\s*\\d{1,2}(?:\\.\\d{1,2})?\\s*%"), " ")
            amounts(rest).lastOrNull()
        }
        return hits.maxOrNull()?.takeIf { it > 0 }
    }

    // ---- date, number, name ----

    private val months = listOf("jan", "feb", "mar", "apr", "may", "jun", "jul", "aug", "sep", "oct", "nov", "dec")
    private val numeric = Regex("(?<!\\d)(\\d{1,2})\\s?[/.-]\\s?(\\d{1,2})\\s?[/.-]\\s?(\\d{4}|\\d{2})(?!\\d)")
    private val named = Regex("(?<!\\d)(\\d{1,2})(?:st|nd|rd|th)?[\\s/.,-]*(jan|feb|mar|apr|may|jun|jul|aug|sep|oct|nov|dec)[a-z]*[\\s/.,-]*(\\d{4}|\\d{2})(?!\\d)", RegexOption.IGNORE_CASE)
    private val iso = Regex("(?<!\\d)(20\\d{2})-(\\d{2})-(\\d{2})(?!\\d)")

    fun datesIn(s: String): List<LocalDate> {
        fun make(d: String, m: Int, y: String) = runCatching {
            LocalDate.of(y.toInt().let { if (it < 100) 2000 + it else it }, m, d.toInt())
        }.getOrNull()
        return iso.findAll(s).mapNotNull { m -> make(m.groupValues[3], m.groupValues[2].toInt(), m.groupValues[1]) }.toList() +
            numeric.findAll(s).mapNotNull { m -> make(m.groupValues[1], m.groupValues[2].toInt(), m.groupValues[3]) } + // day first
            named.findAll(s).mapNotNull { m -> make(m.groupValues[1], months.indexOf(m.groupValues[2].lowercase()) + 1, m.groupValues[3]) }
    }

    private fun date(rows: List<String>, today: LocalDate, years: Int): LocalDate? {
        val other = Regex("birth|dob|exp|mfg|valid|due|admission|admitted|joining|renewal|next visit", RegexOption.IGNORE_CASE)
        val label = Regex("(?:bill|invoice|receipt|inv)\\.?\\s*(?:no.*)?(?:date|dt)|\\bdated?\\b|\\bdt\\b", RegexOption.IGNORE_CASE)
        fun plausible(d: LocalDate) = !d.isAfter(today) && d.year >= today.year - years
        fun pick(rs: List<String>) = rs.flatMap(::datesIn).firstOrNull(::plausible)
        // "Bill Date: 05/12/2026   Due Date: 20/12/2026": the date right after its own label is certain.
        val exact = Regex("(?:bill|invoice|receipt|inv)\\.?\\s*(?:date|dt)\\b", RegexOption.IGNORE_CASE)
        return pick(rows.mapNotNull { r -> exact.find(r)?.let { r.substring(it.range.last + 1).take(18) } })
            ?: pick(rows.filter { label.containsMatchIn(it) && !other.containsMatchIn(it) })
            ?: pick(rows.filter { !other.containsMatchIn(it) })
    }

    private fun billNo(rows: List<String>): String {
        val re = Regex("\\b(?:bill|invoice|inv|receipt|memo)\\s*\\.?\\s*(?:no|number|num|#)\\s*[.:#-]*\\s*([A-Z0-9][A-Z0-9/-]*)", RegexOption.IGNORE_CASE)
        val number = rows.firstNotNullOfOrNull { r ->
            re.findAll(r).map { it.groupValues[1] }.firstOrNull { v -> v.any(Char::isDigit) }
        } ?: rows.zipWithNext().firstNotNullOfOrNull { (r, below) ->
            // The edge of the photo often hides "Bill", leaving "No F0504" with "Date 24/12/2026" under it.
            bareNo.find(r)?.takeIf { it.groupValues[1].any(Char::isDigit) && bareDate.containsMatchIn(below) }?.groupValues?.get(1)
        }
        return number?.trim('-', '/') ?: ""
    }

    private val bareNo = Regex("^\\W*(?:[bil1|]{1,4}\\s?)?No\\b\\.?\\s*[.:#-]*\\s*([A-Z0-9][A-Z0-9/-]{2,})\\s*(?:$|.*\\b(?:date|time|table|token)\\b)", RegexOption.IGNORE_CASE)
    private val bareDate = Regex("^\\W*(?:[bil1|]{1,4}\\s)?(?:Date|Dt)\\b\\W*\\d", RegexOption.IGNORE_CASE)

    private val notName = Regex("invoice|receipt|\\bbill\\b|gstin|original|duplicate|copy|phone|\\bph\\b|mob|date|www|@|cash memo|estimate|summary|^page", RegexOption.IGNORE_CASE)
    private fun nameLike(r: String) = r.count(Char::isLetter) >= 4 && r.count(Char::isLetter) > r.length / 2 && !notName.containsMatchIn(r)

    private fun vendor(rows: List<String>): String = rows.take(8).map { it.trim() }.firstOrNull(::nameLike)?.take(60) ?: ""

    internal val business = Regex("\\b(?:hospitals?|nursing home|clinic|medicals?|medicare|health ?care|diagnostics?|laborator(?:y|ies)|labs?|pharmacy|chemists?|cent(?:re|er)|institute|mission|trust|foundation|stores?|traders|enterprises|agenc(?:y|ies)|industries|electronics|restaurant|hotel|limited|ltd|company|corporation)\\b", RegexOption.IGNORE_CASE)

    /** When the top of the first photo cuts through its heading, the same heading on another page is the better one. */
    private fun wholeHeading(pages: List<List<Word>>): String? {
        if (pages.size < 2) return null
        val tops = pages.map { p -> wordRows(p).take(8).map { r -> r.joinToString(" ") { it.text }.trim() to r } }
        // A printed heading has some paper above it. A cut one starts at the very edge.
        fun cut(r: List<Word>) = r.minOf { it.box.y } < .3f * r.maxOf { it.box.h }
        if (tops.first().firstOrNull { nameLike(it.first) }?.let { !cut(it.second) } == true) return null
        return tops.drop(1).mapNotNull { rows ->
            rows.firstOrNull { (t, r) -> nameLike(t) && !cut(r) && business.containsMatchIn(t) && t.all { it.isLetter() || it in " .,'’&()-" } }?.first
        }.maxByOrNull { it.length }?.take(60)
    }
}
