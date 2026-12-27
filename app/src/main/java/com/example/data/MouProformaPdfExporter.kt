package com.example.data

import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import androidx.core.content.FileProvider
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.random.Random

private const val MOU_PREFS_NAME = "highway_eye_mou_proforma"
private const val MOU_DRAFTS_KEY = "mou_proforma_drafts_v1"

data class MouProformaData(
    val referenceNo: String = generateMouReference(),
    val agreementDate: String = todayMouDate(),
    val effectiveDurationMonths: Int = 12,
    val jurisdiction: String = "Medak, Telangana",
    // First Party (Provider)
    val providerName: String = "HIGHWAY EYE NETWORK",
    val providerAddress: String = "Medak & Chegunta, Telangana, India",
    val providerPhone: String = "+91 7300100108",
    val providerEmail: String = "admin@anamnetworks.com",
    val providerGstin: String = "",
    // Second Party (New Customer)
    val customerName: String = "",
    val businessName: String = "",
    val customerMobile: String = "",
    val customerEmail: String = "",
    val customerAddress: String = "",
    val customerGstin: String = "",
    // Package & SLA
    val packageType: String = "Yearly AMC",
    val equipmentDetails: String = "CCTV Cameras, DVR/NVR, PoE Switch & Networking",
    val freeVisitsPerMonth: Int = 4,
    val serviceRadiusKm: Int = 10,
    val petrolExtraNote: String = "Actual petrol/conveyance charges apply beyond 10 km or after free visits.",
    val responseTimeSla: String = "Within 4–24 working hours (priority support for critical outages)",
    val scopeOfWork: String = "Preventive maintenance, camera cleaning & angle alignment, DVR/NVR recording health check, hard disk verification, cable/connector inspection, and Wi-Fi/network troubleshooting.",
    // Commercials
    val baseAmount: Double = 12000.0,
    val gstPercent: Double = 18.0,
    val advancePaid: Double = 0.0,
    val paymentTerms: String = "100% advance or 50% on signing and 50% upon handover/commissioning.",
    val customClauses: String = "",
    // Signatories
    val providerSignatory: String = "Authorized Signatory",
    val customerSignatory: String = ""
) {
    val gstAmount: Double get() = (baseAmount * gstPercent.coerceAtLeast(0.0)) / 100.0
    val grandTotal: Double get() = baseAmount + gstAmount
    val balanceDue: Double get() = (grandTotal - advancePaid).coerceAtLeast(0.0)
}

fun todayMouDate(): String = SimpleDateFormat("dd MMM yyyy", Locale.US).apply {
    timeZone = TimeZone.getTimeZone("Asia/Kolkata")
}.format(Date())

fun generateMouReference(): String {
    val year = SimpleDateFormat("yyyy", Locale.US).apply {
        timeZone = TimeZone.getTimeZone("Asia/Kolkata")
    }.format(Date())
    val code = Random.nextInt(1000, 9999)
    return "MOU-$year-$code"
}

