package com.ethanscanner.app.core

import com.ethanscanner.app.core.DetailReader.Kind.*
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Reads the details printed on any paper. Nothing here is a fixed form: a paper gets the details it carries.
 * Three sources, in order: labels common on Indian papers, any other "Label: value", and things known by
 * their shape (PAN, IFSC, phone). A best guess: the person can correct, add or remove any of it.
 */
object DetailReader {
    internal enum class Kind { NAME, TEXT, ID, DATE, MONEY, PERIOD, ADDRESS, GENDER, BLOOD, SHORT, PLATE }

    /** In [pattern] a space also matches nothing, because the text reader often drops spaces. */
    private class Rule(val label: String, val kind: Kind, val bills: Boolean, pattern: String) {
        val re = Regex("(?<![a-z\\u0900-\\u097F])(?:${pattern.replace(" ", "\\s*")})(?![a-z\\u0900-\\u097F])", RegexOption.IGNORE_CASE)
    }

    private const val NO = "(?:no|number|num)\\.?"
    private const val HOLDER = "candidate|student|employee|holder|insured|proposer|applicant|passenger|owner|elector|customer|account holder|card ?holder|consumer|member|policy ?holder|assessee"

    private val rules = listOf(
        // people
        Rule("Patient", NAME, true, "patient'?s? name|name of (?:the )?patient|patient"),
        Rule("Surname", NAME, false, "surname"),
        Rule("Given name", NAME, false, "given names?(?: ?\\(s\\))?"),
        Rule("Name", NAME, true, "name of (?:the )?(?:$HOLDER)|(?:$HOLDER)'?s? name|full name|name|नाम"),
        Rule("Father's name", NAME, false, "(?:father|guardian)'?s?(?: ?/ ?(?:guardian|husband)'?s?)? name|name of (?:the )?father|s/o|d/o|son of|daughter of|पिता का नाम"),
        Rule("Mother's name", NAME, false, "mother'?s? name|name of (?:the )?mother|माता का नाम"),
        Rule("Husband's name", NAME, false, "husband'?s? name|w/o|wife of"),
        Rule("Date of birth", DATE, false, "date of birth|d\\.?o\\.?b\\.?|birth date|जन्म (?:की )?(?:तारीख|तिथि)"),
        Rule("Year of birth", ID, false, "year of birth"),
        Rule("Age", SHORT, true, "age(?: ?/ ?(?:sex|gender))?"),
        Rule("Gender", GENDER, true, "sex|gender|लिंग"),
        Rule("Blood group", BLOOD, false, "blood (?:group|gr)\\.?|b\\.?g\\.?"),
        Rule("Nationality", TEXT, false, "nationality"),
        Rule("Place of birth", TEXT, false, "place of birth"),
        // numbers on identity and vehicle papers
        Rule("Passport no.", ID, false, "passport $NO"),
        Rule("Licence no.", ID, false, "(?:dl|d\\.l\\.|driving licen[cs]e|licen[cs]e) $NO"),
        Rule("Voter ID no.", ID, false, "epic(?: $NO)?|identity card $NO"),
        Rule("Vehicle no.", PLATE, true, "(?:vehicle|regn|registration|registered|reg)\\.? (?:$NO|mark)"),
        Rule("Chassis no.", ID, false, "chassis $NO"),
        Rule("Engine no.", ID, false, "engine $NO"),
        Rule("Make", TEXT, false, "maker'?s?(?: name)?|make(?: ?[&/] ?model)?|manufacturer"),
        Rule("Model", TEXT, true, "model(?: name| $NO)?"),
        Rule("Fuel", TEXT, false, "fuel(?: type| used)?"),
        // insurance
        Rule("Policy no.", ID, true, "policy (?:$NO|id)"),
        Rule("Insurer", TEXT, false, "insurer|insurance company"),
        Rule("Member ID", ID, false, "(?:member|health|card) (?:id|$NO)"),
        Rule("Nominee", NAME, false, "nominee(?:'?s? name)?|name of (?:the )?nominee"),
        Rule("Sum insured", MONEY, false, "sum (?:insured|assured)|coverage amount|insured'?s? declared value|idv"),
        Rule("Premium", MONEY, false, "(?:total |gross |net )?premium(?: paid| amount)?"),
        // health
        Rule("Hospital no.", ID, true, "uhid(?: $NO)?|mrn|mr $NO|ipd? $NO|opd? $NO|patient id"),
        Rule("Doctor", NAME, true, "(?:consulting |treating |admitting |attending )?doctor(?:'?s? name)?|consultant|ref(?:erred)?\\.? by"),
        Rule("Diagnosis", TEXT, false, "(?:final |provisional )?diagnosis|impression"),
        Rule("Admitted", DATE, true, "(?:date of )?admission(?: date)?|admitted(?: on)?|d\\.?o\\.?a\\.?"),
        Rule("Discharged", DATE, true, "(?:date of )?discharge(?: date)?|discharged(?: on)?|d\\.?o\\.?d\\.?"),
        Rule("Sample taken", DATE, false, "(?:sample |specimen )?collected(?: on| at)?|(?:sample )?collection date|sample date"),
        Rule("Next visit", DATE, false, "next visit|review on|follow[- ]?up(?: on| date)?"),
        // money and bank
        Rule("Account no.", ID, false, "(?:a/?c|account|acct)\\.? $NO"),
        Rule("Customer ID", ID, true, "(?:customer|cust|client)\\.? (?:id|$NO)|cif(?: $NO)?|crn"),
        Rule("Bank", TEXT, false, "bank(?: name)?"),
        Rule("Branch", TEXT, false, "branch(?: name)?"),
        Rule("Opening balance", MONEY, false, "opening balance"),
        Rule("Closing balance", MONEY, false, "closing balance|available balance"),
        Rule("Rent", MONEY, false, "(?:monthly )?rent(?: amount)?"),
        Rule("Deposit", MONEY, false, "(?:security )?deposit(?: amount)?"),
        // work and tax
        Rule("Employee ID", ID, false, "(?:employee|emp|staff)\\.? (?:id|code|$NO)"),
        Rule("Designation", TEXT, false, "designation"),
        Rule("Department", TEXT, false, "department|dept\\.?"),
        Rule("Gross pay", MONEY, false, "gross (?:pay|salary|earnings)|total earnings"),
        Rule("Net pay", MONEY, false, "net (?:pay|salary|pay(?:able)?)|take home(?: pay)?"),
        Rule("UAN", ID, false, "uan(?: $NO)?"),
        Rule("PF no.", ID, false, "e?pf (?:a/?c )?$NO"),
        Rule("Assessment year", ID, false, "assessment year"),
        Rule("Financial year", ID, false, "financial year"),
        Rule("Acknowledgement no.", ID, false, "ack(?:nowledge?ment)?\\.? $NO"),
        // study
        Rule("Roll no.", ID, false, "(?:roll|seat|hall ticket|enroll?ment) $NO"),
        Rule("Exam", TEXT, false, "exam(?:ination)?(?: name)?"),
        Rule("Course", TEXT, false, "course(?: name)?|programme"),
        Rule("School or college", TEXT, false, "(?:name of (?:the )?)?(?:school|college|institution|university)(?: name)?"),
        Rule("Marks", ID, false, "total marks(?: obtained)?|marks obtained|aggregate(?: marks)?|grand total"),
        Rule("Percentage", ID, false, "percentage|percentile"),
        Rule("CGPA", ID, false, "cgpa|sgpa|gpa"),
        Rule("Result", TEXT, false, "result|division"),
        // travel
        Rule("PNR", ID, true, "pnr(?: $NO)?"),
        Rule("Booking ID", ID, true, "(?:booking|order|confirmation) (?:id|$NO|ref(?:erence)?)"),
        Rule("Train", TEXT, true, "train(?: $NO)?(?: ?[/&]? ?name)?"),
        Rule("Flight", ID, true, "flight(?: $NO)?"),
        Rule("Seat", ID, true, "seats?|coach(?: ?/ ?(?:seat|berth))?|berth"),
        Rule("From", TEXT, true, "from|boarding(?: point| at| from| station)?|origin"),
        Rule("To", TEXT, true, "to|destination|dropping point"),
        Rule("Travel date", DATE, true, "date of journey|journey date|travel date|departure(?: date)?|d\\.?o\\.?j\\.?"),
        Rule("Check-in", DATE, true, "check[- ]?in(?: date)?"),
        Rule("Check-out", DATE, true, "check[- ]?out(?: date)?"),
        // household
        Rule("Consumer no.", ID, true, "(?:consumer|ca|rr|connection|service connection|subscriber) (?:id|$NO)"),
        Rule("Units used", ID, true, "units? (?:consumed|used|billed)|consumption"),
        Rule("Serial no.", ID, true, "serial $NO|imei(?: $NO)?|s/n"),
        Rule("Purchase date", DATE, false, "date of purchase|purchase date"),
        Rule("Warranty", TEXT, true, "warranty(?: period)?|guarantee(?: period)?"),
        // any paper
        Rule("Subject", TEXT, false, "sub(?:ject)?\\.?"),
        Rule("Reference no.", ID, false, "(?:our |your )?ref(?:erence)?\\.?(?: $NO)?|(?:letter|file) $NO"),
        Rule("Certificate no.", ID, false, "cert(?:ificate)?\\.? $NO"),
        Rule("Registration no.", ID, false, "(?:regn|registration|register|reg)\\.? $NO"),
        Rule("Registered on", DATE, false, "date of (?:registration|regn\\.?)|(?:registration|regn|reg)\\.? date"),
        Rule("Joining date", DATE, false, "date of joining|joining date"),
        Rule("Issue date", DATE, false, "date of issue|issue date|issued on|d\\.?o\\.?i\\.?"),
        Rule("Place of issue", TEXT, false, "place of issue"),
        Rule("Valid from", DATE, false, "valid from|(?:policy |risk )?(?:start|commencement) date|effective (?:date|from)"),
        Rule("Valid till", DATE, false, "valid(?:ity)? ?(?:till|up ?to|until|thru)|validity(?: ?\\(\\w+\\))?|(?:policy )?(?:expiry|expiration|end|renewal) date|date of expiry|expir(?:y|es)(?: on)?"),
        Rule("Due date", DATE, true, "(?:payment )?due date|last date(?: (?:of|for) payment)?|pay by|due on"),
        Rule("Period", PERIOD, true, "(?:billing|bill|statement|policy|pay|lease) period|period(?: of (?:insurance|cover|policy))?|pay month|for the month(?: of)?"),
        Rule("Address", ADDRESS, true, "(?:(?:permanent|present|correspondence|residential|communication|billing|postal|delivery) )?address|पता"),
    )
    private val order = rules.mapIndexed { i, r -> r.label to i }.toMap()
    private const val GENERIC = 500; private const val LAST = 900

