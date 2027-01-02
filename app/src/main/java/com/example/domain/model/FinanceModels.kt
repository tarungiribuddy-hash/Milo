package com.example.domain.model

enum class TransactionDirection(val label: String) {
    INFLOW("Inflow"),
    OUTFLOW("Outflow"),
    TRANSFER("Transfer")
}

enum class TransactionKind(val label: String, val defaultDirection: TransactionDirection) {
    EXPENSE("Expense", TransactionDirection.OUTFLOW),
    PAYMENT("Payment", TransactionDirection.OUTFLOW),
    INVESTMENT("Investment", TransactionDirection.OUTFLOW),
    INCOME("Income", TransactionDirection.INFLOW),
    SALARY("Salary", TransactionDirection.INFLOW),
    REFUND("Refund", TransactionDirection.INFLOW),
    CASHBACK("Cashback", TransactionDirection.INFLOW),
    REVERSAL("Reversal", TransactionDirection.INFLOW),
    TRANSFER("Transfer", TransactionDirection.TRANSFER)
}

enum class TransactionStatus(val label: String) {
    SUCCESS("Success"),
    PENDING("Pending"),
    FAILED("Failed"),
    REFUNDED("Refunded"),
    REVERSED("Reversed"),
    UNKNOWN("Unknown")
}

enum class TransactionSource(val label: String, val shortLabel: String) {
    MANUAL("Manual Entry", "Manual"),
    UPI_NOTIFICATION("UPI Notification", "UPI Alert"),
    EMAIL("Gmail Alert", "Email"),
    OCR_IMAGE("Receipt / Screenshot OCR", "OCR"),
    OCR_PDF("PDF Document OCR", "PDF"),
    VOICE("Voice Dictation", "Voice"),
    TEXT_PASTE("Pasted Text", "Text")
}

enum class ParseConfidence(val label: String) {
    MANUAL("Manual"),
    HIGH("High"),
    MEDIUM("Medium"),
    LOW("Low")
}

enum class AccountType(val label: String) {
    BANK("Bank Account"),
    UPI("UPI Handle"),
    CREDIT_CARD("Credit Card"),
    DEBIT_CARD("Debit Card"),
    WALLET("Wallet"),
    CASH("Cash")
}

enum class BudgetPeriod(val label: String) {
    MONTHLY("Monthly"),
    WEEKLY("Weekly")
}

enum class SplitMethod(val label: String) {
    EQUAL("Equal"),
    CUSTOM("Custom")
}

enum class ReviewState(val label: String) {
    PENDING("Pending"),
    APPROVED("Approved"),
    DISMISSED("Dismissed")
}

enum class ThemeMode(val label: String) {
    SYSTEM("System"),
    LIGHT("Light"),
    DARK("Dark")
}

enum class CurrencyOption(val code: String, val symbol: String, val label: String) {
    INR("INR", "₹", "Indian Rupee (₹)"),
    USD("USD", "$", "US Dollar ($)"),
    EUR("EUR", "€", "Euro (€)"),
    GBP("GBP", "£", "British Pound (£)");

    companion object {
        fun fromCode(code: String): CurrencyOption =
            entries.firstOrNull { it.code.equals(code, ignoreCase = true) } ?: INR
    }
}

object DefaultCategories {
    const val INVESTMENTS_CATEGORY = "Investments"

    val outflowCategories = listOf(
        "Food & Dining",
        "Groceries",
        "Coffee & Cafes",
        "Transport",
        "Fuel",
        "Shopping",
        "Bills & Utilities",
        "Rent",
        "Subscriptions",
        INVESTMENTS_CATEGORY,
        "Health",
        "Travel",
        "Entertainment",
        "Education",
        "Personal Care",
        "Other Expense"
    )

    val inflowCategories = listOf(
        "Salary",
        "Freelance",
        "Business",
        "Interest",
        "Cashback",
        "Refund",
        "Gift",
        "Other Income"
    )

    val transferCategories = listOf(
        "Self Transfer",
        "Card Bill Payment",
        "Wallet Top-up",
        "Savings Move"
    )

    fun isInvestmentCategory(category: String): Boolean {
        val c = category.trim()
        return c.equals(INVESTMENTS_CATEGORY, ignoreCase = true) ||
            c.equals("Investment", ignoreCase = true)
    }

    fun isInvestment(kind: TransactionKind, category: String): Boolean =
        kind == TransactionKind.INVESTMENT || isInvestmentCategory(category)

    fun forDirection(direction: TransactionDirection): List<String> = when (direction) {
        TransactionDirection.OUTFLOW -> outflowCategories
        TransactionDirection.INFLOW -> inflowCategories
        TransactionDirection.TRANSFER -> transferCategories
    }
}

data class SplitParticipant(
    val name: String,
    val shareMinorUnits: Long,
    val isPaid: Boolean = false
)

data class ParsedCandidate(
    val counterparty: String,
    val amountMinorUnits: Long?,
    val candidateAmountsMinorUnits: List<Long> = emptyList(),
    val amountLabels: Map<Long, String> = emptyMap(),
    val direction: TransactionDirection,
    val kind: TransactionKind,
    val status: TransactionStatus,
    val category: String,
    val dateMillis: Long?, // Strictly nullable: never fabricated if unstated
    val confidence: ParseConfidence,
    val rawText: String,
    val source: TransactionSource,
    val notes: String? = null,
    val cardLastFour: String? = null
)
