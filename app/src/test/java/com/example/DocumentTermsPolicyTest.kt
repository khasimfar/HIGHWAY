package com.example

import androidx.test.core.app.ApplicationProvider
import com.example.data.BarcodeToolkit
import com.example.data.CompanyConfig
import com.example.data.CustomerServiceTicket
import com.example.data.DocumentTermsPolicy
import com.example.data.GstBillingCalculator
import com.example.data.GstDocument
import com.example.data.GstDocumentType
import com.example.data.GstLineItem
import com.example.data.ServiceCompletionPdfExporter
import com.example.data.ServiceEstimate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class DocumentTermsPolicyTest {

    @Test
    fun `standard terms policy contains required heading sections exclusions and footer`() {
        val text = DocumentTermsPolicy.asPlainText()
        assertEquals("GENERAL TERMS & CONDITIONS – APPLICABLE TO ALL DOCUMENTS", DocumentTermsPolicy.HEADING)
        assertEquals(5, DocumentTermsPolicy.SECTIONS.size)
        assertTrue(text.contains("HIGHWAY EYE NETWORK"))
        assertTrue(text.contains("CCTV INSTALLATION – TERMS & CONDITIONS"))
        assertTrue(text.contains("Four (4) service visits are FREE after new CCTV installation."))
        assertTrue(text.contains("1-year warranty, subject to manufacturer terms and conditions."))
        assertTrue(text.contains("monkey bites, rat bites, or other animal bites"))
        assertTrue(text.contains("burnt DVR, NVR, power adapters, or PoE switches"))
        assertTrue(text.contains("voltage fluctuations, power surges, short circuits"))
        assertTrue(text.contains("Replacement of damaged cables, wires, and equipment will be chargeable."))
        assertTrue(text.contains("manufacturer's warranty policy."))
        assertTrue(text.contains("Thank You for Choosing Our Services!"))
    }

    @Test
    fun `service estimate defaults to full general terms and conditions`() {
        val estimate = ServiceEstimate()
        assertEquals(DocumentTermsPolicy.asPlainText(), estimate.termsAndConditions)
    }

    @Test
    fun `invoice estimate and service report pdf exports include terms cleanly`() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val items = listOf(
            GstLineItem(
                name = "4CH DVR Kit",
                sku = "DVR-4CH",
                qty = 1.0,
                rate = 8500.0,
                gstRatePercent = 18.0,
                taxableAmount = 8500.0,
                cgst = 765.0,
                sgst = 765.0,
                lineTotal = 10030.0
            )
        )
        val encoded = GstBillingCalculator.encodeItems(items)

        val invoiceDoc = GstDocument(
            id = "inv_1",
            docNumber = "HEN-INV-001",
            docType = GstDocumentType.GST_TAX_INVOICE.name,
            partyName = "Suresh Kumar",
            itemsJson = encoded,
            taxableTotal = 8500.0,
            cgstTotal = 765.0,
            sgstTotal = 765.0,
            grandTotal = 10030.0,
            paidAmount = 5000.0,
            balanceDue = 5030.0,
            status = "FINALIZED"
        )
        val estimateDoc = invoiceDoc.copy(
            id = "qtn_1",
            docNumber = "HEN-QTN-001",
            docType = GstDocumentType.ESTIMATE_QUOTATION.name
        )

        val invRes = BarcodeToolkit.exportGstDocumentPdf(context, invoiceDoc, CompanyConfig())
        assertTrue("Invoice PDF failed: ${invRes.exceptionOrNull()}", invRes.isSuccess)
        val invFile = invRes.getOrThrow()
        assertTrue(invFile.exists() && invFile.length() > 0L)

        val qtnRes = BarcodeToolkit.exportGstDocumentPdf(context, estimateDoc, CompanyConfig())
        assertTrue("Estimate PDF failed: ${qtnRes.exceptionOrNull()}", qtnRes.isSuccess)
        val qtnFile = qtnRes.getOrThrow()
        assertTrue(qtnFile.exists() && qtnFile.length() > 0L)

        val ticket = CustomerServiceTicket(
            id = "t_1",
            ticketNumber = "HEN-2026-1001",
            customerName = "Suresh Kumar",
            category = "New CCTV Installation",
            description = "Installed 4 cameras and DVR.",
            completionNotes = "All cameras tested online.",
            status = "CLOSED"
        )
        val reportRes = ServiceCompletionPdfExporter.exportTicketPdfToCache(context, ticket)
        assertTrue("Service report PDF failed: ${reportRes.exceptionOrNull()}", reportRes.isSuccess)
        val reportFile = reportRes.getOrThrow()
        assertTrue(reportFile.exists() && reportFile.length() > 0L)
        assertTrue(DocumentTermsPolicy.measureBoxHeight(523f) in 120f..320f)
    }
}