    private val people = setOf(DocType.AADHAAR, DocType.PAN, DocType.LICENCE, DocType.PASSPORT, DocType.VOTER_ID, DocType.ID_PROOF,
        DocType.MARKSHEET, DocType.CERTIFICATE, DocType.SALARY_SLIP)

    // ---- what the rest of the app calls ----

    fun read(pages: List<List<Word>>, type: DocType): List<Detail> {
        val found = LinkedHashMap<String, Pair<Int, String>>()
        // Details are a help, never a reason to lose a scan. The tests check the values, so a fault still shows there.
        pages.forEach { if (it.isNotEmpty()) try { Sheet(it, type, found).read() } catch (_: RuntimeException) { } }
        return found.entries.sortedBy { it.value.first }.map { Detail(it.key, it.value.second) }.take(30)
    }

    /** What the paper is called in lists. [heading] is the first line that looks like a name. */
    fun title(type: DocType, details: List<Detail>, heading: String): String {
        fun d(l: String) = details.find { it.label == l }?.value.orEmpty()
        return when {
            type in people -> d("Name").ifBlank { "${d("Given name")} ${d("Surname")}".trim() }.ifBlank { type.label }
            type == DocType.VEHICLE_RC -> d("Vehicle no.").ifBlank { type.label }
            type == DocType.TICKET && d("From").isNotBlank() && d("To").isNotBlank() -> "${d("From")} to ${d("To")}"
            type == DocType.LETTER -> d("Subject").ifBlank { heading }.ifBlank { type.label }
            else -> heading.ifBlank { type.label }
        }.take(60)
    }

