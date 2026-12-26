package com.example.data

import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

data class NewInstallationWarrantyStatus(
    val isNewInstallationCustomer: Boolean = false,
    val installationDateMs: Long = 0L,
    val installationDateIso: String = "",
    val expiryDateIso: String = "",
    val usedFreeServices: Int = 0,
    val freeServicesRemaining: Int = 0,
    val isWithinOneYear: Boolean = false,
    val isEligibleForFreeService: Boolean = false,
    val serviceNumberIfApplied: Int = 0,
    val statusNote: String = ""
)

data class ServiceChargeEstimate(
    val category: String,
    val isCctvService: Boolean,
    val isNewCctvInstallation: Boolean = false,
    val isSiteVisitOrMaintenance: Boolean = false,
    val isChargeableVisit: Boolean = isCctvService || isSiteVisitOrMaintenance,
    val isInternetService: Boolean,
    val baseVisitingChargeInr: Int,
    val hasGps: Boolean,
    val distanceFromMedakKm: Double,
    val distanceFromCheguntaKm: Double = 0.0,
    val nearestHubName: String = "Medak",
    val nearestHubDistanceKm: Double = distanceFromMedakKm,
    val withinFreeRadius: Boolean,
    val extraDistanceKm: Double,
    val petrolChargeApplicable: Boolean,
    val freeServiceApplied: Boolean = false,
    val freeServiceNumber: Int = 0,
    val freeServicesRemainingAfter: Int = 0,
    val installationDateIso: String = "",
    val warrantyStatusNote: String = "",
    val serviceAreaLabel: String,
    val chargeLabel: String,
    val summaryText: String,
    val conditionsTitle: String = "",
    val conditions: List<String> = emptyList()
)

object ServiceChargePolicy {
    // Medak Town, Telangana hub coordinates
    const val MEDAK_HUB_LAT: Double = 18.0453
    const val MEDAK_HUB_LNG: Double = 78.2608
    // Chegunta, Medak district, Telangana hub coordinates
    const val CHEGUNTA_HUB_LAT: Double = 17.9713
    const val CHEGUNTA_HUB_LNG: Double = 78.4618
    const val SERVICE_RANGE_RADIUS_KM: Double = 10.0
    const val MEDAK_FREE_RADIUS_KM: Double = SERVICE_RANGE_RADIUS_KM
    const val CHEGUNTA_FREE_RADIUS_KM: Double = SERVICE_RANGE_RADIUS_KM
    const val CCTV_MIN_VISITING_CHARGE_INR: Int = 300
    const val INTERNET_VISITING_CHARGE_INR: Int = 0

    // New Installation free-service plan: 5 free services in 1 year (365 days), fuel charges applicable
    const val NEW_INSTALL_FREE_SERVICES_LIMIT: Int = 5
    const val NEW_INSTALL_WARRANTY_DAYS: Int = 365
    private const val ONE_DAY_MS: Long = 86_400_000L
    private const val EARTH_RADIUS_KM = 6371.0

    private val IST_ZONE: TimeZone = TimeZone.getTimeZone("Asia/Kolkata")

    private fun isoDateFormat(): SimpleDateFormat =
        SimpleDateFormat("yyyy-MM-dd", Locale.US).apply { timeZone = IST_ZONE }

    private fun displayDateFormat(): SimpleDateFormat =
        SimpleDateFormat("dd MMM yyyy", Locale.US).apply { timeZone = IST_ZONE }

    fun isNewInstallationCategory(category: String?): Boolean {
        val clean = category?.trim()?.lowercase(Locale.US).orEmpty()
        return clean.contains("new cctv installation") ||
            clean.contains("cctv installation") ||
            clean.contains("new internet connection") ||
            clean.contains("new installation")
    }

    fun isNewCctvInstallationCategory(category: String?): Boolean {
        val clean = category?.trim()?.lowercase(Locale.US).orEmpty()
        return isNewInstallationCategory(clean) &&
            (clean.contains("cctv") || clean.contains("camera"))
    }

