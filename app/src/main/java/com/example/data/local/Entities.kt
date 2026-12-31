package com.example.data.local

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.example.domain.model.AccountType
import com.example.domain.model.BudgetPeriod
import com.example.domain.model.ParseConfidence
import com.example.domain.model.ReviewState
import com.example.domain.model.SplitMethod
import com.example.domain.model.TransactionDirection
import com.example.domain.model.TransactionKind
import com.example.domain.model.TransactionSource
import com.example.domain.model.TransactionStatus
import java.util.UUID

@Entity(
    tableName = "transactions",
    indices = [
        Index(value = ["transactionDateMillis"]),
        Index(value = ["isDraft"])
    ]
)
data class TransactionEntity(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val counterparty: String,
    val amountMinorUnits: Long,
    val currency: String = "INR",
    val transactionDateMillis: Long? = null, // Nullable when not stated in voice/OCR
    val direction: TransactionDirection,
    val kind: TransactionKind,
    val status: TransactionStatus = TransactionStatus.SUCCESS,
    val category: String,
    val source: TransactionSource = TransactionSource.MANUAL,
    val sourceReference: String? = null,
    val sourceRawText: String? = null,
    val originalAmountMinorUnits: Long? = null,
    val parseConfidence: ParseConfidence = ParseConfidence.MANUAL,
    val isDraft: Boolean = false,
    val accountId: String? = null,
    val notes: String? = null,
    val createdAtMillis: Long = System.currentTimeMillis(),
    val updatedAtMillis: Long = System.currentTimeMillis()
)

@Entity(tableName = "accounts")
data class AccountEntity(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val displayName: String,
    val institution: String = "",
    val type: AccountType = AccountType.UPI,
    val lastFour: String? = null, // Max 4 chars only; never full card number
    val accentKey: String = "GREEN", // GREEN, RED, YELLOW, SLATE
    val openingBalanceMinorUnits: Long? = null, // Optional user-entered balance; distinct from cashflow
    val isActive: Boolean = true,
    val createdAtMillis: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "budgets",
    indices = [Index(value = ["yearMonth"])]
)
data class BudgetEntity(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val name: String,
    val limitMinorUnits: Long,
    val period: BudgetPeriod = BudgetPeriod.MONTHLY,
    val yearMonth: String,
    val category: String? = null, // null = overall monthly budget
    val alertThresholdPercent: Int = 80,
    val createdAtMillis: Long = System.currentTimeMillis()
)

@Entity(tableName = "splits")
data class SplitEntity(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val title: String,
    val totalMinorUnits: Long,
    val currency: String = "INR",
    val splitMethod: SplitMethod = SplitMethod.EQUAL,
    val participantsSerialized: String, // "Name|shareMinorUnits|isPaid;;Name2|..."
    val dateMillis: Long? = null,
    val createdAtMillis: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "intake_records",
    indices = [Index(value = ["textHash"])]
)
data class IntakeRecordEntity(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val sourceType: TransactionSource,
    val fileName: String? = null,
    val rawText: String,
    val parsedCounterparty: String? = null,
    val parsedAmountMinorUnits: Long? = null,
    val confidence: ParseConfidence,
    val reviewState: ReviewState = ReviewState.PENDING,
    val duplicateOfTxnId: String? = null,
    val textHash: String,
    val createdAtMillis: Long = System.currentTimeMillis()
)