    /** Papers scanned before details existed are read from their stored words. Nothing is saved until the person confirms. */
    fun complete(d: Doc): Doc {
        if (d.details != null) return d
        val words = d.pages.map { it.words }
        // Runs while a paper is being opened, so a fault here must not close the app.
        val type = if (d.type == DocType.OTHER && !d.checked) try { BillReader.read(words).type } catch (_: RuntimeException) { d.type } else d.type
        return d.copy(type = type, details = read(words, type))
    }

    // ---- one page ----

    /** Words printed close together. A wide gap starts a new one, so columns stay apart. */
    private class Seg(val text: String, val x: Float, val y: Float, val right: Float, val bottom: Float, val row: Int) {
        val h get() = bottom - y
        operator fun plus(o: Seg) = Seg("$text ${o.text}", x, min(y, o.y), o.right, max(bottom, o.bottom), row)
    }

    private class Hit(val rule: Rule, val start: Int, val end: Int, val from: Int, val colon: Boolean)

    private class Sheet(page: List<Word>, val type: DocType, val found: MutableMap<String, Pair<Int, String>>) {
        val charWidth = page.filter { it.text.length > 1 }.map { it.box.w / it.text.length }.sorted().let { if (it.isEmpty()) .01f else it[it.size / 2] }
        val rows: List<List<Seg>> = BillReader.wordRows(page).mapIndexed { n, r -> split(n, r).let { s -> if (type.medical) listOf(mend(s.first())) + s.drop(1) else s } }
        val all = rows.flatten()
        val text = rows.joinToString("\n") { r -> r.joinToString("   ") { it.text } }
        val travel = type == DocType.TICKET || Regex("\\bpnr\\b", RegexOption.IGNORE_CASE).containsMatchIn(text)
        val usable = rules.filter { (it.bills || !type.isBill) && (travel || it.label !in setOf("From", "To")) && (type == DocType.MARKSHEET || it.label != "Marks") }

