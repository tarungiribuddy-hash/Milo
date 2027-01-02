package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.ReceiptLong
import androidx.compose.material.icons.filled.AccountBalanceWallet
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Coffee
import androidx.compose.material.icons.filled.DirectionsCar
import androidx.compose.material.icons.filled.Fastfood
import androidx.compose.material.icons.filled.HealthAndSafety
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.LocalGasStation
import androidx.compose.material.icons.filled.LocalGroceryStore
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.Payments
import androidx.compose.material.icons.filled.Savings
import androidx.compose.material.icons.filled.School
import androidx.compose.material.icons.filled.ShoppingBag
import androidx.compose.material.icons.filled.Subscriptions
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.Work
import androidx.compose.material.icons.outlined.Flight
import androidx.compose.material.icons.outlined.Redeem
import androidx.compose.material.icons.outlined.Replay
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.local.TransactionEntity
import com.example.domain.model.DefaultCategories
import com.example.domain.model.ParseConfidence
import com.example.domain.model.TransactionDirection
import com.example.domain.model.TransactionKind
import com.example.domain.model.TransactionStatus
import com.example.domain.money.MoneyUtils
import com.example.ui.theme.LocalFinanceColors

fun categoryIcon(category: String): ImageVector {
    val c = category.lowercase()
    return when {
        c.contains("coffee") || c.contains("cafe") -> Icons.Filled.Coffee
        c.contains("food") || c.contains("dining") -> Icons.Filled.Fastfood
        c.contains("grocer") -> Icons.Filled.LocalGroceryStore
        c.contains("transport") || c.contains("cab") -> Icons.Filled.DirectionsCar
        c.contains("fuel") || c.contains("petrol") -> Icons.Filled.LocalGasStation
        c.contains("shop") -> Icons.Filled.ShoppingBag
        c.contains("bill") || c.contains("util") -> Icons.Filled.Bolt
        c.contains("rent") -> Icons.Filled.Home
        c.contains("sub") -> Icons.Filled.Subscriptions
        c.contains("invest") || c.contains("lic") || c.contains("mutual") || c.contains("sip") -> Icons.Filled.Savings
        c.contains("health") || c.contains("pharm") -> Icons.Filled.HealthAndSafety
        c.contains("travel") || c.contains("flight") -> Icons.Outlined.Flight
        c.contains("entertain") || c.contains("movie") -> Icons.Filled.Movie
        c.contains("educat") -> Icons.Filled.School
        c.contains("salary") || c.contains("work") || c.contains("freelance") -> Icons.Filled.Work
        c.contains("cashback") || c.contains("gift") -> Icons.Outlined.Redeem
        c.contains("refund") || c.contains("revers") -> Icons.Outlined.Replay
        c.contains("transfer") || c.contains("card bill") -> Icons.Filled.SwapHoriz
        c.contains("income") || c.contains("interest") -> Icons.Filled.Payments
        else -> Icons.Filled.AccountBalanceWallet
    }
}

@Composable
fun MonthSwitcher(
    yearMonth: String,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    modifier: Modifier = Modifier,
    onMonthClick: (() -> Unit)? = null
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, LocalFinanceColors.current.cardBorder)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            IconButton(
                onClick = onPrevious,
                modifier = Modifier.testTag("month_prev_button")
            ) {
                Icon(
                    Icons.AutoMirrored.Filled.KeyboardArrowLeft,
                    contentDescription = "Previous month"
                )
            }
            Text(
                text = MoneyUtils.formatMonthLabel(yearMonth),
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier
                    .then(
                        if (onMonthClick != null) Modifier.clickable(onClick = onMonthClick) else Modifier
                    )
                    .padding(horizontal = 8.dp, vertical = 12.dp)
            )
            IconButton(
                onClick = onNext,
                modifier = Modifier.testTag("month_next_button")
            ) {
                Icon(
                    Icons.AutoMirrored.Filled.KeyboardArrowRight,
                    contentDescription = "Next month"
                )
            }
        }
    }
}

@Composable
fun StatusPill(
    label: String,
    containerColor: Color,
    contentColor: Color,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .background(containerColor)
            .padding(horizontal = 8.dp, vertical = 3.dp)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = contentColor,
            maxLines = 1
        )
    }
}

