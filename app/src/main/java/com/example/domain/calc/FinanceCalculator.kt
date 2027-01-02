package com.example.domain.calc

import com.example.data.local.TransactionEntity
import com.example.domain.model.DefaultCategories
import com.example.domain.model.TransactionDirection
import com.example.domain.model.TransactionKind
import com.example.domain.model.TransactionStatus
import com.example.domain.money.MoneyUtils

data class AccountingSummary(
    val incomeMinorUnits: Long = 0L,
    val grossOutflowMinorUnits: Long = 0L,
    val refundsMinorUnits: Long = 0L,
    val reversalsMinorUnits: Long = 0L,
    val cashbackMinorUnits: Long = 0L,
    val investmentsMinorUnits: Long = 0L,
    val transfersMinorUnits: Long = 0L,
    val pendingCount: Int = 0,
    val failedExcludedCount: Int = 0,
    val draftExcludedCount: Int = 0,
    val undatedCount: Int = 0,
    val otherCurrencyExcludedCount: Int = 0,
    val categorySpend: List<Pair<String, Long>> = emptyList(),
    val cardSpend: Map<String, Long> = emptyMap(),
    val cardTxnCount: Map<String, Int> = emptyMap()
) {
    val netOutflowMinorUnits: Long
        get() = (grossOutflowMinorUnits - refundsMinorUnits - reversalsMinorUnits).coerceAtLeast(0L)

    val totalOutflowIncludingInvestmentsMinorUnits: Long
        get() = netOutflowMinorUnits + investmentsMinorUnits

    val totalInflowWithCashbackMinorUnits: Long
        get() = incomeMinorUnits + cashbackMinorUnits

    val netCashflowMinorUnits: Long
        get() = totalInflowWithCashbackMinorUnits - netOutflowMinorUnits - investmentsMinorUnits
}

object FinanceCalculator {

    /**
     * Strictly applies AboutMoney accounting rules:
     * 1. Drafts (isDraft == true) are excluded until approved.
     * 2. Failed transactions are excluded from all spending/income totals.
     * 3. Transfers are tracked separately and do not inflate income or spending.
     * 4. Refunds, reversals, and cashback are separated from ordinary income/expense.
     * 5. Mixed-currency transactions are excluded from sums when activeCurrency is supplied.
     */
    fun summarize(
        transactions: List<TransactionEntity>,
        yearMonthFilter: String? = null,
        activeCurrency: String? = null
    ): AccountingSummary = summarizeFiltered(
        transactions = transactions,
        activeCurrency = activeCurrency,
        inPeriod = { dt ->
            if (yearMonthFilter == null) true else MoneyUtils.yearMonthOf(dt) == yearMonthFilter
        },
        requireDateForPeriod = yearMonthFilter != null
    )

    /**
     * Summarizes transactions within [startMillisInclusive, endMillisExclusive) using the same
     * draft, failed-payment, refund/reversal/cashback, transfer, and currency rules.
     */
    fun summarizeRange(
        transactions: List<TransactionEntity>,
        startMillisInclusive: Long,
        endMillisExclusive: Long,
        activeCurrency: String? = null
    ): AccountingSummary = summarizeFiltered(
        transactions = transactions,
        activeCurrency = activeCurrency,
        inPeriod = { dt -> dt in startMillisInclusive until endMillisExclusive },
        requireDateForPeriod = true
    )

    private fun summarizeFiltered(
        transactions: List<TransactionEntity>,
        activeCurrency: String?,
        inPeriod: (Long) -> Boolean,
        requireDateForPeriod: Boolean
    ): AccountingSummary {
        var income = 0L
        var grossOutflow = 0L
        var refunds = 0L
        var reversals = 0L
        var cashback = 0L
        var investments = 0L
        var transfers = 0L
        var pendingCount = 0
        var failedExcluded = 0
        var draftExcluded = 0
        var undatedCount = 0
        var otherCurrencyCount = 0

        val categoryMap = mutableMapOf<String, Long>()
        val cardSpendMap = mutableMapOf<String, Long>()
        val cardCountMap = mutableMapOf<String, Int>()

        for (txn in transactions) {
            if (txn.isDraft) {
                draftExcluded++
                continue
            }

            if (activeCurrency != null && !txn.currency.equals(activeCurrency, ignoreCase = true)) {
                otherCurrencyCount++
                continue
            }

            val dt = txn.transactionDateMillis
            if (dt == null) {
                undatedCount++
                if (requireDateForPeriod) continue
            } else if (!inPeriod(dt)) {
                continue
            }

            if (txn.status == TransactionStatus.FAILED) {
                failedExcluded++
                continue
            }

            if (txn.status == TransactionStatus.PENDING) {
                pendingCount++
            }

            // Refunded / reversed original debits should not inflate gross spending
            val isNeutralizedDebit = txn.direction == TransactionDirection.OUTFLOW &&
                (txn.status == TransactionStatus.REFUNDED || txn.status == TransactionStatus.REVERSED)

            when {
                txn.kind == TransactionKind.TRANSFER || txn.direction == TransactionDirection.TRANSFER -> {
                    transfers += txn.amountMinorUnits
                }
                txn.kind == TransactionKind.REFUND -> {
                    refunds += txn.amountMinorUnits
                }
                txn.kind == TransactionKind.REVERSAL -> {
                    reversals += txn.amountMinorUnits
                }
                txn.kind == TransactionKind.CASHBACK -> {
                    cashback += txn.amountMinorUnits
                }
                txn.direction == TransactionDirection.INFLOW -> {
                    income += txn.amountMinorUnits
                }
                txn.direction == TransactionDirection.OUTFLOW &&
                    !isNeutralizedDebit &&
                    DefaultCategories.isInvestment(txn.kind, txn.category) -> {
                    investments += txn.amountMinorUnits
                }
                txn.direction == TransactionDirection.OUTFLOW && !isNeutralizedDebit -> {
                    grossOutflow += txn.amountMinorUnits
                    categoryMap[txn.category] = (categoryMap[txn.category] ?: 0L) + txn.amountMinorUnits
                    val accountKey = txn.accountId ?: "unassigned"
                    cardSpendMap[accountKey] = (cardSpendMap[accountKey] ?: 0L) + txn.amountMinorUnits
                    cardCountMap[accountKey] = (cardCountMap[accountKey] ?: 0) + 1
                }
            }
        }

        val sortedCategories = categoryMap.entries
            .sortedByDescending { it.value }
            .map { it.key to it.value }

        return AccountingSummary(
            incomeMinorUnits = income,
            grossOutflowMinorUnits = grossOutflow,
            refundsMinorUnits = refunds,
            reversalsMinorUnits = reversals,
            cashbackMinorUnits = cashback,
            investmentsMinorUnits = investments,
            transfersMinorUnits = transfers,
            pendingCount = pendingCount,
            failedExcludedCount = failedExcluded,
            draftExcludedCount = draftExcluded,
            undatedCount = undatedCount,
            otherCurrencyExcludedCount = otherCurrencyCount,
            categorySpend = sortedCategories,
            cardSpend = cardSpendMap,
            cardTxnCount = cardCountMap
        )
    }

    /** Equal split using integer division with remainder distributed 1 minor unit per person. */
    fun computeEqualSplit(totalMinorUnits: Long, participantCount: Int): List<Long> {
        if (participantCount <= 0 || totalMinorUnits <= 0L) return emptyList()
        val base = totalMinorUnits / participantCount
        val remainder = (totalMinorUnits % participantCount).toInt()
        return List(participantCount) { idx ->
            base + if (idx < remainder) 1L else 0L
        }
    }
}