        fun split(n: Int, row: List<Word>): List<Seg> {
            val out = mutableListOf<Seg>(); var last: Word? = null
            for (w in row) {
                val one = Seg(w.text, w.box.x, w.box.y, w.box.x + w.box.w, w.box.y + w.box.h, n)
                val gap = last?.let { w.box.x - it.box.x - it.box.w } ?: Float.MAX_VALUE
                // A value whose colon stands apart from its label still belongs to that label.
                if (gap < 2.5f * charWidth || (out.isNotEmpty() && (w.text.startsWith(":") || out.last().text.endsWith(" :")))) out[out.lastIndex] = out.last() + one else out += one
                last = w
            }
            return out
        }

        /** The edge of a photo often hides the start of the first label in a row: "ent Name" was "Patient Name". */
        fun mend(s: Seg): Seg {
            val seen = s.text.takeWhile { it.isLetter() || it == ' ' }.trimEnd()
            val full = cuttable.firstOrNull { l -> seen.length in 6 until l.length && l.endsWith(seen, true) && l[l.length - seen.length - 1].isLetter() } ?: return s
            return Seg(full + s.text.drop(seen.length), s.x, s.y, s.right, s.bottom, s.row)
        }

        fun put(label: String, value: String?, at: Int = order[label] ?: GENERIC) {
            if (!value.isNullOrBlank()) found.putIfAbsent(label, at to value.trim())
        }

        fun rightOf(s: Seg) = rows[s.row].let { r -> r.getOrNull(r.indexOf(s) + 1) }
        fun under(s: Seg, reach: Float = 1.7f): Seg? = all.filter { o ->
            o.row in s.row + 1..s.row + 3 && o.y - s.bottom < s.h * reach &&
                (abs(o.x - s.x) < 5 * charWidth || min(o.right, s.right) - max(o.x, s.x) > .5f * min(o.right - o.x, s.right - s.x))
        }.minWithOrNull(compareBy({ it.row }, { abs(it.x - s.x) }))

        fun hits(t: String) = usable.flatMap { r ->
            r.re.findAll(t).map { m ->
                val sep = separator.matchAt(t, m.range.last + 1)!!
                Hit(r, m.range.first, m.range.last + 1, sep.range.last + 1, sep.groupValues[1].isNotEmpty())
            }
        }.sortedWith(compareBy({ it.start }, { it.start - it.end }))

        /** True for "Name", "Name:" or "Colour: Red", which can never be the value of another label. */
        fun isLabel(s: Seg) = generic.matches(s.text) || hits(s.text).any { it.start == 0 && (it.colon || it.from >= s.text.length) }

        fun read() {
            all.forEach { s -> if (!known(s) && !type.isBill) other(s) }
            people(); letter(); prose(); shapes()
        }

