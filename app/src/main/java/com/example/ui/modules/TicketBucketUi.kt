package com.example.ui.modules

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.ui.theme.IndianGreen
import com.example.ui.theme.IndianGreenContainer
import com.example.ui.theme.NavyBlue
import com.example.ui.theme.NavyContainer
import com.example.ui.theme.OnSaffronContainer
import com.example.ui.theme.SaffronContainer

enum class TicketBucket(val label: String) {
    ALL("All"),
    NEW("New"),
    PENDING("Pending"),
    CLOSED("Closed")
}

fun serviceTicketBucket(status: String, assignedStaffUid: String): TicketBucket {
    val s = status.trim().uppercase()
    return when {
        s == "CLOSED" || s == "COMPLETED" || s == "RESOLVED" -> TicketBucket.CLOSED
        (s == "NEW" || s == "AVAILABLE" || s == "OPEN") && assignedStaffUid.isBlank() -> TicketBucket.NEW
        else -> TicketBucket.PENDING
    }
}

fun legacyTicketBucket(status: String, employeeId: String): TicketBucket {
    val s = status.trim().uppercase()
    return when {
        s == "COMPLETED" || s == "CLOSED" -> TicketBucket.CLOSED
        (s == "PENDING" || s == "OPEN" || s == "NEW") && employeeId.isBlank() -> TicketBucket.NEW
        else -> TicketBucket.PENDING
    }
}

fun amcTicketBucket(status: String): TicketBucket = when (status.trim().uppercase()) {
    "RESOLVED", "CLOSED", "COMPLETED" -> TicketBucket.CLOSED
    "OPEN", "NEW" -> TicketBucket.NEW
    else -> TicketBucket.PENDING
}

@Composable
fun TicketBucketFilterBar(
    selectedBucket: TicketBucket,
    newCount: Int,
    pendingCount: Int,
    closedCount: Int,
    onSelectBucket: (TicketBucket) -> Unit,
    testTagPrefix: String,
    modifier: Modifier = Modifier
) {
    val total = newCount + pendingCount + closedCount
    Row(
        modifier = modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        val chips = listOf(
            Triple(TicketBucket.ALL, "All ($total)", NavyContainer to NavyBlue),
            Triple(TicketBucket.NEW, "New ($newCount)", NavyContainer to NavyBlue),
            Triple(TicketBucket.PENDING, "Pending ($pendingCount)", SaffronContainer to OnSaffronContainer),
            Triple(TicketBucket.CLOSED, "Closed ($closedCount)", IndianGreenContainer to IndianGreen)
        )
        chips.forEach { (bucket, label, _) ->
            FilterChip(
                selected = selectedBucket == bucket,
                onClick = { onSelectBucket(bucket) },
                label = {
                    Text(
                        text = label,
                        fontWeight = if (selectedBucket == bucket) FontWeight.Bold else FontWeight.Medium,
                        maxLines = 1
                    )
                },
                modifier = Modifier
                    .defaultMinSize(minHeight = 48.dp)
                    .testTag("${testTagPrefix}_${bucket.name.lowercase()}")
            )
        }
    }
}

@Composable
fun TicketBucketSectionHeader(
    bucket: TicketBucket,
    count: Int,
    modifier: Modifier = Modifier
) {
    val (title, bgColor, fgColor) = when (bucket) {
        TicketBucket.NEW -> Triple("New Tickets", NavyContainer, NavyBlue)
        TicketBucket.PENDING -> Triple("Pending Tickets", SaffronContainer, OnSaffronContainer)
        TicketBucket.CLOSED -> Triple("Closed Tickets", IndianGreenContainer, IndianGreen)
        TicketBucket.ALL -> Triple("All Tickets", NavyContainer, NavyBlue)
    }
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(top = 6.dp, bottom = 2.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold,
            color = fgColor
        )
        Surface(
            color = bgColor,
            shape = RoundedCornerShape(999.dp)
        ) {
            Text(
                text = count.toString(),
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold,
                color = fgColor,
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp)
            )
        }
    }
}

fun <T> groupSortByBucket(
    list: List<T>,
    bucketOf: (T) -> TicketBucket
): List<Pair<T, TicketBucket>> {
    val order = mapOf(TicketBucket.NEW to 0, TicketBucket.PENDING to 1, TicketBucket.CLOSED to 2)
    return list.map { it to bucketOf(it) }.sortedBy { order[it.second] ?: 1 }
}

@Composable
fun TicketBucketEmptyCard(
    bucket: TicketBucket,
    color: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    modifier: Modifier = Modifier
) {
    val label = when (bucket) {
        TicketBucket.NEW -> "No new tickets right now."
        TicketBucket.PENDING -> "No pending tickets right now."
        TicketBucket.CLOSED -> "No closed tickets yet."
        TicketBucket.ALL -> "No tickets found."
    }
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
        modifier = modifier.fillMaxWidth()
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = color,
            modifier = Modifier.padding(16.dp)
        )
    }
}
