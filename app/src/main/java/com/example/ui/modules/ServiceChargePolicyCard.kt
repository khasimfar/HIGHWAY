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
import com.example.data.ServiceChargeEstimate
import com.example.ui.theme.IndianGreen
import com.example.ui.theme.IndianGreenContainer
import com.example.ui.theme.NavyBlue
import com.example.ui.theme.OnIndianGreenContainer
import com.example.ui.theme.OnSaffronContainer
import com.example.ui.theme.Saffron
import com.example.ui.theme.SaffronContainer
import com.example.ui.theme.StatusAmber
import com.example.ui.theme.StatusRed

@Composable
internal fun ServiceChargePolicyCard(
    estimate: ServiceChargeEstimate,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
    tagPrefix: String = "service_charge"
) {
    val accentColor = when {
        estimate.petrolChargeApplicable && !estimate.freeServiceApplied -> StatusRed
        estimate.freeServiceApplied -> IndianGreen
        estimate.isCctvService -> StatusAmber
        else -> IndianGreen
    }
    val containerColor = when {
        estimate.petrolChargeApplicable && !estimate.freeServiceApplied -> MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.55f)
        estimate.freeServiceApplied -> IndianGreenContainer
        estimate.isCctvService -> SaffronContainer
        else -> IndianGreenContainer
    }
    val onContainerColor = when {
        estimate.petrolChargeApplicable && !estimate.freeServiceApplied -> MaterialTheme.colorScheme.onErrorContainer
        estimate.freeServiceApplied -> OnIndianGreenContainer
        estimate.isCctvService -> OnSaffronContainer
        else -> OnIndianGreenContainer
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
                    imageVector = if (estimate.isCctvService && !estimate.freeServiceApplied) Icons.Default.CurrencyRupee else Icons.Default.Verified,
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
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(top = 2.dp)
                ) {
                    Spacer(Modifier.width(2.dp))
                    Text(
                        text = "Policy: New Installation customers get 5 free services in 1 year (fuel charges applicable). Outside plan: CCTV ₹300 min. • Internet ₹0 • Medak 35 km radius.",
                        style = MaterialTheme.typography.bodySmall,
                        color = NavyBlue
                    )
                }
            }
        }
    }
}