        /** Labels from the list. One line can hold several: "DOB: 01/01/1980 Sex: M". */
        fun known(s: Seg): Boolean {
            val t = s.text; val hs = hits(t); var pos = 0; var any = false
            while (true) {
                val next = hs.filter { it.start >= pos && if (any) it.colon || clean(it.rule, t.substring(it.from)) != null && it.rule.kind in tight else t.take(it.start).none(::latin) }
                    .firstNotNullOfOrNull { h ->
                        val end = hs.firstOrNull { it.start >= max(h.end, h.from) && it.start > h.start && (it.colon || (it.rule.kind in tight && loose(it, t.substring(it.from)) && it.from > h.from)) }?.start ?: t.length
                        val raw = t.substring(min(h.from, end), end).trim()
                        when {
                            raw.any(Char::isLetterOrDigit) -> if (h.colon || loose(h, raw)) value(h.rule, raw, s)?.let { Triple(h, it, end) } else null
                            end < t.length -> null
                            else -> listOfNotNull(rightOf(s), under(s)).firstNotNullOfOrNull { o ->
                                if (isLabel(o)) null else value(h.rule, o.text.trimStart(':', '-', ' '), o)?.let { Triple(h, it, end) }
                            }
                        }
                    } ?: return any
                put(next.first.rule.label, next.second); any = true; pos = max(next.third, next.first.end)
            }
        }

        /** Any other "Label: value", kept with the label the paper uses. */
        fun other(s: Seg) {
            val m = generic.find(s.text) ?: return
            var label = m.groupValues[1].trim(' ', '.', '-'); val words = label.split(' ')
            if (words.size > 4 || label.count(Char::isLetter) < 3 || plain.matches(label)) return
            val value = m.groupValues[2].ifBlank { rightOf(s)?.takeIf { !isLabel(it) }?.text ?: return }.trim()
            if (value.length > 90 || value.none(Char::isLetterOrDigit) || found.values.any { it.second == value }) return
            if (label.none(Char::isLowerCase) && label.length > 4) label = label.lowercase()
            put(label.replaceFirstChar(Char::uppercase), value)
        }

        fun value(r: Rule, raw: String, s: Seg): String? = if (r.kind != ADDRESS) clean(r, raw) else block(raw, s, 4).takeIf { it.length > 5 }

        /** Joins the lines below into one address, stopping after its PIN code. */
        fun block(first: String, s: Seg, lines: Int): String {
            val out = mutableListOf(first); var at = s
            while (out.size <= lines && !pin.containsMatchIn(out.last())) {
                val n = under(at, 1.1f) ?: break
                if (isLabel(n) || stop.containsMatchIn(n.text) || email.containsMatchIn(n.text)) break
                out += n.text; at = n
            }
            return out.map { it.trim(' ', ',', ':', '-') }.filter { it.isNotBlank() }.joinToString(", ")
        }

        /** Identity cards print the name without a label. */
        fun people() {
            if ("Name" in found || "Given name" in found) return
            fun nameLike(s: Seg) = s.text.length in 3..40 && s.text.split(' ').size <= 5 && s.text.first().isUpperCase() && s.text.all { it.isLetter() && it < '\u0250' || it in " ." } && !office.containsMatchIn(s.text)
            if (type == DocType.PAN) {
                val top = all.filter { nameLike(it) && !isLabel(it) }
                put("Name", top.getOrNull(0)?.text); put("Father's name", top.getOrNull(1)?.text)
            } else if (type == DocType.AADHAAR) {
                val birth = all.firstOrNull { Regex("dob|birth|\\b(?:fe)?male\\b", RegexOption.IGNORE_CASE).containsMatchIn(it.text) } ?: return
                put("Name", all.lastOrNull { it.row < birth.row && it.row >= birth.row - 3 && nameLike(it) }?.text)
            }
        }

        fun letter() {
            if (type != DocType.LETTER && type != DocType.OTHER) return
            for (s in all) {
                val m = party.find(s.text) ?: continue
                val label = when { m.groupValues[1].startsWith("t", true) -> "To"; m.groupValues[1].startsWith("f", true) || m.groupValues[1].startsWith("s", true) -> "From"; else -> "Return to" }
                val rest = m.groupValues[2].trim()
                val v = if (rest.isNotEmpty()) block(rest, s, 5) else under(s, 2f)?.takeIf { !isLabel(it) }?.let { block(it.text, it, 5) } ?: continue
                put(label, v, 1)
            }
        }

        /** Names inside sentences. */
        fun prose() {
            if (type.isBill) return
            val flat = text.replace(Regex("\\s+"), " ")
            certified.find(flat)?.let { put("Name", it.groupValues[1]) }
            between.find(flat)?.let { put("First party", it.groupValues[1], 0); put("Second party", it.groupValues[2], 0) }
        }