object MouProformaStorage {
    fun loadDrafts(context: Context): List<MouProformaData> {
        val raw = context.getSharedPreferences(MOU_PREFS_NAME, Context.MODE_PRIVATE)
            .getString(MOU_DRAFTS_KEY, null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    add(
                        MouProformaData(
                            referenceNo = o.optString("referenceNo", generateMouReference()),
                            agreementDate = o.optString("agreementDate", todayMouDate()),
                            effectiveDurationMonths = o.optInt("effectiveDurationMonths", 12),
                            jurisdiction = o.optString("jurisdiction", "Medak, Telangana"),
                            providerName = o.optString("providerName", "HIGHWAY EYE NETWORK"),
                            providerAddress = o.optString("providerAddress", "Medak & Chegunta, Telangana, India"),
                            providerPhone = o.optString("providerPhone", "+91 7300100108"),
                            providerEmail = o.optString("providerEmail", "admin@anamnetworks.com"),
                            providerGstin = o.optString("providerGstin", ""),
                            customerName = o.optString("customerName", ""),
                            businessName = o.optString("businessName", ""),
                            customerMobile = o.optString("customerMobile", ""),
                            customerEmail = o.optString("customerEmail", ""),
                            customerAddress = o.optString("customerAddress", ""),
                            customerGstin = o.optString("customerGstin", ""),
                            packageType = o.optString("packageType", "Yearly AMC"),
                            equipmentDetails = o.optString("equipmentDetails", ""),
                            freeVisitsPerMonth = o.optInt("freeVisitsPerMonth", 4),
                            serviceRadiusKm = o.optInt("serviceRadiusKm", 10),
                            petrolExtraNote = o.optString("petrolExtraNote", ""),
                            responseTimeSla = o.optString("responseTimeSla", ""),
                            scopeOfWork = o.optString("scopeOfWork", ""),
                            baseAmount = o.optDouble("baseAmount", 0.0),
                            gstPercent = o.optDouble("gstPercent", 18.0),
                            advancePaid = o.optDouble("advancePaid", 0.0),
                            paymentTerms = o.optString("paymentTerms", ""),
                            customClauses = o.optString("customClauses", ""),
                            providerSignatory = o.optString("providerSignatory", "Authorized Signatory"),
                            customerSignatory = o.optString("customerSignatory", "")
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    fun saveDraft(context: Context, draft: MouProformaData): List<MouProformaData> {
        val current = loadDrafts(context).filterNot { it.referenceNo == draft.referenceNo }.toMutableList()
        current.add(0, draft)
        val trimmed = current.take(25)
        val arr = JSONArray()
        trimmed.forEach { d ->
            arr.put(
                JSONObject().apply {
                    put("referenceNo", d.referenceNo)
                    put("agreementDate", d.agreementDate)
                    put("effectiveDurationMonths", d.effectiveDurationMonths)
                    put("jurisdiction", d.jurisdiction)
                    put("providerName", d.providerName)
                    put("providerAddress", d.providerAddress)
                    put("providerPhone", d.providerPhone)
                    put("providerEmail", d.providerEmail)
                    put("providerGstin", d.providerGstin)
                    put("customerName", d.customerName)
                    put("businessName", d.businessName)
                    put("customerMobile", d.customerMobile)
                    put("customerEmail", d.customerEmail)
                    put("customerAddress", d.customerAddress)
                    put("customerGstin", d.customerGstin)
                    put("packageType", d.packageType)
                    put("equipmentDetails", d.equipmentDetails)
                    put("freeVisitsPerMonth", d.freeVisitsPerMonth)
                    put("serviceRadiusKm", d.serviceRadiusKm)
                    put("petrolExtraNote", d.petrolExtraNote)
                    put("responseTimeSla", d.responseTimeSla)
                    put("scopeOfWork", d.scopeOfWork)
                    put("baseAmount", d.baseAmount)
                    put("gstPercent", d.gstPercent)
                    put("advancePaid", d.advancePaid)
                    put("paymentTerms", d.paymentTerms)
                    put("customClauses", d.customClauses)
                    put("providerSignatory", d.providerSignatory)
                    put("customerSignatory", d.customerSignatory)
                }
            )
        }
        context.getSharedPreferences(MOU_PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(MOU_DRAFTS_KEY, arr.toString())
            .apply()
        return trimmed
    }

    fun deleteDraft(context: Context, referenceNo: String): List<MouProformaData> {
        val next = loadDrafts(context).filterNot { it.referenceNo == referenceNo }
        val arr = JSONArray()
        next.forEach { d ->
            arr.put(
                JSONObject().apply {
                    put("referenceNo", d.referenceNo)
                    put("agreementDate", d.agreementDate)
                    put("effectiveDurationMonths", d.effectiveDurationMonths)
                    put("jurisdiction", d.jurisdiction)
                    put("providerName", d.providerName)
                    put("providerAddress", d.providerAddress)
                    put("providerPhone", d.providerPhone)
                    put("providerEmail", d.providerEmail)
                    put("providerGstin", d.providerGstin)
                    put("customerName", d.customerName)
                    put("businessName", d.businessName)
                    put("customerMobile", d.customerMobile)
                    put("customerEmail", d.customerEmail)
                    put("customerAddress", d.customerAddress)
                    put("customerGstin", d.customerGstin)
                    put("packageType", d.packageType)
                    put("equipmentDetails", d.equipmentDetails)
                    put("freeVisitsPerMonth", d.freeVisitsPerMonth)
                    put("serviceRadiusKm", d.serviceRadiusKm)
                    put("petrolExtraNote", d.petrolExtraNote)
                    put("responseTimeSla", d.responseTimeSla)
                    put("scopeOfWork", d.scopeOfWork)
                    put("baseAmount", d.baseAmount)
                    put("gstPercent", d.gstPercent)
                    put("advancePaid", d.advancePaid)
                    put("paymentTerms", d.paymentTerms)
                    put("customClauses", d.customClauses)
                    put("providerSignatory", d.providerSignatory)
                    put("customerSignatory", d.customerSignatory)
                }
            )
        }
        context.getSharedPreferences(MOU_PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(MOU_DRAFTS_KEY, arr.toString())
            .apply()
        return next
    }
}

object MouProformaPdfExporter {
    private const val PAGE_WIDTH = 595 // A4 pt
    private const val PAGE_HEIGHT = 842
    private const val MARGIN_X = 36f
    private const val CONTENT_WIDTH = PAGE_WIDTH - (MARGIN_X * 2)
    private const val BOTTOM_LIMIT = 795f

    private fun fmtMoney(amount: Double): String = "Rs. ${"%,.2f".format(Locale.US, amount)}"

    private fun safeFilePart(raw: String): String =
        raw.trim().replace(Regex("[^A-Za-z0-9_-]+"), "_").trim('_').take(36).ifBlank { "Customer" }

    fun generateMouPdfFile(context: Context, data: MouProformaData): Result<File> = runCatching {
        val dir = File(context.cacheDir, "mou_agreements").apply { mkdirs() }
        val fileName = "${safeFilePart(data.referenceNo)}_${safeFilePart(data.customerName)}.pdf"
        val outFile = File(dir, fileName)

        val pdf = PdfDocument()
        try {
            val navyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(15, 41, 88) }
            val saffronPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(255, 130, 0) }
            val greenPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(19, 136, 8) }
            val lightBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(241, 245, 249) }
            val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.rgb(203, 213, 225)
                style = Paint.Style.STROKE
                strokeWidth = 0.8f
            }

            val titlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.WHITE
                textSize = 16f
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            }
            val subWhitePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.rgb(226, 232, 240)
                textSize = 9.5f
            }
            val sectionPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.rgb(15, 41, 88)
                textSize = 10.5f
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            }
            val labelPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.rgb(71, 85, 105)
                textSize = 8.8f
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            }
            val bodyPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.rgb(30, 41, 59)
                textSize = 9f
            }
            val boldBodyPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.rgb(15, 23, 42)
                textSize = 9.5f
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            }
            val footerPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.rgb(100, 116, 139)
                textSize = 8f
            }

            var pageNum = 1
            var page = pdf.startPage(PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, pageNum).create())
            var canvas: Canvas = page.canvas
            var y = 0f

            fun drawFooter() {
                canvas.drawLine(MARGIN_X, PAGE_HEIGHT - 34f, PAGE_WIDTH - MARGIN_X, PAGE_HEIGHT - 34f, borderPaint)
                canvas.drawText(
                    "${data.providerName} • Ref: ${data.referenceNo} • Generated via Support Portal",
                    MARGIN_X,
                    PAGE_HEIGHT - 20f,
                    footerPaint
                )
                val pgText = "Page $pageNum"
                val w = footerPaint.measureText(pgText)
                canvas.drawText(pgText, PAGE_WIDTH - MARGIN_X - w, PAGE_HEIGHT - 20f, footerPaint)
            }

            fun newPage() {
                drawFooter()
                pdf.finishPage(page)
                pageNum += 1
                page = pdf.startPage(PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, pageNum).create())
                canvas = page.canvas
                // Mini header bar
                canvas.drawRect(0f, 0f, PAGE_WIDTH.toFloat(), 36f, navyPaint)
                canvas.drawRect(0f, 36f, PAGE_WIDTH.toFloat(), 39f, saffronPaint)
                canvas.drawText("MEMORANDUM OF UNDERSTANDING (PROFORMA) — ${data.referenceNo}", MARGIN_X, 23f, subWhitePaint)
                y = 56f
            }

            fun measureWrapped(text: String, paint: TextPaint, width: Float): StaticLayout {
                val w = width.toInt().coerceAtLeast(40)
                return StaticLayout.Builder.obtain(text, 0, text.length, paint, w)
                    .setAlignment(Layout.Alignment.ALIGN_NORMAL)
                    .setLineSpacing(2f, 1.15f)
                    .setIncludePad(false)
                    .build()
            }

            fun ensureSpace(neededHeight: Float) {
                if (y + neededHeight > BOTTOM_LIMIT) {
                    newPage()
                }
            }

            fun drawSectionHeader(title: String) {
                ensureSpace(34f)
                canvas.drawRoundRect(RectF(MARGIN_X, y, PAGE_WIDTH - MARGIN_X, y + 22f), 4f, 4f, lightBgPaint)
                canvas.drawRect(MARGIN_X, y, MARGIN_X + 3.5f, y + 22f, navyPaint)
                canvas.drawText(title, MARGIN_X + 10f, y + 14.5f, sectionPaint)
                y += 30f
            }

            fun drawWrappedParagraph(text: String, paint: TextPaint = bodyPaint, indent: Float = 0f, gapAfter: Float = 6f) {
                val layout = measureWrapped(text, paint, CONTENT_WIDTH - indent)
                ensureSpace(layout.height + gapAfter)
                canvas.save()
                canvas.translate(MARGIN_X + indent, y)
                layout.draw(canvas)
                canvas.restore()
                y += layout.height + gapAfter
            }

            // ---- PAGE 1 HERO HEADER ----
            canvas.drawRect(0f, 0f, PAGE_WIDTH.toFloat(), 88f, navyPaint)
            canvas.drawRect(0f, 88f, PAGE_WIDTH * 0.33f, 92f, saffronPaint)
            canvas.drawRect(PAGE_WIDTH * 0.33f, 88f, PAGE_WIDTH * 0.66f, 92f, Paint().apply { color = Color.WHITE })
            canvas.drawRect(PAGE_WIDTH * 0.66f, 88f, PAGE_WIDTH.toFloat(), 92f, greenPaint)

            canvas.drawText("MEMORANDUM OF UNDERSTANDING (MOU)", MARGIN_X, 34f, titlePaint)
            canvas.drawText(
                "SERVICE AGREEMENT PROFORMA  •  ${data.packageType.uppercase(Locale.US)}",
                MARGIN_X,
                53f,
                subWhitePaint
            )
            canvas.drawText(
                "${data.providerName}  |  ${data.providerPhone}  |  ${data.providerEmail}",
                MARGIN_X,
                70f,
                subWhitePaint
            )
            y = 108f

            // Reference & Date Meta Strip
            canvas.drawRoundRect(RectF(MARGIN_X, y, PAGE_WIDTH - MARGIN_X, y + 34f), 5f, 5f, lightBgPaint)
            canvas.drawRoundRect(RectF(MARGIN_X, y, PAGE_WIDTH - MARGIN_X, y + 34f), 5f, 5f, borderPaint)
            val colW = CONTENT_WIDTH / 3f
            canvas.drawText("REFERENCE NO.", MARGIN_X + 10f, y + 12f, labelPaint)
            canvas.drawText(data.referenceNo, MARGIN_X + 10f, y + 25f, boldBodyPaint)
            canvas.drawText("AGREEMENT DATE", MARGIN_X + colW + 10f, y + 12f, labelPaint)
            canvas.drawText(data.agreementDate, MARGIN_X + colW + 10f, y + 25f, boldBodyPaint)
            canvas.drawText("VALIDITY / TERM", MARGIN_X + colW * 2f + 10f, y + 12f, labelPaint)
            canvas.drawText("${data.effectiveDurationMonths} Month(s)", MARGIN_X + colW * 2f + 10f, y + 25f, boldBodyPaint)
            y += 46f

            // Intro statement
            drawWrappedParagraph(
                "This Memorandum of Understanding (MOU) Proforma is executed on ${data.agreementDate} at ${data.jurisdiction} " +
                    "between the First Party (Service Provider) and the Second Party (Client/Customer) listed below for CCTV, " +
                    "Networking, and/or Annual Maintenance Contract (AMC) services."
            )

            // ---- PARTIES SIDE-BY-SIDE ----
            drawSectionHeader("1. PARTIES TO THE AGREEMENT")
            val halfW = (CONTENT_WIDTH - 12f) / 2f
            val leftLines = buildString {
                append(data.providerName.ifBlank { "HIGHWAY EYE NETWORK" })
                append("\n").append(data.providerAddress)
                append("\nPhone: ").append(data.providerPhone)
                if (data.providerEmail.isNotBlank()) append("\nEmail: ").append(data.providerEmail)
                if (data.providerGstin.isNotBlank()) append("\nGSTIN: ").append(data.providerGstin)
            }
            val rightLines = buildString {
                append(data.businessName.ifBlank { data.customerName.ifBlank { "New Customer" } })
                if (data.businessName.isNotBlank() && data.customerName.isNotBlank()) {
                    append("\nAttn: ").append(data.customerName)
                }
                append("\n").append(data.customerAddress.ifBlank { "Site address to be confirmed" })
                append("\nPhone: ").append(data.customerMobile.ifBlank { "—" })
                if (data.customerEmail.isNotBlank()) append("\nEmail: ").append(data.customerEmail)
                if (data.customerGstin.isNotBlank()) append("\nGSTIN: ").append(data.customerGstin)
            }
            val leftLayout = measureWrapped(leftLines, bodyPaint, halfW - 16f)
            val rightLayout = measureWrapped(rightLines, bodyPaint, halfW - 16f)
            val boxH = maxOf(leftLayout.height, rightLayout.height) + 34f
            ensureSpace(boxH + 10f)

            val leftRect = RectF(MARGIN_X, y, MARGIN_X + halfW, y + boxH)
            val rightRect = RectF(MARGIN_X + halfW + 12f, y, PAGE_WIDTH - MARGIN_X, y + boxH)
            canvas.drawRoundRect(leftRect, 5f, 5f, borderPaint)
            canvas.drawRoundRect(rightRect, 5f, 5f, borderPaint)
            canvas.drawText("FIRST PARTY (SERVICE PROVIDER)", leftRect.left + 8f, y + 14f, labelPaint)
            canvas.drawText("SECOND PARTY (CLIENT / CUSTOMER)", rightRect.left + 8f, y + 14f, labelPaint)

            canvas.save()
            canvas.translate(leftRect.left + 8f, y + 23f)
            leftLayout.draw(canvas)
            canvas.restore()

            canvas.save()
            canvas.translate(rightRect.left + 8f, y + 23f)
            rightLayout.draw(canvas)
            canvas.restore()
            y += boxH + 14f

            // ---- PACKAGE & SCOPE ----
            drawSectionHeader("2. SERVICE PACKAGE, EQUIPMENT & SLA")
            val pkgLines = listOf(
                "Package Type: ${data.packageType}",
                "Equipment / Assets Covered: ${data.equipmentDetails.ifBlank { "As per site survey" }}",
                "Included Visits: ${data.freeVisitsPerMonth} free maintenance visit(s) per month",
                "Service Radius: ${data.serviceRadiusKm} km (Medak & Chegunta service hubs)",
                "Extra Conveyance Policy: ${data.petrolExtraNote.ifBlank { "Standard fuel charges apply outside free limits." }}",
                "Target Response SLA: ${data.responseTimeSla.ifBlank { "Standard business hours support" }}"
            )
            pkgLines.forEach { drawWrappedParagraph("• $it", bodyPaint, indent = 6f, gapAfter = 3f) }
            SpacerOffset@ run { y += 4f }
            drawWrappedParagraph("Scope of Work:", labelPaint, indent = 6f, gapAfter = 2f)
            drawWrappedParagraph(data.scopeOfWork.ifBlank { "Preventive & breakdown maintenance as mutually agreed." }, bodyPaint, indent = 6f, gapAfter = 10f)

            // ---- COMMERCIAL PROFORMA TABLE ----
            drawSectionHeader("3. COMMERCIAL PROFORMA & PAYMENT SCHEDULE")
            val rowH = 22f
            ensureSpace(rowH * 5 + 24f)
            fun drawMoneyRow(label: String, value: String, highlight: Boolean = false) {
                val rect = RectF(MARGIN_X, y, PAGE_WIDTH - MARGIN_X, y + rowH)
                if (highlight) canvas.drawRect(rect, lightBgPaint)
                canvas.drawRect(rect, borderPaint)
                val p = if (highlight) boldBodyPaint else bodyPaint
                canvas.drawText(label, rect.left + 10f, y + 14.5f, p)
                val vw = p.measureText(value)
                canvas.drawText(value, rect.right - 10f - vw, y + 14.5f, p)
                y += rowH
            }
            drawMoneyRow("Base Agreement / AMC / Installation Value (${data.effectiveDurationMonths} mo)", fmtMoney(data.baseAmount))
            drawMoneyRow("GST (${"%.1f".format(Locale.US, data.gstPercent)}%)", fmtMoney(data.gstAmount))
            drawMoneyRow("Grand Total Payable (Incl. GST)", fmtMoney(data.grandTotal), highlight = true)
            if (data.advancePaid > 0.0) {
                drawMoneyRow("Advance Received", fmtMoney(data.advancePaid))
                drawMoneyRow("Balance Due", fmtMoney(data.balanceDue), highlight = true)
            }
            y += 6f
            drawWrappedParagraph("Payment Terms: ${data.paymentTerms}", bodyPaint, indent = 6f, gapAfter = 10f)

            // ---- STANDARD MOU TERMS ----
            drawSectionHeader("4. STANDARD TERMS & CONDITIONS")
            val clauses = mutableListOf(
                "1. Ticket & Mandatory Verification: All AMC service tickets must be raised via the official Customer/AMC Support Portal with live GPS location and at least one (1) clear site/issue photo for technician dispatch and audit tracking.",
                "2. Technician Arrival Notification: Once assigned, the client will receive real-time arrival notification when the technician reaches the site. Site access and power supply must be arranged by the client.",
                "3. Hardware & Spare Parts Exclusions: AMC covers labor and preventive service only. Physical damage, lightning/voltage surges, water ingress, rodent damage, theft, HDD/SMPS/camera replacements, and additional cabling are chargeable separately on approval.",
                "4. Confidentiality & Data Safety: Both parties agree to keep CCTV footage, network credentials, IPs, and business records strictly confidential. Client remains responsible for backup of critical recordings.",
                "5. Term, Renewal & Termination: This MOU remains valid for ${data.effectiveDurationMonths} month(s) from ${data.agreementDate}. Either party may terminate with 30 days written notice; fees already paid for active service periods are non-refundable.",
                "6. Force Majeure & Jurisdiction: Service timelines exclude delays caused by natural calamities, power/ISP outages, or public disruptions. All disputes are subject to the exclusive jurisdiction of courts in ${data.jurisdiction}."
            )
            if (data.customClauses.isNotBlank()) {
                clauses.add("7. Additional / Custom Terms: ${data.customClauses.trim()}")
            }
            clauses.forEach { drawWrappedParagraph(it, bodyPaint, indent = 4f, gapAfter = 5f) }

            // ---- SIGNATURES ----
            ensureSpace(105f)
            y += 10f
            drawSectionHeader("5. ACCEPTANCE & AUTHORIZED SIGNATURES")
            val sigH = 68f
            val sigLeft = RectF(MARGIN_X, y, MARGIN_X + halfW, y + sigH)
            val sigRight = RectF(MARGIN_X + halfW + 12f, y, PAGE_WIDTH - MARGIN_X, y + sigH)
            canvas.drawRoundRect(sigLeft, 5f, 5f, borderPaint)
            canvas.drawRoundRect(sigRight, 5f, 5f, borderPaint)
            canvas.drawText("For ${data.providerName}", sigLeft.left + 8f, y + 14f, labelPaint)
            canvas.drawText("For ${data.businessName.ifBlank { data.customerName.ifBlank { "Client / Customer" } }}", sigRight.left + 8f, y + 14f, labelPaint)
            canvas.drawLine(sigLeft.left + 10f, y + 46f, sigLeft.right - 10f, y + 46f, borderPaint)
            canvas.drawLine(sigRight.left + 10f, y + 46f, sigRight.right - 10f, y + 46f, borderPaint)
            canvas.drawText("${data.providerSignatory.ifBlank { "Authorized Signatory" }}  •  Date: _________", sigLeft.left + 10f, y + 58f, footerPaint)
            canvas.drawText("${data.customerSignatory.ifBlank { data.customerName.ifBlank { "Client Signatory" } }}  •  Seal & Date", sigRight.left + 10f, y + 58f, footerPaint)

            drawFooter()
            pdf.finishPage(page)

            FileOutputStream(outFile).use { fos -> pdf.writeTo(fos) }
            outFile
        } finally {
            pdf.close()
        }
    }

    fun openMouPdf(context: Context, data: MouProformaData): Result<File> {
        val file = generateMouPdfFile(context, data).getOrElse { return Result.failure(it) }
        return runCatching {
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/pdf")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(Intent.createChooser(intent, "Open MOU Proforma PDF"))
            file
        }
    }

    fun shareMouPdf(context: Context, data: MouProformaData, targetPackage: String? = null): Result<File> {
        val file = generateMouPdfFile(context, data).getOrElse { return Result.failure(it) }
        return runCatching {
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
            val subject = "MOU Agreement Proforma ${data.referenceNo} - ${data.customerName.ifBlank { data.businessName }}"
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = "application/pdf"
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(Intent.EXTRA_SUBJECT, subject)
                putExtra(Intent.EXTRA_TEXT, "$subject\nTotal Value: ${fmtMoney(data.grandTotal)} (${data.effectiveDurationMonths} Months)")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                if (!targetPackage.isNullOrBlank()) setPackage(targetPackage)
            }
            val chooser = if (targetPackage.isNullOrBlank()) {
                Intent.createChooser(intent, "Share MOU Proforma PDF")
            } else {
                intent
            }
            chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(chooser)
            file
        }
    }
}