@Composable
fun ConfidenceBadge(confidence: ParseConfidence, modifier: Modifier = Modifier) {
    val sem = LocalFinanceColors.current
    val (bg, fg) = when (confidence) {
        ParseConfidence.HIGH, ParseConfidence.MANUAL -> sem.inflowContainer to sem.onInflowContainer
        ParseConfidence.MEDIUM -> sem.cautionContainer to sem.onCautionContainer
        ParseConfidence.LOW -> sem.outflowContainer to sem.onOutflowContainer
    }
    StatusPill(label = "${confidence.label} confidence", containerColor = bg, contentColor = fg, modifier = modifier)
}

@Composable
fun TransactionRow(
    transaction: TransactionEntity,
    currencyCode: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    accountName: String? = null
) {
    val sem = LocalFinanceColors.current
    val isFailed = transaction.status == TransactionStatus.FAILED
    val isInvestment = DefaultCategories.isInvestment(transaction.kind, transaction.category)
    val (accentBg, accentFg, amountPrefix) = when {
        isFailed -> Triple(MaterialTheme.colorScheme.surfaceVariant, MaterialTheme.colorScheme.onSurfaceVariant, "")
        transaction.direction == TransactionDirection.TRANSFER ->
            Triple(sem.transferContainer, sem.transfer, "")
        transaction.direction == TransactionDirection.INFLOW ->
            Triple(sem.inflowContainer, sem.inflow, "+")
        isInvestment ->
            Triple(sem.cautionContainer, sem.caution, "-")
        else ->
            Triple(sem.outflowContainer, sem.outflow, "-")
    }

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .testTag("txn_row_${transaction.id}"),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, sem.cardBorder)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(CircleShape)
                    .background(accentBg),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = categoryIcon(transaction.category),
                    contentDescription = transaction.category,
                    tint = accentFg,
                    modifier = Modifier.size(22.dp)
                )
            }

            Spacer(Modifier.width(12.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = transaction.counterparty,
                    style = MaterialTheme.typography.titleSmall,
                    color = if (isFailed) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(3.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = transaction.category,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "• ${transaction.source.shortLabel}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.78f),
                        maxLines = 1
                    )
                }
                if (transaction.isDraft || isInvestment || transaction.status != TransactionStatus.SUCCESS || transaction.kind == TransactionKind.REFUND || transaction.kind == TransactionKind.CASHBACK || accountName != null) {
                    Spacer(Modifier.height(4.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (transaction.isDraft) {
                            StatusPill("Draft", sem.cautionContainer, sem.onCautionContainer)
                        }
                        if (transaction.status == TransactionStatus.FAILED) {
                            StatusPill("Failed • Excluded", sem.outflowContainer, sem.onOutflowContainer)
                        } else if (transaction.status == TransactionStatus.PENDING) {
                            StatusPill("Pending", sem.cautionContainer, sem.onCautionContainer)
                        } else if (transaction.status == TransactionStatus.REFUNDED || transaction.status == TransactionStatus.REVERSED) {
                            StatusPill(transaction.status.label, sem.transferContainer, sem.onTransferContainer)
                        }
                        if (isInvestment) {
                            StatusPill("Investment", sem.cautionContainer, sem.onCautionContainer)
                        }
                        if (transaction.kind == TransactionKind.CASHBACK) {
                            StatusPill("Cashback", sem.inflowContainer, sem.onInflowContainer)
                        } else if (transaction.kind == TransactionKind.REFUND) {
                            StatusPill("Refund", sem.transferContainer, sem.onTransferContainer)
                        }
                        if (accountName != null) {
                            StatusPill(accountName, MaterialTheme.colorScheme.surfaceVariant, MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }

            Spacer(Modifier.width(10.dp))

            Column(horizontalAlignment = Alignment.End) {
                Text(
                    text = "$amountPrefix${MoneyUtils.format(transaction.amountMinorUnits, currencyCode)}",
                    style = MaterialTheme.typography.titleSmall.copy(
                        fontWeight = FontWeight.Bold,
                        fontFeatureSettings = "tnum"
                    ),
                    color = accentFg,
                    maxLines = 1
                )
                Spacer(Modifier.height(3.dp))
                Text(
                    text = if (transaction.transactionDateMillis != null) {
                        MoneyUtils.formatDateLabel(transaction.transactionDateMillis)
                    } else {
                        "No date"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = if (transaction.transactionDateMillis == null) sem.caution else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
fun SectionHeader(
    title: String,
    modifier: Modifier = Modifier,
    actionLabel: String? = null,
    onActionClick: (() -> Unit)? = null
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onBackground
        )
        if (actionLabel != null && onActionClick != null) {
            Text(
                text = actionLabel,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .clickable(onClick = onActionClick)
                    .padding(horizontal = 8.dp, vertical = 10.dp)
            )
        }
    }
}