        fun shapes() {
            val up = text.uppercase()
            fun taken(v: String) = v.filter(Char::isDigit).let { d -> found.values.any { (_, x) -> x.any(Char::isDigit) && d in x.filter(Char::isDigit) } }
            Regex("(?<!\\d)\\d{4} ?\\d{4} ?\\d{4}(?!\\d)").findAll(up).map { it.value.replace(" ", "") }.firstOrNull(Aadhaar::isValid)
                ?.let { put("Aadhaar no.", "XXXX XXXX " + it.takeLast(4), 12) } // the full number is never copied out of the photo
            if (!type.isBill) {
                pan.find(up)?.let { put("PAN", it.value, 12) }
                if (type == DocType.LICENCE) licence.find(up)?.let { put("Licence no.", it.value) }
                if (type == DocType.VOTER_ID) Regex("\\b[A-Z]{3}\\d{7}\\b").find(up)?.let { put("Voter ID no.", it.value) }
                if (type == DocType.PASSPORT) Regex("\\b[A-Z]\\d{7}\\b").find(up)?.let { put("Passport no.", it.value) }
                if (type == DocType.VEHICLE_RC) plate.find(up)?.let { put("Vehicle no.", it.value) }
                Regex("\\b[A-Z]{4}0[A-Z0-9]{6}\\b").find(up)?.let { put("IFSC", it.value, order["Branch"]!!) }
                Regex("(?<![a-z])(fe)?male(?![a-z])", RegexOption.IGNORE_CASE).findAll(text).map { it.value.lowercase() }.toSet().singleOrNull()?.takeIf { type in people }?.let { put("Gender", it.replaceFirstChar(Char::uppercase)) }
                if (rules.none { it.kind == MONEY && it.label in found } && "Amount" !in found) {
                    val sums = Regex("(?:₹|\\brs\\.?|\\binr)\\s*([\\d,]+(?:\\.\\d{1,2})?)", RegexOption.IGNORE_CASE).findAll(text).mapNotNull { Money.parse(it.groupValues[1]) }.filter { it > 0 }.distinct().take(4).toList()
                    if (sums.size in 1..3) put(if (sums.size == 1) "Amount" else "Amounts", sums.joinToString(", ", transform = Money::rupees), GENERIC + 1)
                }
            }
            val phones = (phoneNamed.findAll(text).map { it.groupValues[1] } + mobile.findAll(text).map { it.value }.filter { !taken(it) })
                .map { it.trim().trimEnd('-') }.filter { p -> p.count(Char::isDigit) in 7..13 }.distinctBy { it.filter(Char::isDigit).takeLast(10) }.take(2).toList()
            put("Phone", phones.joinToString(", "), LAST)
            put("Email", email.find(text)?.value, LAST + 1)
            put("Website", Regex("(?:https?://)?www\\.[\\w-]+(?:\\.[\\w-]+)+", RegexOption.IGNORE_CASE).find(text)?.value, LAST + 2)
            if (listOf("Address", "To", "From", "Return to").none { it in found }) address()
        }

        /** An address without a label is found by its PIN code. */
        fun address() {
            // A letter like \u00f4 on an Indian address is a stroke or a stamp misread as print.
            val s = all.firstOrNull { pin.containsMatchIn(it.text) && it.text.count(Char::isLetter) > 4 && !isLabel(it) && !stop.containsMatchIn(it.text) && it.text.none { c -> c in '\u00C0'..'\u024F' } } ?: return
            val above = generateSequence(s) { a -> all.lastOrNull { it.row < a.row && it.row >= a.row - 2 && a.y - it.bottom < 1.1f * a.h && min(it.right, a.right) - max(it.x, a.x) > .4f * min(it.right - it.x, a.right - a.x) } }
                .drop(1).take(3)
                .takeWhile { place.containsMatchIn(it.text) && !isLabel(it) && !(BillReader.business.containsMatchIn(it.text) && it.text.none { c -> c.isDigit() || c == ',' }) }.toList().reversed()
            put("Address", (above + s).joinToString(", ") { it.text.trim(' ', ',') }.replace(contact, "").trim(' ', ',', '.', '|'), order["Address"]!!)
        }
    }

    // ---- values ----

    private val tight = setOf(DATE, ID, GENDER, BLOOD, SHORT, PLATE)
    private fun latin(c: Char) = c in 'a'..'z' || c in 'A'..'Z' || c in '0'..'9'

