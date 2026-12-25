package com.ethanscanner.app.core

import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Money is always whole paise, never floating point. */
object Money {
    /** 12345678 paise -> "1,23,456.78" (lakh/crore grouping). */
    fun plain(paise: Long): String {
        val abs = kotlin.math.abs(paise)
        val rupees = (abs / 100).toString()
        val head = rupees.dropLast(3)
        val tail = rupees.takeLast(3)
        val grouped = if (head.isEmpty()) tail
        else head.reversed().chunked(2).joinToString(",").reversed() + "," + tail
        return (if (paise < 0) "-" else "") + grouped + "." + (abs % 100).toString().padStart(2, '0')
    }

    fun rupees(paise: Long) = "₹" + plain(paise).removeSuffix(".00")

    /** Parses what a person types or a bill prints: "1,23,456.5", "₹ 450/-", "Rs. 90". Null if not an amount. */
    fun parse(text: String): Long? {
        val s = text.trim()
            .replace(Regex("^(?:₹|rs\\.?|inr)\\s*", RegexOption.IGNORE_CASE), "")
            .replace(Regex("\\s*/?-$"), "")
            .replace(",", "").trim()
        val m = Regex("(\\d{1,10})(?:\\.(\\d{1,2}))?").matchEntire(s) ?: return null
        return m.groupValues[1].toLong() * 100 + m.groupValues[2].padEnd(2, '0').toLong()
    }

    /** For edit fields: no grouping, no trailing zeros. */
    fun input(paise: Long?): String =
        if (paise == null) "" else if (paise % 100 == 0L) (paise / 100).toString()
        else "${paise / 100}.${(paise % 100).toString().padStart(2, '0')}"
}

object Dates {
    private val out = DateTimeFormatter.ofPattern("dd MMM yyyy", Locale.ENGLISH)
    fun show(iso: String?): String = parseIso(iso)?.format(out) ?: ""
    fun parseIso(iso: String?): LocalDate? = iso?.let { runCatching { LocalDate.parse(it) }.getOrNull() }

    /** Date boxes hold just the typed digits, ddmmyyyy. */
    fun digits(iso: String?): String = parseIso(iso)?.format(DateTimeFormatter.ofPattern("ddMMyyyy")) ?: ""
    fun fromDigits(d: String): String? = if (d.length != 8) null
    else runCatching { LocalDate.of(d.substring(4).toInt(), d.substring(2, 4).toInt(), d.substring(0, 2).toInt()) }.getOrNull()?.takeIf { it.year in 1900..2100 }?.toString()

    /** Indian financial year, April to March. Returned as its starting calendar year. */
    fun fyStart(d: LocalDate): Int = if (d.monthValue >= 4) d.year else d.year - 1
    fun fyLabel(start: Int): String = "FY $start-${((start + 1) % 100).toString().padStart(2, '0')}"
}

object Gstin {
    private const val ALPHABET = "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZ"
    private val shape = Regex("\\d{2}[A-Z]{5}\\d{4}[A-Z][1-9A-Z]Z[0-9A-Z]")

    fun isValid(s: String): Boolean = shape.matches(s) && checkChar(s.take(14)) == s[14]

    fun checkChar(first14: String): Char {
        var sum = 0
        first14.forEachIndexed { i, c ->
            val p = ALPHABET.indexOf(c) * (if (i % 2 == 0) 1 else 2)
            sum += p / 36 + p % 36
        }
        return ALPHABET[(36 - sum % 36) % 36]
    }

    /** Finds a GSTIN in OCR text, undoing the usual letter/digit mix-ups by position. */
    fun find(text: String): String? {
        val up = text.uppercase()
        for (m in Regex("(?<![A-Z0-9])[A-Z0-9]{15}(?![A-Z0-9])").findAll(up)) {
            repair(m.value).firstOrNull(::isValid)?.let { return it }
        }
        return null
    }