    fun isCctvCategory(category: String?): Boolean {
        if (isNewCctvInstallationCategory(category)) return false
        val clean = category?.trim()?.lowercase(Locale.US).orEmpty()
        return clean.contains("cctv") ||
            clean.contains("camera") ||
            clean.contains("dvr") ||
            clean.contains("nvr")
    }

    fun isSiteVisitOrMaintenanceCategory(category: String?): Boolean {
        if (isNewCctvInstallationCategory(category)) return false
        val clean = category?.trim()?.lowercase(Locale.US).orEmpty()
        return clean.contains("site visit") ||
            clean.contains("maintenance") ||
            clean.contains("inspection") ||
            clean.contains("survey") ||
            clean.contains("servicing") ||
            clean.contains("service visit")
    }

    fun isChargeableVisitCategory(category: String?): Boolean =
        isCctvCategory(category) || isSiteVisitOrMaintenanceCategory(category)

    fun isInternetCategory(category: String?): Boolean {
        if (isCctvCategory(category) || isSiteVisitOrMaintenanceCategory(category)) return false
        val clean = category?.trim()?.lowercase(Locale.US).orEmpty()
        return clean.contains("internet") ||
            clean.contains("fiber") ||
            clean.contains("wifi") ||
            clean.contains("wi-fi") ||
            clean.contains("router") ||
            clean.contains("broadband") ||
            clean.contains("network")
    }

    fun buildConditionsForEstimate(
        isCctv: Boolean,
        isSiteVisitOrMaintenance: Boolean,
        freeServiceApplied: Boolean,
        freeServiceNumber: Int
    ): List<String> {
        val list = mutableListOf<String>()
        if (freeServiceApplied) {
            list.add(
                "Free Service #$freeServiceNumber/$NEW_INSTALL_FREE_SERVICES_LIMIT applied under 1-year New Installation plan — ₹0 visit fee, fuel charges applicable."
            )
        }
        if (isCctv || isSiteVisitOrMaintenance) {
            list.add(
                "Minimum ₹$CCTV_MIN_VISITING_CHARGE_INR visiting charge applies for Site Visit, Maintenance & Cameras/CCTV services."
            )
        }
        list.add("Internet complaints & broadband issues: ₹0 visiting charge.")
        list.add("New Installation customers: $NEW_INSTALL_FREE_SERVICES_LIMIT free services in 1 year (fuel charges applicable).")
        list.add("Service range: ${SERVICE_RANGE_RADIUS_KM.toInt()} km from Medak and ${SERVICE_RANGE_RADIUS_KM.toInt()} km from Chegunta. Beyond ${SERVICE_RANGE_RADIUS_KM.toInt()} km, petrol/fuel charges apply.")
        if (isCctv || isSiteVisitOrMaintenance) {
            list.add("Spare parts, hardware, cabling & extra repair work are billed separately after inspection.")
        }
        return list
    }

    fun parseIsoDateToMillis(isoDate: String?): Long? {
        val clean = isoDate?.trim().orEmpty()
        if (clean.isEmpty()) return null
        return runCatching {
            isoDateFormat().apply { isLenient = false }.parse(clean)?.time
        }.getOrNull() ?: TicketScheduling.parseIsoUtcToMillis(clean)
    }

    fun formatDateIso(epochMs: Long): String {
        if (epochMs <= 0L) return ""
        return isoDateFormat().format(Date(epochMs))
    }

    fun formatDisplayDate(epochMs: Long): String {
        if (epochMs <= 0L) return ""
        return displayDateFormat().format(Date(epochMs))
    }