    /** Without a colon, "Name Ramesh Kumar" counts but "Name of the game" does not. */
    private fun loose(h: Hit, raw: String): Boolean = when (h.rule.kind) {
        DATE -> BillReader.datesIn(raw.take(14)).isNotEmpty() && raw.trimStart().firstOrNull()?.isDigit() == true
        ID, SHORT -> raw.trimStart().substringBefore(' ').any(Char::isDigit)
        MONEY -> amount.find(raw)?.range?.first == 0
        PLATE, GENDER, BLOOD -> clean(h.rule, raw) != null
        NAME -> h.rule.label != "Patient" && h.rule.label != "Doctor" && raw.split(' ').let { w -> w.size in 2..4 && w.all { it.first().isUpperCase() && it.all { c -> c.isLetter() || c == '.' } } }
        else -> false
    }

    private fun clean(r: Rule, raw: String): String? = when (r.kind) {
        NAME -> raw.split(Regex("[,;|(\\d]"))[0].trim(' ', '.', '-', ':', '/').takeIf { v -> v.count(Char::isLetter) >= 3 && v.length <= 50 && v.split(' ').size <= 7 && !blank.matches(v) }
        TEXT, ADDRESS -> raw.trim(' ', ':', '-', ',').take(100).takeIf { v -> v.count(Char::isLetterOrDigit) >= 2 }
        ID -> id(raw)?.takeIf { r.label != "Serial no." || it.length >= 6 }
        DATE -> date(r, raw)
        MONEY -> if (Regex("lakh|lac\\b|crore", RegexOption.IGNORE_CASE).containsMatchIn(raw)) raw.take(40) else amount.find(raw)?.takeIf { it.range.first <= 4 }?.let { Money.parse(it.groupValues[1]) }?.let(Money::rupees)
        PERIOD -> BillReader.datesIn(raw).sorted().let { d -> if (d.size >= 2) "${Dates.show(d.first().toString())} to ${Dates.show(d.last().toString())}" else raw.takeIf { it.length <= 40 && it.any(Char::isDigit) } }
        GENDER -> Regex("^\\W*(male|female|transgender|m|f)\\b", RegexOption.IGNORE_CASE).find(raw)?.groupValues?.get(1)?.lowercase()?.let { when (it) { "m" -> "Male"; "f" -> "Female"; else -> it.replaceFirstChar(Char::uppercase) } }
        BLOOD -> Regex("^\\W*((?:AB|A|B|O)\\s*(?:\\+|-|pos|neg)(?:\\s*ve|itive|ative)?)", RegexOption.IGNORE_CASE).find(raw)?.groupValues?.get(1)?.uppercase()
        SHORT -> raw.take(18).trim().takeIf { it.firstOrNull()?.isDigit() == true }
        PLATE -> plate.find(raw.uppercase())?.takeIf { it.range.first <= 2 }?.value
    }

    /** "KA 01 AB 1234" is one number; "12345 dated 01/02/2026" ends before "dated". */
    private fun id(raw: String): String? {
        val out = mutableListOf<String>()
        for (w in raw.split(' ').filter { it.isNotBlank() }) {
            if (out.any { o -> o.any(Char::isDigit) } && BillReader.datesIn(w).isNotEmpty()) break
            if (w.any(Char::isDigit) || w.none(Char::isLetterOrDigit) || (w.length <= 3 && w.none(Char::isLowerCase))) out += w else break
        }
        while (out.isNotEmpty() && out.last().none(Char::isDigit) && out.last() != "%") out.removeAt(out.lastIndex)
        return out.joinToString(" ").trim(' ', '.', ',', ':', '-', '/').takeIf { v -> v.any(Char::isDigit) && v.length <= 36 }
    }

    private fun date(r: Rule, raw: String): String? {
        val d = BillReader.datesIn(raw)
        if (d.isEmpty()) return Regex("\\b[a-z]{3,9}[ ,'-]*(?:19|20)\\d{2}\\b|\\b\\d{1,2}/(?:19|20)\\d{2}\\b|lifetime", RegexOption.IGNORE_CASE).find(raw)?.value
        val one = if (r.label == "Valid till") d.max() else d.first()
        // "80" in a birth date is 1980, not 2080.
        return Dates.show((if (r.label == "Date of birth" && one.isAfter(java.time.LocalDate.now())) one.minusYears(100) else one).toString())
    }

    // ---- shapes ----

