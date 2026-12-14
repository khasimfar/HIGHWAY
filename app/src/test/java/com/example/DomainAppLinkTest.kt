package com.example

import android.content.Intent
import android.net.Uri
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.test.core.app.ApplicationProvider
import com.example.data.DomainAppLinkRouter
import com.example.data.UserProfile
import com.example.reminders.ReminderScheduler
import com.example.ui.modules.DomainAccessScreen
import com.example.ui.theme.HighwayEyeTheme
import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class DomainAppLinkTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun `domain and highwayeye uris resolve to expected in-app routes`() {
        assertEquals("DOMAIN_APK_ACCESS", DomainAppLinkRouter.resolveRouteFromUri(Uri.parse("https://www.anamnetworks.com")))
        assertEquals("DOMAIN_APK_ACCESS", DomainAppLinkRouter.resolveRouteFromUri(Uri.parse("https://www.anamnetworks.com/apk")))
        assertEquals("SERVICE_DESK", DomainAppLinkRouter.resolveRouteFromUri(Uri.parse("https://tickets.anamnetworks.com")))
        assertEquals("SERVICE_DESK", DomainAppLinkRouter.resolveRouteFromUri(Uri.parse("https://tickets.anamnetworks.com/support")))
        assertEquals("DOMAIN_APK_ACCESS", DomainAppLinkRouter.resolveRouteFromUri(Uri.parse("https://tickets.anamnetworks.com/apk")))
        assertEquals("EMAIL_LINK_AUTH", DomainAppLinkRouter.resolveRouteFromUri(Uri.parse("https://tickets.anamnetworks.com/auth/email-link?mode=signIn&oobCode=oob-1")))
        assertEquals("BARCODE_MATERIALS", DomainAppLinkRouter.resolveRouteFromUri(Uri.parse("https://www.anamnetworks.com/barcode")))
        assertEquals("BARCODE_BILLING", DomainAppLinkRouter.resolveRouteFromUri(Uri.parse("https://anamnetworks.com/bill")))
        assertEquals("SERVICE_DESK", DomainAppLinkRouter.resolveRouteFromUri(Uri.parse("https://www.anamnetworks.com/ticket")))
        assertEquals("SERVICE_DESK", DomainAppLinkRouter.resolveRouteFromUri(Uri.parse("https://www.anamnetworks.com/support")))
        assertEquals("ATTENDANCE", DomainAppLinkRouter.resolveRouteFromUri(Uri.parse("https://www.anamnetworks.com/attendance")))
        assertEquals("MAP", DomainAppLinkRouter.resolveRouteFromUri(Uri.parse("https://www.anamnetworks.com/map")))
        assertEquals("BARCODE_BILLING", DomainAppLinkRouter.resolveRouteFromUri(Uri.parse("highwayeye://bill")))
        assertEquals("DOMAIN_APK_ACCESS", DomainAppLinkRouter.resolveRouteFromUri(Uri.parse("https://anamnetwork.online/portal")))

        assertNull(DomainAppLinkRouter.resolveRouteFromUri(Uri.parse("https://unrelated-domain.example.com/apk")))

        val notificationIntent = Intent().apply {
            putExtra(ReminderScheduler.EXTRA_REMINDER_ROUTE, "REMINDERS")
            data = Uri.parse("https://www.anamnetworks.com/apk")
        }
        assertEquals("REMINDERS", DomainAppLinkRouter.resolveRouteFromIntent(notificationIntent))
    }

    @Test
    fun `assetlinks json and web portal html bundle are valid and exportable`() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val sampleFingerprint = "AB:CD:EF:01:23:45:67:89:AB:CD:EF:01:23:45:67:89:AB:CD:EF:01:23:45:67:89:AB:CD:EF:01:23:45:67:89"
        val json = DomainAppLinkRouter.buildAssetLinksJson(context.packageName, listOf(sampleFingerprint))
        val parsed = JSONArray(json)
        assertEquals(1, parsed.length())
        val target = parsed.getJSONObject(0).getJSONObject("target")
        assertEquals("android_app", target.getString("namespace"))
        assertEquals(context.packageName, target.getString("package_name"))
        assertEquals(sampleFingerprint, target.getJSONArray("sha256_cert_fingerprints").getString(0))

        val (assetFile, htmlFile) = DomainAppLinkRouter.exportDomainWebBundleToCache(context).getOrThrow()
        assertTrue(assetFile.exists() && assetFile.readText().contains(context.packageName))
        assertTrue(htmlFile.exists() && htmlFile.readText().contains("www.anamnetworks.com"))
        assertTrue(htmlFile.readText().contains("https://tickets.anamnetworks.com"))
        assertTrue(htmlFile.readText().contains(DomainAppLinkRouter.APK_DOWNLOAD_URL))
    }

    @Test
    fun `domain access screen displays portal qr routes and triggers navigation`() {
        val admin = UserProfile(
            id = "adm1",
            userId = "adm1",
            name = "Admin User",
            role = "ADMIN",
            employeeId = "ADM-01",
            active = true
        )
        var navigatedRoute = ""

        composeRule.setContent {
            HighwayEyeTheme {
                DomainAccessScreen(
                    profile = admin,
                    onNavigateRoute = { navigatedRoute = it },
                    onFeedback = {}
                )
            }
        }

        composeRule.onNodeWithText("www.anamnetworks.com").assertIsDisplayed()
        composeRule.onNodeWithTag("qr_target_chip_tickets_public").performScrollTo().performClick()
        composeRule.onNodeWithTag("qr_target_chip_bill").performScrollTo().performClick()
        composeRule.onNodeWithTag("selected_domain_qr_url").assertIsDisplayed()
        composeRule.onNodeWithTag("share_domain_qr_png_button").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("export_domain_qr_pdf_button").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("domain_access_list").performScrollToNode(hasTestTag("copy_assetlinks_button"))
        composeRule.onNodeWithTag("copy_assetlinks_button").performScrollTo().performClick()
        composeRule.onNodeWithTag("domain_access_list").performScrollToNode(hasTestTag("test_route_barcode_materials"))
        composeRule.onNodeWithTag("test_route_barcode_materials").performScrollTo().performClick()
        assertEquals("BARCODE_MATERIALS", navigatedRoute)
    }

    @Test
    fun `raw qr payloads resolve domain routes even without https scheme and export qr png and pdf`() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()

        assertEquals("SERVICE_DESK", DomainAppLinkRouter.resolveRouteFromRawQr("tickets.anamnetworks.com"))
        assertEquals("SERVICE_DESK", DomainAppLinkRouter.resolveRouteFromRawQr("https://tickets.anamnetworks.com"))
        assertEquals("DOMAIN_APK_ACCESS", DomainAppLinkRouter.resolveRouteFromRawQr("www.anamnetworks.com"))
        assertEquals("DOMAIN_APK_ACCESS", DomainAppLinkRouter.resolveRouteFromRawQr("www.anamnetworks.com/apk"))
        assertEquals("BARCODE_MATERIALS", DomainAppLinkRouter.resolveRouteFromRawQr("www.anamnetworks.com/barcode"))
        assertEquals("BARCODE_BILLING", DomainAppLinkRouter.resolveRouteFromRawQr("https://www.anamnetworks.com/bill"))
        assertEquals("SERVICE_DESK", DomainAppLinkRouter.resolveRouteFromRawQr("www.anamnetworks.com/support"))
        assertEquals("MAP", DomainAppLinkRouter.resolveRouteFromRawQr("highwayeye://map"))
        assertNull(DomainAppLinkRouter.resolveRouteFromRawQr("HIGHWAY_EYE|STAFF|u1|EMP-1|Rohan"))
        assertNull(DomainAppLinkRouter.resolveRouteFromRawQr("8901234567890"))

        val pngFile = DomainAppLinkRouter.exportDomainQrPngToCache(
            context = context,
            url = "https://www.anamnetworks.com/barcode",
            title = "HIGHWAY EYE • BARCODE"
        ).getOrThrow()
        assertTrue(pngFile.exists() && pngFile.length() > 100L)

        val pdfFile = DomainAppLinkRouter.exportDomainQrPdfPoster(
            context = context,
            url = "https://www.anamnetworks.com/apk",
            title = "HIGHWAY EYE • APK PORTAL"
        ).getOrThrow()
        assertTrue(pdfFile.exists() && pdfFile.length() > 100L)
        val header = pdfFile.readBytes().take(5).toByteArray().toString(Charsets.UTF_8)
        assertEquals("%PDF-", header)
    }

    @Test
    fun `qr access screen shows www anamnetworks com access qr card and routes to domain portal`() {
        val staff = UserProfile(
            id = "st1",
            userId = "st1",
            name = "Field Engineer",
            role = "STAFF",
            employeeId = "EMP-07",
            active = true
        )
        var routedTo = ""

        composeRule.setContent {
            HighwayEyeTheme {
                com.example.ui.modules.QrAccessScreen(
                    profile = staff,
                    customers = emptyList(),
                    onVerifyCustomerQr = { Result.success(null) },
                    onSignOut = {},
                    onNavigateRoute = { routedTo = it }
                )
            }
        }

        composeRule.onNodeWithText("App Access QR (www.anamnetworks.com)").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("qr_screen_open_domain_button").performScrollTo().performClick()
        assertEquals("DOMAIN_APK_ACCESS", routedTo)
    }
}