    fun calculateHaversineKm(
        lat1: Double,
        lng1: Double,
        lat2: Double,
        lng2: Double
    ): Double {
        val dLat = Math.toRadians(lat2 - lat1)
        val dLng = Math.toRadians(lng2 - lng1)
        val a = sin(dLat / 2.0).pow(2) +
            cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) * sin(dLng / 2.0).pow(2)
        val c = 2.0 * asin(sqrt(a.coerceIn(0.0, 1.0)))
        return roundOneDecimal(EARTH_RADIUS_KM * c)
    }

    private fun roundOneDecimal(value: Double): Double =
        (value * 10.0).roundToInt() / 10.0

    /**
     * Checks a customer's New Installation 1-year / 5-free-service warranty status
     * based on an explicit installation date or their earliest installation ticket.
     */
    fun evaluateNewInstallationWarranty(
        existingTickets: List<CustomerServiceTicket>,
        customerUid: String = "",
        customerId: String = "",
        customerMobile: String = "",
        explicitInstallationDateMs: Long? = null,
        nowMs: Long = System.currentTimeMillis(),
        excludeTicketId: String = ""
    ): NewInstallationWarrantyStatus {
        val normUid = customerUid.trim()
        val normId = customerId.trim()
        val normMobile = customerMobile.filter { it.isDigit() }.takeLast(10)

        val customerTickets = existingTickets.filter { t ->
            if (excludeTicketId.isNotBlank() && t.id == excludeTicketId) return@filter false
            val matchesUid = normUid.isNotBlank() && t.customerUid.trim() == normUid
            val matchesId = normId.isNotBlank() && t.customerId.trim().equals(normId, ignoreCase = true)
            val ticketMob = t.customerMobile.filter { it.isDigit() }.takeLast(10)
            val matchesMob = normMobile.length >= 10 && ticketMob == normMobile
            matchesUid || matchesId || matchesMob
        }

        val earliestInstallMs = explicitInstallationDateMs?.takeIf { it > 0L }
            ?: customerTickets.mapNotNull { t ->
                parseIsoDateToMillis(t.installationDateIso)
                    ?: if (isNewInstallationCategory(t.category)) {
                        t.createdAt?.toDate()?.time
                            ?: TicketScheduling.parseIsoUtcToMillis(t.assignedAt)
                            ?: TicketScheduling.parseIsoUtcToMillis(t.scheduledStart)
                    } else null
            }.minOrNull()
            ?: return NewInstallationWarrantyStatus()

        val expiryMs = earliestInstallMs + (NEW_INSTALL_WARRANTY_DAYS.toLong() * ONE_DAY_MS)
        val withinOneYear = nowMs in earliestInstallMs..expiryMs || nowMs < earliestInstallMs

        val usedCount = customerTickets.count { t ->
            if (!t.freeServiceApplied) return@count false
            val tMs = t.createdAt?.toDate()?.time
                ?: parseIsoDateToMillis(t.installationDateIso)
                ?: earliestInstallMs
            tMs >= earliestInstallMs && tMs <= expiryMs
        }

        val remaining = (NEW_INSTALL_FREE_SERVICES_LIMIT - usedCount).coerceAtLeast(0)
        val eligible = withinOneYear && remaining > 0
        val installIso = formatDateIso(earliestInstallMs)
        val expiryIso = formatDateIso(expiryMs)
        val expiryLabel = formatDisplayDate(expiryMs)

        val note = when {
            eligible -> "New Installation Free Service #${usedCount + 1}/$NEW_INSTALL_FREE_SERVICES_LIMIT (valid till $expiryLabel) • Fuel charges applicable"
            !withinOneYear -> "1-Year Free Service expired on $expiryLabel ($usedCount/$NEW_INSTALL_FREE_SERVICES_LIMIT used)"
            else -> "All $NEW_INSTALL_FREE_SERVICES_LIMIT/$NEW_INSTALL_FREE_SERVICES_LIMIT free services used (valid till $expiryLabel)"
        }

        return NewInstallationWarrantyStatus(
            isNewInstallationCustomer = true,
            installationDateMs = earliestInstallMs,
            installationDateIso = installIso,
            expiryDateIso = expiryIso,
            usedFreeServices = usedCount,
            freeServicesRemaining = remaining,
            isWithinOneYear = withinOneYear,
            isEligibleForFreeService = eligible,
            serviceNumberIfApplied = if (eligible) usedCount + 1 else 0,
            statusNote = note
        )
    }

    fun estimateForTicket(
        category: String?,
        latitude: Double,
        longitude: Double,
        hubLat: Double = MEDAK_HUB_LAT,
        hubLng: Double = MEDAK_HUB_LNG,
        warranty: NewInstallationWarrantyStatus = NewInstallationWarrantyStatus()
    ): ServiceChargeEstimate {
        val cleanCat = category?.trim().orEmpty()
        val isNewCctvInstall = isNewCctvInstallationCategory(cleanCat)
        val isCctv = !isNewCctvInstall && isCctvCategory(cleanCat)
        val isSiteVisitOrMaint = !isNewCctvInstall && !isCctv && isSiteVisitOrMaintenanceCategory(cleanCat)
        val isChargeableVisit = isCctv || isSiteVisitOrMaint
        val isInternet = !isNewCctvInstall && isInternetCategory(cleanCat)
        val applyFreeService = !isNewCctvInstall && warranty.isEligibleForFreeService

        // Visiting charge: ₹0 for New CCTV Installation, Internet/other, or New Installation 5-free-services/1-year plan.
        // ₹300 minimum visiting charge applies to Site Visit, Maintenance & Cameras/CCTV repairs outside the free plan.
        val baseCharge = when {
            isNewCctvInstall -> 0
            applyFreeService -> 0
            isChargeableVisit -> CCTV_MIN_VISITING_CHARGE_INR
            else -> INTERNET_VISITING_CHARGE_INR
        }
        val hasGps = latitude != 0.0 || longitude != 0.0
        val distanceMedakKm = if (hasGps) calculateHaversineKm(hubLat, hubLng, latitude, longitude) else 0.0
        val distanceCheguntaKm = if (hasGps) calculateHaversineKm(CHEGUNTA_HUB_LAT, CHEGUNTA_HUB_LNG, latitude, longitude) else 0.0
        val useMedak = distanceMedakKm <= distanceCheguntaKm
        val nearestHubName = if (useMedak) "Medak" else "Chegunta"
        val nearestDistanceKm = if (useMedak) distanceMedakKm else distanceCheguntaKm
        val beyondRadius = !isNewCctvInstall && hasGps && nearestDistanceKm > SERVICE_RANGE_RADIUS_KM
        val extraKm = if (beyondRadius) roundOneDecimal(nearestDistanceKm - SERVICE_RANGE_RADIUS_KM) else 0.0
        // No visiting or petrol charges on New CCTV Installation.
        val fuelApplicable = !isNewCctvInstall && (applyFreeService || beyondRadius)

        val freeServiceNumber = if (applyFreeService) warranty.serviceNumberIfApplied else 0
        val remainingAfter = if (applyFreeService) (warranty.freeServicesRemaining - 1).coerceAtLeast(0) else warranty.freeServicesRemaining

        val chargeLabel = when {
            isNewCctvInstall -> "₹0 Visit Charge (New CCTV Installation — No Charges)"
            applyFreeService ->
                "₹0 Free Service #$freeServiceNumber/$NEW_INSTALL_FREE_SERVICES_LIMIT (1-Yr New Install) + Fuel Charges"
            isCctv && beyondRadius -> "₹$CCTV_MIN_VISITING_CHARGE_INR Min. Visit (CCTV) + Petrol"
            isCctv -> "₹$CCTV_MIN_VISITING_CHARGE_INR Min. Visit Charge (CCTV)"
            isSiteVisitOrMaint && beyondRadius -> "₹$CCTV_MIN_VISITING_CHARGE_INR Min. Visit (Site Visit & Maintenance) + Petrol"
            isSiteVisitOrMaint -> "₹$CCTV_MIN_VISITING_CHARGE_INR Min. Visit Charge (Site Visit & Maintenance)"
            isInternet && beyondRadius -> "₹0 Visit (Internet) + Petrol Charges"
            isInternet -> "₹0 Visit Charge (Internet — Free)"
            beyondRadius -> "₹0 Visit Charge + Petrol Charges"
            else -> "₹0 Visit Charge (Site Visit / Maintenance / CCTV: ₹300)"
        }

        val serviceAreaLabel = when {
            isNewCctvInstall && hasGps -> String.format(
                Locale.US,
                "%.1f km from %s • No visiting or petrol charge for New CCTV Installation",
                nearestDistanceKm,
                nearestHubName
            )
            isNewCctvInstall ->
                "New CCTV Installation • No visiting or petrol charge applicable"
            !hasGps && applyFreeService ->
                "Fuel charges applicable • 10 km from Medak & 10 km from Chegunta (capture GPS for distance)"
            !hasGps ->
                "10 km from Medak & 10 km from Chegunta • Capture GPS to verify petrol charge"
            beyondRadius -> String.format(
                Locale.US,
                "%.1f km from %s (%.1f km beyond 10 km) — Fuel/petrol charges applicable",
                nearestDistanceKm,
                nearestHubName,
                extraKm
            )
            applyFreeService -> String.format(
                Locale.US,
                "%.1f km from %s • Fuel charges applicable (New Install free service)",
                nearestDistanceKm,
                nearestHubName
            )
            else -> String.format(
                Locale.US,
                "%.1f km from %s (Within 10 km — No extra petrol charge)",
                nearestDistanceKm,
                nearestHubName
            )
        }

        val conditionsTitle = when {
            isNewCctvInstall -> "New CCTV Installation"
            isCctv -> "Cameras / CCTV Charges & Conditions"
            isSiteVisitOrMaint -> "Site Visit & Maintenance Charges & Conditions"
            else -> "Service Charges & Conditions"
        }
        val conditions = if (isNewCctvInstall) {
            emptyList()
        } else {
            buildConditionsForEstimate(
                isCctv = isCctv,
                isSiteVisitOrMaintenance = isSiteVisitOrMaint,
                freeServiceApplied = applyFreeService,
                freeServiceNumber = freeServiceNumber
            )
        }

        val summary = buildString {
            append(chargeLabel)
            append(" | ")
            append(serviceAreaLabel)
        }.take(200)

        return ServiceChargeEstimate(
            category = cleanCat,
            isCctvService = isCctv,
            isNewCctvInstallation = isNewCctvInstall,
            isSiteVisitOrMaintenance = isSiteVisitOrMaint,
            isChargeableVisit = isChargeableVisit,
            isInternetService = isInternet,
            baseVisitingChargeInr = baseCharge,
            hasGps = hasGps,
            distanceFromMedakKm = distanceMedakKm,
            distanceFromCheguntaKm = distanceCheguntaKm,
            nearestHubName = nearestHubName,
            nearestHubDistanceKm = nearestDistanceKm,
            withinFreeRadius = !beyondRadius,
            extraDistanceKm = extraKm,
            petrolChargeApplicable = fuelApplicable,
            freeServiceApplied = applyFreeService,
            freeServiceNumber = freeServiceNumber,
            freeServicesRemainingAfter = remainingAfter,
            installationDateIso = if (isNewCctvInstall) "" else warranty.installationDateIso,
            warrantyStatusNote = if (isNewCctvInstall) "" else warranty.statusNote,
            serviceAreaLabel = serviceAreaLabel,
            chargeLabel = chargeLabel,
            summaryText = summary,
            conditionsTitle = conditionsTitle,
            conditions = conditions
        )
    }

    fun calendarToIstDateIso(cal: Calendar): String = isoDateFormat().format(cal.time)
}
