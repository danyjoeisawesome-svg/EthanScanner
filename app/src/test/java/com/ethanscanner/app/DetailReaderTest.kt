package com.ethanscanner.app

import com.ethanscanner.app.core.*
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate

class DetailReaderTest {
    /** Lays text out like a printed page: one letter is one column, a blank line is a gap. Three spaces make a new column. */
    private fun page(s: String): List<Word> = s.trimIndent().lines().flatMapIndexed { n, line ->
        Regex("\\S+").findAll(line).map { Word(it.value, Box(.02f + it.range.first * .011f, .02f + n * .02f, it.value.length * .011f, .014f)) }.toList()
    }
    private fun read(vararg s: String) = BillReader.read(s.map(::page), LocalDate.of(2026, 12, 23))
    private fun check(r: Reading, type: DocType, title: String?, vararg want: Pair<String, String>) {
        val got = r.details.associate { it.label to it.value }; val all = "${r.type} '${r.title}' $got"
        assertEquals(all, type, r.type); if (title != null) assertEquals(all, title, r.title)
        want.forEach { (l, v) -> assertEquals("$l in $all", v, got[l]) }
    }

    @Test fun aadhaarFrontAndBack() {
        val r = read("Government of India\nRamesh Kumar\nDOB: 05/08/1985\nMALE\n2341 2341 2346",
            "Unique Identification Authority of India\nAddress:\nS/O Suresh Kumar, 12 Gandhi Road\nIndiranagar, Bengaluru\nKarnataka - 560038")
        check(r, DocType.AADHAAR, "Ramesh Kumar", "Date of birth" to "05 Aug 1985", "Gender" to "Male", "Aadhaar no." to "XXXX XXXX 2346",
            "Address" to "S/O Suresh Kumar, 12 Gandhi Road, Indiranagar, Bengaluru, Karnataka - 560038")
        assertFalse(r.details.toString(), "2341" in r.details.toString())
    }
    @Test fun panOldAndNew() {
        check(read("INCOME TAX DEPARTMENT   GOVT. OF INDIA\nRAHUL SHARMA\nMOHAN SHARMA\n01/02/1980\nPermanent Account Number\nABCPS1234F"),
            DocType.PAN, "RAHUL SHARMA", "Father's name" to "MOHAN SHARMA", "PAN" to "ABCPS1234F")
        check(read("INCOME TAX DEPARTMENT   GOVT. OF INDIA\nPermanent Account Number Card\nABCPS1234F\nनाम / Name\nRAHUL SHARMA\nपिता का नाम / Father's Name\nMOHAN SHARMA\nजन्म की तारीख / Date of Birth\n01/02/1980"),
            DocType.PAN, "RAHUL SHARMA", "Father's name" to "MOHAN SHARMA", "Date of birth" to "01 Feb 1980", "PAN" to "ABCPS1234F")
    }
    @Test fun drivingLicence() = check(read("INDIAN UNION DRIVING LICENCE\nDL No: KA01 20150001234\nIssue Date: 12/03/2015   Validity (NT): 11/03/2035\nName: PRIYA NAIR\nDate of Birth: 09/07/1994   Blood Group: O+\nS/D/W of: GOPAL NAIR"),
        DocType.LICENCE, "PRIYA NAIR", "Licence no." to "KA01 20150001234", "Valid till" to "11 Mar 2035", "Issue date" to "12 Mar 2015", "Date of birth" to "09 Jul 1994", "Blood group" to "O+")
    @Test fun passportLabelsAboveValues() = check(read("""
        REPUBLIC OF INDIA
        Type   Country Code   Passport No.
        P      IND            M1234567
        Surname
        NAIR
        Given Name(s)
        PRIYA GOPAL
        Nationality   Sex   Date of Birth
        INDIAN        F     09/07/1994
        Place of Birth
        KOCHI, KERALA
        Date of Issue   Date of Expiry
        12/03/2019      11/03/2029"""), DocType.PASSPORT, "PRIYA GOPAL NAIR", "Passport no." to "M1234567", "Surname" to "NAIR", "Gender" to "Female",
        "Date of birth" to "09 Jul 1994", "Issue date" to "12 Mar 2019", "Valid till" to "11 Mar 2029", "Place of birth" to "KOCHI, KERALA")
    @Test fun vehicleRc() = check(read("GOVERNMENT OF KARNATAKA\nCertificate of Registration\nRegn. No: KA 01 AB 1234   Date of Regn: 14/06/2021\nChassis No: MA3EJKD1S00123456\nEngine No: K10BN1234567\nOwner Name: ANIL RAO\nFuel: PETROL\nVehicle Class: MOTOR CAR"),
        DocType.VEHICLE_RC, "KA 01 AB 1234", "Chassis no." to "MA3EJKD1S00123456", "Engine no." to "K10BN1234567", "Name" to "ANIL RAO", "Fuel" to "PETROL", "Registered on" to "14 Jun 2021", "Vehicle Class" to "MOTOR CAR")
    @Test fun motorPolicy() = check(read("ACME GENERAL INSURANCE CO LTD\nCertificate of Insurance cum Policy Schedule\nPolicy No: 3001/12345678/00/000\nInsured Name: ANIL RAO\nPeriod of Insurance: 14/06/2026 to 13/06/2027\nSum Insured: Rs. 5,50,000\nTotal Premium: Rs. 12,345.00\nNominee: SITA RAO"),
        DocType.POLICY, null, "Policy no." to "3001/12345678/00/000", "Name" to "ANIL RAO", "Period" to "14 Jun 2026 to 13 Jun 2027", "Sum insured" to "₹5,50,000", "Premium" to "₹12,345", "Nominee" to "SITA RAO")
    @Test fun marksheetIsNotAnExpense() {
        val r = read("KARNATAKA SECONDARY EDUCATION BOARD\nSTATEMENT OF MARKS\nName of the Candidate: MEERA IYER\nRoll No: 2023104567\nMathematics   95\nScience   91\nGrand Total   560/625\nPercentage: 89.6 %\nResult: Distinction")
        check(r, DocType.MARKSHEET, "MEERA IYER", "Roll no." to "2023104567", "Marks" to "560/625", "Percentage" to "89.6 %", "Result" to "Distinction"); assertFalse(r.type.isBill)
    }
    @Test fun certificateSentence() = check(read("CITY COLLEGE\nBONAFIDE CERTIFICATE\nCertificate No: BC/2026/118   Date: 02/11/2026\nThis is to certify that Ms. Meera Iyer is a student\nof this college."),
        DocType.CERTIFICATE, "Meera Iyer", "Certificate no." to "BC/2026/118")
    @Test fun passbook() = check(read("STATE BANK OF INDIA\nPassbook\nAccount No: 30123456789   CIF No: 85123456789\nCustomer Name: ANIL RAO\nBranch: INDIRANAGAR   IFSC: SBIN0001234\nOpening Balance   12,500.00"),
        DocType.BANK_STATEMENT, null, "Account no." to "30123456789", "Customer ID" to "85123456789", "Name" to "ANIL RAO", "Branch" to "INDIRANAGAR", "IFSC" to "SBIN0001234", "Opening balance" to "₹12,500")
    @Test fun salarySlipIsNotAnExpense() {
        val r = read("ACME SOFTWARE PVT LTD\nSalary Slip for the month of November 2026\nEmployee Name: ANIL RAO   Employee ID: E1042\nDesignation: Engineer   Department: Platform\nTotal Earnings   95,000.00\nNet Pay: Rs. 82,450.00")
        check(r, DocType.SALARY_SLIP, "ANIL RAO", "Employee ID" to "E1042", "Designation" to "Engineer", "Department" to "Platform", "Gross pay" to "₹95,000", "Net pay" to "₹82,450"); assertFalse(r.type.isBill)
    }
    @Test fun electricityBill() {
        val r = read("CITY ELECTRICITY SUPPLY COMPANY\nElectricity Bill\nConsumer No: 1234567890\nName: ANIL RAO\nBill Date: 05/12/2026   Due Date: 20/12/2026\nUnits Consumed: 214\nNet Amount Payable   1,846.00")
        check(r, DocType.UTILITY_BILL, null, "Consumer no." to "1234567890", "Due date" to "20 Dec 2026", "Units used" to "214", "Name" to "ANIL RAO")
        assertEquals(184600L, r.fields.total); assertEquals(Category.UTILITIES, r.category); assertEquals("2026-12-05", r.fields.date)
    }
    @Test fun trainTicket() {
        val r = read("INDIAN RAILWAYS\nElectronic Reservation Slip\nPNR: 8524567890   Train No./Name: 12658 / BENGALURU MAIL\nFrom: MGR CHENNAI CTL   To: KSR BENGALURU\nDate of Journey: 22/12/2026   Seat: S4 / 23\nTotal Fare   Rs. 345.00")
        check(r, DocType.TICKET, "MGR CHENNAI CTL to KSR BENGALURU", "PNR" to "8524567890", "Travel date" to "22 Dec 2026", "Seat" to "S4 / 23")
        assertEquals(Category.TRAVEL, r.category); assertNull(r.details.find { it.label == "Phone" })
    }
    @Test fun officeLetter() = check(read("SUNSHINE APARTMENTS OWNERS ASSOCIATION\nRef: SAOA/2026/41   Date: 01/12/2026\n\nTo,\nMr. Anil Rao\nFlat 204, 12 Gandhi Road\nBengaluru - 560038\n\nSubject: Repair of the water tank\n\nDear Sir,\nThe tank will be repaired. Call 9876543210 for help.\nYours faithfully,\nSecretary"),
        DocType.LETTER, "Repair of the water tank", "To" to "Mr. Anil Rao, Flat 204, 12 Gandhi Road, Bengaluru - 560038", "Reference no." to "SAOA/2026/41", "Phone" to "9876543210")
    @Test fun envelope() = check(read("BOOK POST\n\n   To\n   Smt. Lakshmi Devi\n   No. 7, Temple Street\n   Mylapore, Chennai 600004\n\n\nIf undelivered please return to:\nACME TRUST\n14 Mount Road, Chennai 600002"),
        DocType.LETTER, null, "To" to "Smt. Lakshmi Devi, No. 7, Temple Street, Mylapore, Chennai 600004", "Return to" to "ACME TRUST, 14 Mount Road, Chennai 600002")
    @Test fun visitingCard() = check(read("Priya Nair\nArchitect\nNo. 14, 2nd Main Road\nIndiranagar, Bengaluru 560038\nMob: +91 98765 43210\npriya@example.com\nwww.example.com"),
        DocType.VISITING_CARD, "Priya Nair", "Phone" to "+91 98765 43210", "Email" to "priya@example.com", "Website" to "www.example.com", "Address" to "No. 14, 2nd Main Road, Indiranagar, Bengaluru 560038")
    @Test fun rentalAgreement() = check(read("RENTAL AGREEMENT\nThis agreement is made on 01/11/2026 between Mr. Anil Rao residing at\nBengaluru and Mrs. Priya Nair residing at Kochi.\nThe monthly rent is Rs. 25,000 and the advance is Rs. 1,00,000."),
        DocType.AGREEMENT, null, "First party" to "Anil Rao", "Second party" to "Priya Nair", "Amounts" to "₹25,000, ₹1,00,000")
    @Test fun medicalPapers() {
        check(read("CITY HOSPITAL\nDISCHARGE SUMMARY\nPatient Name: Ramesh Kumar   Age/Sex: 45 Y / M\nUHID: SH123456\nDate of Admission: 10/11/2026   Date of Discharge: 14/11/2026\nConsultant: Dr. S. Iyer\nDiagnosis: Acute appendicitis"),
            DocType.DISCHARGE_SUMMARY, "CITY HOSPITAL", "Patient" to "Ramesh Kumar", "Age" to "45 Y / M", "Hospital no." to "SH123456", "Admitted" to "10 Nov 2026", "Discharged" to "14 Nov 2026", "Doctor" to "Dr. S. Iyer", "Diagnosis" to "Acute appendicitis")
        check(read("ABC Labs\nPatient: Sita Rao   Ref. By: Dr. Rao\nSample Collected: 03/12/2026\nHaemoglobin 13.2 g/dL\nReference Range 12-15"), DocType.LAB_REPORT, null, "Patient" to "Sita Rao", "Doctor" to "Dr. Rao", "Sample taken" to "03 Dec 2026")
    }
    @Test fun anUnknownFormKeepsItsOwnLabels() = check(read("GREEN VALLEY SPORTS CLUB\nMEMBERSHIP FORM\nFavourite Sport : Badminton\nLocker   : 42B\nT-shirt Size: L\nEmergency Contact Person: Sita Rao\nCOACH NAME: Vikram Singh"),
        DocType.OTHER, "GREEN VALLEY SPORTS CLUB", "Favourite Sport" to "Badminton", "Locker" to "42B", "Emergency Contact Person" to "Sita Rao", "Coach name" to "Vikram Singh")
    @Test fun spacesLostByTheReader() = check(read("INDIAN UNION DRIVING LICENCE\nDLNo:KA0120150001234\nName:PRIYA NAIR\nDateofBirth:09/07/1994"), DocType.LICENCE, "PRIYA NAIR", "Licence no." to "KA0120150001234", "Date of birth" to "09 Jul 1994")
    @Test fun billsKeepOnlyUsefulExtras() {
        val r = read("SUNRISE HOSPITAL\nNo. 14, 2nd Main Road, Bengaluru 560038\nFinal Bill No: IP/2026/004512   Bill Date: 14/11/2026\nPatient: Ramesh Kumar\nRoom Rent: 24,000.00\nNet Payable   24,000.00")
        check(r, DocType.HOSPITAL_BILL, "SUNRISE HOSPITAL", "Patient" to "Ramesh Kumar", "Address" to "No. 14, 2nd Main Road, Bengaluru 560038")
        assertEquals(r.details.toString(), 2, r.details.size)
    }
    /** A page held in a pile: its heading is cut by the top of the photo and the starts of its labels are hidden. */
    private fun cutPage(s: String) = page(s).map { w -> w.copy(box = w.box.copy(y = w.box.y - .02f)) }
    @Test fun billCutAtTheTopAndLeft() {
        val under = "Name: hopital\nRelation with the Patient :"
        val last = cutPage("N IVLUIOALCUMFLEX\nBAUG\nUnit : B / 2\nPrint Date :\nBILL OF SUPPLY\nent Name   Mrs Kavita Deshmukh   Reg. No.   C000012345\nNear Lake Garden,   Age   47\nNo   F0201234   Admission Date   05/11/2026\nDate   16/11/2026 4:25PM   Discharge Date   16/11/2026\nnitting Doctor   Joshi Anand\nNO   Particulars   Net Amount\n8   Linen   640.00\nill Total   12,845.00\nt Payable   12,845.00\nbank account registered with the hospital\n$under")
        val middle = cutPage("HRI ASHIRWAD TIUSI! 041\nple.com\nASHIRWAD TRUST'S MEDICAL COMPLEX\nUnit : B / 2\nBILL OF SUPPLY\nMrs Kavita Deshmukh   Reg. No.   C000012345\nF0201234   Admission Date   05/11/2026\n16/11/2026 4:25PM   Discharge Date   16/11/2026\nVisit Fees   5,500.00\nName: the hospital\nRelation with the Patient :")
        val first = cutPage("oad, ple com\n3.4 SHRI ASHIRWADTRUST'S nashik-4220.Tel 555 MEDICAL Emal COMPLE ashwd\nBILL OF SUPPLY\nent Name   Mrs Kavita Deshmukh   Reg. No.   C000012345\nINo   F0201234   Admission Date   05/11/2026\nI Date   16/11/2026 4:25PM   Discharge Date   16/11/2026\nmitting Doctor   Joshi Anand\nBed Charges   3,150.00")
        val r = BillReader.read(listOf(last, middle, first), LocalDate.of(2026, 12, 23))
        check(r, DocType.HOSPITAL_BILL, "ASHIRWAD TRUST'S MEDICAL COMPLEX", "Patient" to "Mrs Kavita Deshmukh", "Doctor" to "Joshi Anand", "Admitted" to "05 Nov 2026", "Discharged" to "16 Nov 2026", "Age" to "47")
        assertEquals("F0201234", r.fields.billNo); assertEquals(1284500L, r.fields.total); assertEquals("2026-11-16", r.fields.date)
        assertEquals("ASHIRWAD TRUST'S MEDICAL COMPLEX", r.fields.vendor); assertNull(r.details.toString(), r.details.find { it.label == "Name" })
    }
    /** The heading of the first page stays, unless it is cut and another page has a better one. */
    @Test fun aGoodHeadingIsNotReplaced() {
        val more = page("SHREE MEDICAL STORES\nTotal   90.00")
        fun title(vararg p: List<Word>) = BillReader.read(p.toList(), LocalDate.of(2026, 12, 23)).title
        assertEquals("ANAND AND SONS", title(page("ANAND AND SONS\nTotal   40.00"), more))
        assertEquals("ANAND AND SONS", title(cutPage("ANAND AND SONS\nMedical equipment\nTotal   40.00")))
        assertEquals("ANAND AND SONS", title(cutPage("ANAND AND SONS\nTotal   40.00"), page("Terms and conditions\nGoods once sold")))
    }
    @Test fun addressInAHeadingStopsBeforeThePhone() = check(read("hri trust\nLark, Nashik 422 001 \u00f4\nSHRI MEDICAL COMPLEX\n3-4, Gandhi Road, Nashik - 422 005. Tel: 5550 1234 Email: help@example.com\nBill No: 77\nHospital bed charges   90.00\nTotal   90.00"),
        DocType.HOSPITAL_BILL, null, "Address" to "3-4, Gandhi Road, Nashik - 422 005")
    @Test fun plainProseGivesNoRubbish() {
        val r = read("My holiday\nWe went from the station to the beach and the name of the\ngame was fun. The result of the match did not matter to us.")
        assertEquals(r.details.toString(), 0, r.details.size)
    }
    @Test fun olderPapersAreReadFromTheirStoredWords() {
        val d = Doc("1", "BOOK POST", DocType.OTHER, 0, listOf(Page("p", words = page("BOOK POST\n\nTo\nSmt. Lakshmi Devi\nMylapore, Chennai 600004"))))
        val c = DetailReader.complete(d); assertEquals(DocType.LETTER, c.type); assertEquals("Smt. Lakshmi Devi, Mylapore, Chennai 600004", c.details!!.first { it.label == "To" }.value)
        assertEquals(emptyList<Detail>(), DetailReader.complete(d.copy(details = emptyList())).details) // removed by the person, so it stays removed
    }
}
