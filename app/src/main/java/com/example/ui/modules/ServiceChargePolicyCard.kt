package com.example.ui.modules

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CurrencyRupee
import androidx.compose.material.icons.filled.LocalGasStation
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.ServiceChargeEstimate
import com.example.ui.theme.IndianGreen
import com.example.ui.theme.IndianGreenContainer
import com.example.ui.theme.NavyBlue
import com.example.ui.theme.OnIndianGreenContainer
import com.example.ui.theme.OnSaffronContainer
import com.example.ui.theme.SaffronContainer
import com.example.ui.theme.StatusAmber
import com.example.ui.theme.StatusRed

@Composable
internal fun ServiceChargePolicyCard(
    estimate: ServiceChargeEstimate,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
    prominentBigDisplay: Boolean = false,
    tagPrefix: String = "service_charge"
) {
    val isChargeable = estimate.isChargeableVisit || estimate.isCctvService || estimate.isSiteVisitOrMaintenance
    val accentColor = when {
        estimate.petrolChargeApplicable && !estimate.freeServiceApplied -> StatusRed
        estimate.freeServiceApplied -> IndianGreen
        isChargeable -> StatusAmber
        else -> IndianGreen
    }
    val containerColor = when {
        estimate.petrolChargeApplicable && !estimate.freeServiceApplied -> MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.72f)
        estimate.freeServiceApplied -> IndianGreenContainer
        isChargeable -> SaffronContainer
        else -> IndianGreenContainer
    }
    val onContainerColor = when {
        estimate.petrolChargeApplicable && !estimate.freeServiceApplied -> MaterialTheme.colorScheme.onErrorContainer
        estimate.freeServiceApplied -> OnIndianGreenContainer
        isChargeable -> OnSaffronContainer
        else -> OnIndianGreenContainer
    }

    if (prominentBigDisplay) {
        val bigAmountHeadline = when {
            estimate.freeServiceApplied -> "₹0 FREE SERVICE #${estimate.freeServiceNumber}/5"
            isChargeable -> "₹${estimate.baseVisitingChargeInr} MIN. VISIT CHARGE"
            else -> "₹0 VISIT CHARGE"
        }
        val bigSubHeadline = when {
            estimate.isNewCctvInstallation -> "NEW CCTV INSTALLATION • NO CHARGES"
            estimate.freeServiceApplied -> "1-YR NEW INSTALL • FUEL CHARGES APPLY"
            estimate.petrolChargeApplicable -> "+ PETROL / FUEL CHARGES APPLICABLE"
            estimate.isCctvService -> "CAMERAS / CCTV SERVICE • 10 KM MEDAK & CHEGUNTA"
            estimate.isSiteVisitOrMaintenance -> "SITE VISIT & MAINTENANCE • 10 KM MEDAK & CHEGUNTA"
            else -> "INTERNET SERVICE • FREE VISIT"
        }
        val conditionsHeading = if (estimate.conditionsTitle.isNotBlank()) {
            estimate.conditionsTitle.uppercase()
        } else {
            "CHARGES & CONDITIONS"
        }

        Surface(
            shape = RoundedCornerShape(16.dp),
            color = containerColor,
            border = BorderStroke(2.5.dp, accentColor),
            tonalElevation = 2.dp,
            modifier = modifier
                .fillMaxWidth()
                .testTag("${tagPrefix}_card")
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = if (isChargeable) "APPLICABLE CHARGES & CONDITIONS" else "APPLICABLE SERVICE CHARGES",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.ExtraBold,
                    letterSpacing = 1.sp,
                    color = NavyBlue
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = if (isChargeable && !estimate.freeServiceApplied) Icons.Default.CurrencyRupee else Icons.Default.Verified,
                        contentDescription = null,
                        tint = accentColor,
                        modifier = Modifier.size(32.dp)
                    )
                    Text(
                        text = bigAmountHeadline,
                        fontSize = 26.sp,
                        lineHeight = 30.sp,
                        fontWeight = FontWeight.Black,
                        color = accentColor,
                        modifier = Modifier.testTag("${tagPrefix}_big_headline")
                    )
                }
                Text(
                    text = bigSubHeadline,
                    fontSize = 18.sp,
                    lineHeight = 22.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = onContainerColor
                )
                Text(
                    text = estimate.chargeLabel,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = onContainerColor,
                    modifier = Modifier.testTag("${tagPrefix}_label")
                )
                if (estimate.freeServiceApplied) {
                    Text(
                        text = "REMAINING: ${estimate.freeServicesRemainingAfter}/5 FREE SERVICES" +
                            if (estimate.installationDateIso.isNotBlank()) " • INSTALLED: ${estimate.installationDateIso}" else "",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = NavyBlue,
                        modifier = Modifier.testTag("${tagPrefix}_warranty_label")
                    )
                } else if (estimate.warrantyStatusNote.isNotBlank()) {
                    Text(
                        text = estimate.warrantyStatusNote,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Bold,
                        color = StatusRed,
                        modifier = Modifier.testTag("${tagPrefix}_warranty_label")
                    )
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = if (estimate.petrolChargeApplicable) Icons.Default.LocalGasStation else Icons.Default.LocationOn,
                        contentDescription = null,
                        tint = if (estimate.petrolChargeApplicable) StatusRed else accentColor,
                        modifier = Modifier.size(20.dp)
                    )
                    Text(
                        text = estimate.serviceAreaLabel,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Bold,
                        color = if (estimate.petrolChargeApplicable) StatusRed else onContainerColor,
                        modifier = Modifier.testTag("${tagPrefix}_distance_label")
                    )
                }
                if (estimate.conditions.isNotEmpty() && isChargeable) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.88f),
                        border = BorderStroke(1.dp, accentColor.copy(alpha = 0.55f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 4.dp)
                            .testTag("${tagPrefix}_conditions")
                    ) {
                        Column(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = conditionsHeading,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.ExtraBold,
                                color = NavyBlue
                            )
                            estimate.conditions.forEach { rule ->
                                Text(
                                    text = "• $rule",
                                    style = MaterialTheme.typography.bodySmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = NavyBlue
                                )
                            }
                        }
                    }
                } else if (estimate.isNewCctvInstallation) {
                    Text(
                        text = "No visiting or petrol charges apply for New CCTV Installation tickets.",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = NavyBlue
                    )
                } else {
                    Text(
                        text = "Site Visit / Maintenance / Cameras: ₹300 Min. • Internet: ₹0 • New Install: 5 Free Services / 1 Year (Fuel Applicable) • Service range: 10 km from Medak & 10 km from Chegunta (Petrol beyond 10 km).",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = NavyBlue
                    )
                }
            }
        }
        return
    }

    Surface(
        shape = RoundedCornerShape(12.dp),
        color = containerColor,
        border = BorderStroke(1.dp, accentColor),
        modifier = modifier
            .fillMaxWidth()
            .testTag("${tagPrefix}_card")
    ) {
        Column(
            modifier = Modifier.padding(horizontal = if (compact) 10.dp else 12.dp, vertical = if (compact) 8.dp else 10.dp),
            verticalArrangement = Arrangement.spacedBy(if (compact) 3.dp else 5.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(
                    imageVector = if (isChargeable && !estimate.freeServiceApplied) Icons.Default.CurrencyRupee else Icons.Default.Verified,
                    contentDescription = null,
                    tint = accentColor,
                    modifier = Modifier.size(if (compact) 15.dp else 18.dp)
                )
                Text(
                    text = estimate.chargeLabel,
                    style = if (compact) MaterialTheme.typography.labelSmall else MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    color = onContainerColor,
                    modifier = Modifier.testTag("${tagPrefix}_label")
                )
            }

            if (estimate.freeServiceApplied) {
                Text(
                    text = "Remaining after this ticket: ${estimate.freeServicesRemainingAfter}/5 free services" +
                        if (estimate.installationDateIso.isNotBlank()) " • Installed: ${estimate.installationDateIso}" else "",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = NavyBlue,
                    modifier = Modifier.testTag("${tagPrefix}_warranty_label")
                )
            } else if (estimate.warrantyStatusNote.isNotBlank()) {
                Text(
                    text = estimate.warrantyStatusNote,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = StatusRed,
                    modifier = Modifier.testTag("${tagPrefix}_warranty_label")
                )
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(
                    imageVector = if (estimate.petrolChargeApplicable) Icons.Default.LocalGasStation else Icons.Default.LocationOn,
                    contentDescription = null,
                    tint = if (estimate.petrolChargeApplicable) StatusRed else accentColor,
                    modifier = Modifier.size(if (compact) 14.dp else 16.dp)
                )
                Text(
                    text = estimate.serviceAreaLabel,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = if (estimate.petrolChargeApplicable) FontWeight.Bold else FontWeight.Medium,
                    color = if (estimate.petrolChargeApplicable) StatusRed else onContainerColor,
                    modifier = Modifier.testTag("${tagPrefix}_distance_label")
                )
            }

            if (!compact) {
                if (isChargeable && estimate.conditions.isNotEmpty()) {
                    Column(
                        modifier = Modifier
                            .padding(top = 4.dp)
                            .testTag("${tagPrefix}_conditions"),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text(
                            text = estimate.conditionsTitle.ifBlank { "Charges & Conditions" } + ":",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.ExtraBold,
                            color = NavyBlue
                        )
                        estimate.conditions.forEach { rule ->
                            Text(
                                text = "• $rule",
                                style = MaterialTheme.typography.bodySmall,
                                color = NavyBlue
                            )
                        }
                    }
                } else if (estimate.isNewCctvInstallation) {
                    Text(
                        text = "No visiting or petrol charges apply for New CCTV Installation tickets.",
                        style = MaterialTheme.typography.bodySmall,
                        color = NavyBlue
                    )
                } else {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(top = 2.dp)
                    ) {
                        Spacer(Modifier.width(2.dp))
                        Text(
                            text = "Policy: New Installation customers get 5 free services in 1 year (fuel charges applicable). Outside plan: Site Visit / Maintenance / Cameras ₹300 min. • Internet ₹0 • Range: 10 km from Medak & 10 km from Chegunta.",
                            style = MaterialTheme.typography.bodySmall,
                            color = NavyBlue
                        )
                    }
                }
            }
        }
    }
}
