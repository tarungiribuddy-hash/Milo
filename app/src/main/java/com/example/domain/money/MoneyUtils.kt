package com.example.domain.money

import com.example.domain.model.CurrencyOption
import java.math.BigDecimal
import java.math.RoundingMode
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

object MoneyUtils {
    private val HUNDRED = BigDecimal(100)
    private val currencyLabelRegex = Regex("(?i)\\b(rs\\.?|inr|usd|eur|gbp)\\b")

    private val yearMonthFmt = ThreadLocal.withInitial { SimpleDateFormat("yyyy-MM", Locale.US) }
    private val dayKeyFmt = ThreadLocal.withInitial { SimpleDateFormat("yyyy-MM-dd", Locale.US) }
    private val monthLabelFmt = ThreadLocal.withInitial { SimpleDateFormat("MMMM yyyy", Locale.getDefault()) }
    private val dateLabelFmt = ThreadLocal.withInitial { SimpleDateFormat("dd MMM yyyy", Locale.getDefault()) }
    private val dateTimeLabelFmt = ThreadLocal.withInitial { SimpleDateFormat("dd MMM yyyy, hh:mm a", Locale.getDefault()) }
    private val dayHeaderFmt = ThreadLocal.withInitial { SimpleDateFormat("EEE, dd MMM yyyy", Locale.getDefault()) }

    /** Parses user or OCR text decimal string into exact minor units (paise/cents) without Float/Double loss. */
    fun parseToMinorUnits(raw: String): Long? {
        val cleaned = raw
            .replace(",", "")
            .replace("₹", "")
            .replace("$", "")
            .replace("€", "")
            .replace("£", "")
            .replace(currencyLabelRegex, "")
            .trim()
        if (cleaned.isEmpty()) return null
        return try {
            val bd = BigDecimal(cleaned).setScale(2, RoundingMode.HALF_UP)
            if (bd <= BigDecimal.ZERO) return null
            bd.multiply(HUNDRED).longValueExact()
        } catch (_: Exception) {
            null
        }
    }

    /** Formats minor units to exact currency string, e.g. ₹1,250.00 or -₹200.00 */
    fun format(
        minorUnits: Long,
        currencyCode: String = "INR",
        showDecimalsWhenWhole: Boolean = false,
        showSign: Boolean = false
    ): String {
        val currency = CurrencyOption.fromCode(currencyCode)
        val isNegative = minorUnits < 0
        val absMinor = if (minorUnits == Long.MIN_VALUE) Long.MAX_VALUE else kotlin.math.abs(minorUnits)
        val decimal = BigDecimal.valueOf(absMinor).divide(HUNDRED, 2, RoundingMode.HALF_UP)
        val hasFraction = absMinor % 100L != 0L

        val formattedNumber = if (currency == CurrencyOption.INR) {
            formatIndianGrouping(decimal, hasFraction || showDecimalsWhenWhole)
        } else {
            val pattern = if (hasFraction || showDecimalsWhenWhole) "#,##0.00" else "#,##0"
            DecimalFormat(pattern, DecimalFormatSymbols(Locale.US)).format(decimal)
        }

        val sign = when {
            isNegative -> "-"
            showSign && minorUnits > 0 -> "+"
            else -> ""
        }
        return "$sign${currency.symbol}$formattedNumber"
    }

    private fun formatIndianGrouping(amount: BigDecimal, showDecimals: Boolean): String {
        val scaled = amount.setScale(2, RoundingMode.HALF_UP).toPlainString()
        val parts = scaled.split(".")
        val intPart = parts[0]
        val fracPart = parts.getOrElse(1) { "00" }
        val groupedInt = if (intPart.length <= 3) {
            intPart
        } else {
            val lastThree = intPart.takeLast(3)
            val rest = intPart.dropLast(3)
            val sb = StringBuilder(rest.length + rest.length / 2 + 4)
            var count = 0
            for (i in rest.length - 1 downTo 0) {
                sb.append(rest[i])
                count++
                if (count % 2 == 0 && i != 0) sb.append(',')
            }
            sb.reverse().append(',').append(lastThree).toString()
        }
        return if (showDecimals) "$groupedInt.$fracPart" else groupedInt
    }

    fun toPlainDecimalInput(minorUnits: Long?): String {
        if (minorUnits == null || minorUnits <= 0L) return ""
        val bd = BigDecimal.valueOf(minorUnits).divide(HUNDRED, 2, RoundingMode.HALF_UP)
        return if (minorUnits % 100L == 0L) {
            bd.toBigInteger().toString()
        } else {
            bd.toPlainString()
        }
    }

    fun currentYearMonth(timeMillis: Long = System.currentTimeMillis()): String =
        yearMonthFmt.get()!!.format(Date(timeMillis))

    fun dayKeyOf(timeMillis: Long): String =
        dayKeyFmt.get()!!.format(Date(timeMillis))

    fun formatMonthLabel(yearMonth: String): String {
        return try {
            val date = yearMonthFmt.get()!!.parse(yearMonth) ?: return yearMonth
            monthLabelFmt.get()!!.format(date)
        } catch (_: Exception) {
            yearMonth
        }
    }

    fun shiftYearMonth(yearMonth: String, deltaMonths: Int): String {
        val parser = yearMonthFmt.get()!!
        val cal = Calendar.getInstance()
        cal.time = parser.parse(yearMonth) ?: Date()
        cal.add(Calendar.MONTH, deltaMonths)
        return parser.format(cal.time)
    }

    fun formatDateLabel(millis: Long?): String {
        if (millis == null) return "Date not stated"
        return dateLabelFmt.get()!!.format(Date(millis))
    }

    fun formatDateTimeLabel(millis: Long?): String {
        if (millis == null) return "Date not stated"
        return dateTimeLabelFmt.get()!!.format(Date(millis))
    }

    fun formatDayHeader(millis: Long?): String {
        if (millis == null) return "Date Unset"
        val now = Calendar.getInstance()
        val target = Calendar.getInstance().apply { timeInMillis = millis }
        return when {
            now.get(Calendar.YEAR) == target.get(Calendar.YEAR) &&
                now.get(Calendar.DAY_OF_YEAR) == target.get(Calendar.DAY_OF_YEAR) -> "Today"
            now.get(Calendar.YEAR) == target.get(Calendar.YEAR) &&
                now.get(Calendar.DAY_OF_YEAR) - 1 == target.get(Calendar.DAY_OF_YEAR) -> "Yesterday"
            else -> dayHeaderFmt.get()!!.format(Date(millis))
        }
    }

    fun yearMonthOf(millis: Long): String = yearMonthFmt.get()!!.format(Date(millis))
}
