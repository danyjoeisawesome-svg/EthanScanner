package com.ethanscanner.app.core

import kotlinx.serialization.Serializable

/** Rectangle in fractions (0..1) of the page. */
@Serializable
data class Box(val x: Float, val y: Float, val w: Float, val h: Float) {
    fun padded(): Box {
        val px = h * 0.15f
        val l = (x - px).coerceAtLeast(0f); val t = (y - px).coerceAtLeast(0f)
        return Box(l, t, (x + w + px).coerceAtMost(1f) - l, (y + h + px).coerceAtMost(1f) - t)
    }

    /** Where this box lands after the page is turned clockwise by [quarters] x 90 degrees. */
    fun turned(quarters: Int): Box {
        var b = this
        repeat(((quarters % 4) + 4) % 4) { b = Box(1f - b.y - b.h, b.x, b.h, b.w) }
        return b
    }
}

@Serializable
data class Word(val text: String, val box: Box)

enum class Look(val label: String) {
    CLEAN("Clean colour"), TEXT("Black & white"), FADED("Faded bill"), GREY("Grey"), PHOTO("Original")
}

@Serializable
data class Page(
    val id: String,
    val look: Look = Look.CLEAN,
    val turns: Int = 0,
    /** Blacked-out areas, stored relative to the unrotated original. */
    val masks: List<Box> = emptyList(),
    val words: List<Word> = emptyList(),
    /** Changes whenever the finished picture is rebuilt, so the UI knows to reload it. */
    val rev: Int = 0,
)

/** [isBill] papers count in Expenses. The names are stored in the vault, so never rename one. */
enum class DocType(val label: String, val isBill: Boolean = false, val medical: Boolean = false) {
    INVOICE("GST invoice", isBill = true),
    RECEIPT("Shop receipt", isBill = true),
    UTILITY_BILL("Electricity / phone / water bill", isBill = true),
    TICKET("Ticket / booking", isBill = true),
    HOSPITAL_BILL("Hospital bill", isBill = true, medical = true),
    PHARMACY_BILL("Pharmacy bill", isBill = true, medical = true),
    LAB_BILL("Lab / test bill", isBill = true, medical = true),
    DOCTOR_BILL("Doctor's fee", isBill = true, medical = true),
    PAYMENT_RECEIPT("Payment receipt", medical = true),
    AADHAAR("Aadhaar card"),
    PAN("PAN card"),
    LICENCE("Driving licence"),
    PASSPORT("Passport"),
    VOTER_ID("Voter ID"),
    ID_PROOF("Other ID proof"),
    VEHICLE_RC("Vehicle RC"),
    POLICY("Insurance policy / card", medical = true),
    LETTER("Letter / post"),
    CERTIFICATE("Certificate"),
    MARKSHEET("Marksheet"),
    AGREEMENT("Agreement / deed"),
    BANK_STATEMENT("Bank statement / passbook"),
    SALARY_SLIP("Salary slip"),
    TAX_PAPER("Tax paper"),
    WARRANTY("Warranty card"),
    VISITING_CARD("Visiting card"),
    DISCHARGE_SUMMARY("Discharge summary", medical = true),
    PRESCRIPTION("Prescription", medical = true),
    LAB_REPORT("Test report", medical = true),
    CLAIM_FORM("Claim form", medical = true),
    BANK_PROOF("Cancelled cheque", medical = true),
    IMPLANT("Implant sticker / invoice", medical = true),
    ACCIDENT("MLC / FIR", medical = true),
    SETTLEMENT("Insurer's letter", medical = true),
    OTHER("Other document"),
}

enum class Category(val label: String) {
    MEDICAL("Medical"), TRAVEL("Travel & fuel"), FOOD("Food"), OFFICE("Office & business"),
    UTILITIES("Bills & utilities"), SHOPPING("Shopping"), OTHER("Other")
}

@Serializable
data class BillFields(
    val vendor: String = "",
    val billNo: String = "",
    val date: String? = null,
    val gstin: String = "",
    val cgst: Long? = null,
    val sgst: Long? = null,
    val igst: Long? = null,
    val total: Long? = null,
) {
    val gst: Long get() = (cgst ?: 0) + (sgst ?: 0) + (igst ?: 0)
}

/** Something printed on the paper, under the label the person sees. */
@Serializable
data class Detail(val label: String, val value: String)

@Serializable
data class Doc(
    val id: String,
    val title: String,
    val type: DocType,
    val created: Long,
    val pages: List<Page>,
    val fields: BillFields = BillFields(),
    /** Null on papers scanned before details were read. See DetailReader.complete. */
    val details: List<Detail>? = null,
    val category: Category = Category.OTHER,
    /** A paper lives in one place: a claim, a folder, or neither. */
    val caseId: String? = null,
    val folderId: String? = null,
    /** False until the person has looked at what the app read. */
    val checked: Boolean = false,
)

enum class ClaimKind(val label: String) { REIMBURSEMENT("Reimbursement"), CASHLESS("Cashless") }
enum class ClaimStatus(val label: String) {
    COLLECTING("Collecting"), SUBMITTED("Submitted"), QUERY("Query raised"),
    APPROVED("Approved"), PAID("Money received"), REJECTED("Rejected")
}

@Serializable
data class ClaimCase(
    val id: String,
    val patient: String,
    val hospital: String = "",
    val insurer: String = "",
    val policyNo: String = "",
    val claimNo: String = "",
    val kind: ClaimKind = ClaimKind.REIMBURSEMENT,
    val admitted: String? = null,
    val discharged: String? = null,
    val submitBy: String? = null,
    val preDays: Int = 30,
    val postDays: Int = 60,
    val accident: Boolean = false,
    val implant: Boolean = false,
    val status: ClaimStatus = ClaimStatus.COLLECTING,
    val received: Long = 0,
    /** Checklist rows the person said do not apply. */
    val notNeeded: Set<String> = emptySet(),
    val created: Long = 0,
) {
    val title get() = if (hospital.isBlank()) patient else "$patient, $hospital"
}

@Serializable
data class Folder(val id: String, val name: String, val created: Long = 0)

@Serializable
data class Settings(val lock: Boolean = false, val lastBackup: Long = 0)

@Serializable
data class VaultState(
    val version: Int = 1,
    val docs: List<Doc> = emptyList(),
    val cases: List<ClaimCase> = emptyList(),
    val folders: List<Folder> = emptyList(),
    val settings: Settings = Settings(),
)