    // Used with matchAt. Android and the PC disagree about \\G, so it must not be used here.
    private val separator = Regex("[\\s/|]*(?:\\([^)]{0,14}\\))?[\\u0900-\\u097F\\s/|]*\\.?\\s*((?:[:;=]|-(?=[\\s\\d])|–)?)[\\s:;-]*")
    // An empty "Name:" line picks up a stray word of small print, never a capital letter: "hospital", "the hospital".
    private val blank = Regex("[a-z]+|the [a-z ]+")
    private val cuttable = listOf("Patient Name", "Admitting Doctor", "Consulting Doctor", "Treating Doctor", "Admission Date", "Discharge Date")
    private val generic = Regex("^\\s*([A-Za-z][A-Za-z .'/&()-]{1,32}?)\\s*:\\s*(.*)$")
    private val plain = Regex("(?:bill |invoice )?dated?|notes?|n\\.?b|page|https?|dear.*|to|from|cc|encl.*|terms.*|total.*|time|timings?|(?:mob|phone|ph|tel|contact|cell|e-?mail|website|web|fax|helpline|customer care|toll free).*|gstin.*|pan(?: no)?|ifsc.*|aadhaar.*", RegexOption.IGNORE_CASE)
    private val amount = Regex("(?:₹|rs\\.?|inr)?\\s*(\\d[\\d,]*(?:\\.\\d{1,2})?)", RegexOption.IGNORE_CASE)
    private val pin = Regex("(?<![\\d.,/-])[1-9]\\d{2} ?\\d{3}(?![\\d.,/-]\\d|\\d)")
    private val stop = Regex("^\\W*(?:sub(?:ject)?|dear|respected|ref|date|from|to|sir|madam|phone|ph|mob|tel)\\b|₹|\\brs\\.", RegexOption.IGNORE_CASE)
    private val contact = Regex("[\\s,.|/-]*\\b(?:tel|telephone|phone|ph|mob|mobile|e-?mail|fax|website|gstin)\\b.*", RegexOption.IGNORE_CASE)
    private val place = Regex("\\b(?:road|rd|street|st|nagar|colony|layout|cross|main|floor|flat|house|plot|door|sector|phase|block|lane|marg|near|opp|post|village|vill|taluk|tehsil|dist|district|apartments?|apts?|towers?|building|bldg|complex|garden|gardens|extension|extn|no)\\b|\\d+[/-]\\d+|^#?\\d+,", RegexOption.IGNORE_CASE)
    private val office = Regex("government|govt|india|income|tax|department|permanent|account|number|signature|authority|aadhaar|card|commission", RegexOption.IGNORE_CASE)
    private val party = Regex("^\\s*(to|from|sender|(?:if )?undelivered,? ?(?:please )?(?:return|return to)?|(?:please )?return to)\\s*(?:$|[:,-]\\s*(.*)$)", RegexOption.IGNORE_CASE)
    private const val TITLE = "(?:(?:mrs?|ms|shri|sri|smt|kum|kumari|miss|master|dr|m/s)\\b\\.?[/ ]*)"
    private const val PROPER = "([A-Z][A-Za-z.]*(?: [A-Z][A-Za-z.]*){0,4})"
    private val certified = Regex("(?i:certif(?:y|ied) that (?:$TITLE)*)$PROPER")
    private val between = Regex("(?i:between)\\W+(?i:$TITLE)+$PROPER.{0,300}?(?i:\\band)\\W+(?i:$TITLE)+$PROPER")
    private val pan = Regex("(?<![A-Z0-9])[A-Z]{3}[ABCFGHLJPT][A-Z]\\d{4}[A-Z](?![A-Z0-9])")
    private val plate = Regex("(?<![A-Z0-9])[A-Z]{2}[ -]?\\d{1,2}[ -]?[A-Z]{1,3}[ -]?\\d{4}(?![A-Z0-9])")
    private val licence = Regex("(?<![A-Z0-9])[A-Z]{2}[ -]?\\d{2}[ -]?(?:19|20)\\d{2} ?\\d{7}(?!\\d)")
    private val email = Regex("[\\w.+-]+@[\\w-]+(?:\\.[\\w-]+)+")
    private val mobile = Regex("(?<![\\d/.-])(?:\\+?91[ -]?|0)?[6-9]\\d{4}[ -]?\\d{5}(?![\\d/-])")
    private val phoneNamed = Regex("(?<![a-z])(?:phone|ph|mobile|mob|tel|telephone|contact|cell|helpline|customer care|toll free)\\s*\\.?\\s*(?:no|number|nos)?\\s*[.:-]*\\s*(\\+?\\d[\\d ()-]{6,15}\\d)", RegexOption.IGNORE_CASE)
}