    private fun repair(raw: String): List<String> {
        val digits = mapOf('O' to '0', 'I' to '1', 'L' to '1', 'S' to '5', 'B' to '8', 'Z' to '2', 'G' to '6', 'Q' to '0')
        val letters = mapOf('0' to 'O', '1' to 'I', '5' to 'S', '8' to 'B', '2' to 'Z', '6' to 'G')
        val fixed = raw.mapIndexed { i, c ->
            when (i) {
                0, 1, in 7..10 -> digits[c] ?: c
                in 2..6, 11 -> letters[c] ?: c
                13 -> if (c == '2') 'Z' else c
                else -> c
            }
        }.joinToString("")
        return listOf(raw, fixed)
    }
}

object Aadhaar {
    private val d = arrayOf(
        intArrayOf(0, 1, 2, 3, 4, 5, 6, 7, 8, 9), intArrayOf(1, 2, 3, 4, 0, 6, 7, 8, 9, 5),
        intArrayOf(2, 3, 4, 0, 1, 7, 8, 9, 5, 6), intArrayOf(3, 4, 0, 1, 2, 8, 9, 5, 6, 7),
        intArrayOf(4, 0, 1, 2, 3, 9, 5, 6, 7, 8), intArrayOf(5, 9, 8, 7, 6, 0, 4, 3, 2, 1),
        intArrayOf(6, 5, 9, 8, 7, 1, 0, 4, 3, 2), intArrayOf(7, 6, 5, 9, 8, 2, 1, 0, 4, 3),
        intArrayOf(8, 7, 6, 5, 9, 3, 2, 1, 0, 4), intArrayOf(9, 8, 7, 6, 5, 4, 3, 2, 1, 0),
    )
    private val p = arrayOf(
        intArrayOf(0, 1, 2, 3, 4, 5, 6, 7, 8, 9), intArrayOf(1, 5, 7, 6, 2, 8, 3, 0, 9, 4),
        intArrayOf(5, 8, 0, 3, 7, 9, 6, 1, 4, 2), intArrayOf(8, 9, 1, 6, 0, 4, 3, 5, 2, 7),
        intArrayOf(9, 4, 5, 3, 1, 2, 6, 8, 7, 0), intArrayOf(4, 2, 8, 6, 5, 7, 3, 9, 0, 1),
        intArrayOf(2, 7, 9, 3, 8, 0, 6, 4, 1, 5), intArrayOf(7, 0, 4, 6, 9, 1, 3, 2, 5, 8),
    )

    /** Verhoeff checksum, which every real Aadhaar number satisfies. */
    fun isValid(digits: String): Boolean {
        if (digits.length != 12 || digits.any { it !in '0'..'9' } || digits[0] < '2') return false
        var c = 0
        digits.reversed().forEachIndexed { i, ch -> c = d[c][p[i % 8][ch - '0']] }
        return c == 0
    }

    /**
     * One box per Aadhaar number found, covering its first 8 digits and leaving the last 4 visible
     * (the "masked Aadhaar" form).
     */
    fun maskBoxes(words: List<Word>): List<Box> = BillReader.wordRows(words).flatMap { row ->
        row.indices.mapNotNull { i ->
            val one = row[i]
            if (isValid(one.text.filter { it != '-' })) return@mapNotNull one.box.copy(w = one.box.w * 0.66f).padded()
            val three = row.drop(i).take(3)
            if (three.size < 3 || three.any { it.text.length != 4 } || !isValid(three.joinToString("") { it.text })) return@mapNotNull null
            val (a, b, c) = three.map { it.box }
            val y = minOf(a.y, b.y)
            // Stop halfway across the gap, so the last 4 digits are not clipped.
            val all = Box(a.x, y, b.x + b.w - a.x, maxOf(a.y + a.h, b.y + b.h) - y).padded()
            all.copy(w = (b.x + b.w + c.x) / 2 - all.x)
        }
    }
}
