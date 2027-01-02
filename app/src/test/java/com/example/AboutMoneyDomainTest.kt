package com.example

import com.example.data.local.TransactionEntity
import com.example.domain.calc.FinanceCalculator
import com.example.domain.model.TransactionDirection
import com.example.domain.model.TransactionKind
import com.example.domain.model.TransactionStatus
import com.example.domain.money.MoneyUtils
import com.example.domain.parser.DuplicateDetector
import com.example.domain.parser.TransactionParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AboutMoneyDomainTest {

    @Test
    fun voiceParser_sampleCoffee_leavesDateNull() {
        val parsed = TransactionParser.parseVoice("200 on coffee")
        assertEquals(20000L, parsed.amountMinorUnits)
        assertEquals("Coffee", parsed.counterparty)
        assertEquals(TransactionDirection.OUTFLOW, parsed.direction)
        assertEquals("Coffee & Cafes", parsed.category)
        assertNull("Voice parser must never fabricate an unstated date", parsed.dateMillis)
    }

    @Test
    fun voiceParser_explicitToday_populatesDate() {
        val parsed = TransactionParser.parseVoice("spent 450 on groceries today")
        assertEquals(45000L, parsed.amountMinorUnits)
        assertEquals("Groceries", parsed.category)
        assertNotNull(parsed.dateMillis)
    }

    @Test
    fun upiParser_sentAndFailedStatus() {
        val ok = TransactionParser.parseUpiOrAlertText("Paid Rs 450.50 to Swiggy via UPI. Payment successful.")
        assertEquals(45050L, ok.amountMinorUnits)
        assertEquals(TransactionStatus.SUCCESS, ok.status)
        assertEquals(TransactionDirection.OUTFLOW, ok.direction)

        val fail = TransactionParser.parseUpiOrAlertText("Payment failed for Rs 999 to Amazon")
        assertEquals(99900L, fail.amountMinorUnits)
        assertEquals(TransactionStatus.FAILED, fail.status)
    }

    @Test
    fun bankCardSms_iciciAmazonPay_parsesExactAmountMerchantDateCardAndIgnoresLimit() {
        val sms = "INR 504.00 spent using ICICI Bank Card XX2006 on 30-Dec-26 on AMAZON PAY IN E. Avl Limit: INR 1,05,901.00. If not you, call 1800 2662/SMS BLOCK 2006 to 9215676766."
        val parsed = TransactionParser.parseUpiOrAlertText(sms)
        assertEquals(50400L, parsed.amountMinorUnits)
        assertEquals(listOf(50400L), parsed.candidateAmountsMinorUnits)
        assertEquals("AMAZON PAY IN E", parsed.counterparty)
        assertEquals("2006", parsed.cardLastFour)
        assertEquals(TransactionDirection.OUTFLOW, parsed.direction)
        assertEquals(TransactionStatus.SUCCESS, parsed.status)
        assertEquals("Shopping", parsed.category)
        assertEquals(com.example.domain.model.ParseConfidence.HIGH, parsed.confidence)
        assertNotNull(parsed.dateMillis)
        assertEquals("2026-12", MoneyUtils.yearMonthOf(parsed.dateMillis!!))
    }

    @Test
    fun bankCardSms_balanceFirstAndHdfcUpiInfo_handlesCorrectly() {
        val balFirst = "Avl Bal: INR 45,000.00. INR 1,250.00 debited from A/c XX4321 on 05/12/2026. Info: UPI/612345678/BLUE TOKAI. If not you, call 18001234."
        val parsedBal = TransactionParser.parseUpiOrAlertText(balFirst)
        assertEquals(125000L, parsedBal.amountMinorUnits)
        assertEquals("BLUE TOKAI", parsedBal.counterparty)
        assertEquals("4321", parsedBal.cardLastFour)
        assertEquals(TransactionDirection.OUTFLOW, parsedBal.direction)
        assertEquals("Coffee & Cafes", parsedBal.category)

        val credited = "Your A/c XX9876 is credited with Rs. 15,000.00 on 28-Dec-26 by ACME CORP. Avl Bal Rs. 55,000.00."
        val parsedCr = TransactionParser.parseUpiOrAlertText(credited)
        assertEquals(1500000L, parsedCr.amountMinorUnits)
        assertEquals("ACME CORP", parsedCr.counterparty)
        assertEquals("9876", parsedCr.cardLastFour)
        assertEquals(TransactionDirection.INFLOW, parsedCr.direction)
        assertEquals(TransactionStatus.SUCCESS, parsedCr.status)
    }

    @Test
    fun listenerFilter_rejectsOtpAndCollectRequests_acceptsCardSpend() {
        val otp = "482910 is your OTP for INR 504.00 transaction on ICICI Card XX2006. Do not share."
        assertFalse(com.example.integrations.upi.UpiNotificationListenerService.looksLikeFinancialAlert(otp))

        val collect = "Rahul has requested money of Rs 500 on UPI. Approve collect request."
        assertFalse(com.example.integrations.upi.UpiNotificationListenerService.looksLikeFinancialAlert(collect))

        val card = "INR 504.00 spent using ICICI Bank Card XX2006 on 30-Dec-26 on AMAZON PAY IN E. Avl Limit: INR 1,05,901.00."
        assertTrue(com.example.integrations.upi.UpiNotificationListenerService.looksLikeFinancialAlert(card))
    }

    @Test
    fun receiptOcr_prefersGrandTotalOverSubtotalAndTax() {
        val receipt = """
            Blue Tokai Coffee
            Subtotal 400.00
            CGST 36.00
            SGST 36.00
            Grand Total 472.00
        """.trimIndent()
        val parsed = TransactionParser.parseReceiptOcr(receipt)
        assertEquals(47200L, parsed.amountMinorUnits)
        assertEquals("Blue Tokai Coffee", parsed.counterparty)
        assertTrue(parsed.candidateAmountsMinorUnits.contains(40000L))
        assertEquals("Total Payable", parsed.amountLabels[47200L])
    }

    @Test
    fun accountingRules_excludeFailedDraftsAndSeparateRefundsCashbackTransfers() {
        val txns = listOf(
            TransactionEntity(counterparty = "Employer", amountMinorUnits = 5000000L, direction = TransactionDirection.INFLOW, kind = TransactionKind.SALARY, category = "Salary", status = TransactionStatus.SUCCESS),
            TransactionEntity(counterparty = "Grocer", amountMinorUnits = 200000L, direction = TransactionDirection.OUTFLOW, kind = TransactionKind.EXPENSE, category = "Groceries", status = TransactionStatus.SUCCESS),
            TransactionEntity(counterparty = "Bad Pay", amountMinorUnits = 90000L, direction = TransactionDirection.OUTFLOW, kind = TransactionKind.PAYMENT, category = "Shopping", status = TransactionStatus.FAILED),
            TransactionEntity(counterparty = "Draft Alert", amountMinorUnits = 10000L, direction = TransactionDirection.OUTFLOW, kind = TransactionKind.EXPENSE, category = "Food & Dining", isDraft = true),
            TransactionEntity(counterparty = "Store Refund", amountMinorUnits = 50000L, direction = TransactionDirection.INFLOW, kind = TransactionKind.REFUND, category = "Refund", status = TransactionStatus.SUCCESS),
            TransactionEntity(counterparty = "Card CB", amountMinorUnits = 10000L, direction = TransactionDirection.INFLOW, kind = TransactionKind.CASHBACK, category = "Cashback", status = TransactionStatus.SUCCESS),
            TransactionEntity(counterparty = "Own Bank", amountMinorUnits = 1000000L, direction = TransactionDirection.TRANSFER, kind = TransactionKind.TRANSFER, category = "Self Transfer", status = TransactionStatus.SUCCESS)
        )
        val s = FinanceCalculator.summarize(txns, yearMonthFilter = null)
        assertEquals(5000000L, s.incomeMinorUnits)
        assertEquals(10000L, s.cashbackMinorUnits)
        assertEquals(50000L, s.refundsMinorUnits)
        assertEquals(150000L, s.netOutflowMinorUnits) // 2000 - 500 refund
        assertEquals(1000000L, s.transfersMinorUnits)
        assertEquals(1, s.failedExcludedCount)
        assertEquals(1, s.draftExcludedCount)
    }

    @Test
    fun equalSplit_distributesRemainderExactly() {
        val shares = FinanceCalculator.computeEqualSplit(10000L, 3)
        assertEquals(listOf(3334L, 3333L, 3333L), shares)
        assertEquals(10000L, shares.sum())
    }

    @Test
    fun duplicateDetector_catchesMatchingHashAndWindow() {
        val h1 = DuplicateDetector.hashText("Paid Rs 200 to Cafe")
        val h2 = DuplicateDetector.hashText("  paid   rs 200 to cafe ")
        assertEquals(h1, h2)
        assertTrue(
            DuplicateDetector.isLikelyDuplicate(
                existingHash = null,
                existingAmount = 20000L,
                existingCounterparty = "Swiggy Instamart",
                existingDateMillis = 1_000_000L,
                newHash = "different",
                newAmount = 20000L,
                newCounterparty = "Swiggy",
                newDateMillis = 1_120_000L
            )
        )
        assertFalse(
            DuplicateDetector.isLikelyDuplicate(
                existingHash = null,
                existingAmount = 20000L,
                existingCounterparty = "Swiggy",
                existingDateMillis = 1_000_000L,
                newHash = "different",
                newAmount = 20000L,
                newCounterparty = "Swiggy",
                newDateMillis = 3_500_000L // >30 min apart
            )
        )
    }

    @Test
    fun duplicateDetector_stripsCarrierPrefixesMatchesRefIdAndCardEcho() {
        val hPlain = DuplicateDetector.hashText("INR 504.00 spent using ICICI Bank Card XX2006 on AMAZON PAY IN E.")
        val hWrappedCount = DuplicateDetector.hashText("2 new messages — INR 504.00 spent using ICICI Bank Card XX2006 on AMAZON PAY IN E.")
        val hWrappedSender = DuplicateDetector.hashText("VM-ICICIB — INR 504.00 spent using ICICI Bank Card XX2006 on AMAZON PAY IN E.")
        assertEquals(hPlain, hWrappedCount)
        assertEquals(hPlain, hWrappedSender)

        val ref1 = DuplicateDetector.extractReferenceId("Paid Rs 500 to Cafe. UPI Ref No: 412345678901.")
        val ref2 = DuplicateDetector.extractReferenceId("Debited Rs 500. Info: UPI/412345678901/CAFE")
        assertEquals("412345678901", ref1)
        assertEquals("412345678901", ref2)
        val packed1 = DuplicateDetector.packSourceReference("hashA", ref1)
        val packed2 = DuplicateDetector.packSourceReference("hashB", ref2)
        assertTrue(
            DuplicateDetector.isLikelyDuplicate(
                existingHash = packed1,
                existingAmount = 50000L,
                existingCounterparty = "Cafe A",
                existingDateMillis = 1_000_000L,
                newHash = packed2,
                newAmount = 50000L,
                newCounterparty = "Different Label",
                newDateMillis = 9_000_000L
            )
        )

        // Same card last 4 + exact amount + same direction within 10 min deduplicates SMS + bank push echo
        assertTrue(
            DuplicateDetector.isLikelyDuplicate(
                existingHash = "hash1",
                existingAmount = 50400L,
                existingCounterparty = "AMAZON PAY IN E",
                existingDateMillis = 1_000_000L,
                newHash = "hash2",
                newAmount = 50400L,
                newCounterparty = "Amazon India",
                newDateMillis = 1_400_000L,
                existingDirection = "OUTFLOW",
                newDirection = "OUTFLOW",
                existingCardLastFour = "2006",
                newCardLastFour = "2006"
            )
        )
    }

    @Test
    fun moneyUtils_indianGroupingAndDecimalSafety() {
        assertEquals(12345675L, MoneyUtils.parseToMinorUnits("₹1,23,456.75"))
        assertEquals("₹1,23,456.75", MoneyUtils.format(12345675L, "INR"))
        assertEquals("₹200", MoneyUtils.format(20000L, "INR"))
    }

    @Test
    fun csvEscape_neutralizesFormulaInjection() {
        assertEquals("\"'=cmd|' /C calc'!A0\"", com.example.data.repository.FinanceRepository.escapeCsvCell("=cmd|' /C calc'!A0"))
        assertEquals("\"'+SUM(A1:A2)\"", com.example.data.repository.FinanceRepository.escapeCsvCell("+SUM(A1:A2)"))
        assertEquals("\"'@IMPORTXML\"", com.example.data.repository.FinanceRepository.escapeCsvCell("@IMPORTXML"))
        assertEquals("\"Coffee \"\"Large\"\"\"", com.example.data.repository.FinanceRepository.escapeCsvCell("Coffee \"Large\""))
    }

    @Test
    fun redactSensitiveAlertDetails_masksLimitsAndLongIds() {
        val raw = "INR 504.00 spent using ICICI Bank Card XX2006 on AMAZON. Avl Limit: INR 1,05,901.00. SMS BLOCK 2006 to 9215676766."
        val redacted = com.example.data.repository.FinanceRepository.redactSensitiveAlertDetails(raw)
        assertFalse(redacted.contains("1,05,901.00"))
        assertFalse(redacted.contains("9215676766"))
        assertTrue(redacted.contains("[REDACTED]"))
        assertTrue(redacted.contains("504.00"))
    }

    @Test
    fun trustedPackageFilter_blocksChatAppsAndAllowsSmsAndBanks() {
        assertFalse(com.example.integrations.upi.UpiNotificationListenerService.isTrustedSourcePackage("com.whatsapp"))
        assertFalse(com.example.integrations.upi.UpiNotificationListenerService.isTrustedSourcePackage("org.telegram.messenger"))
        assertTrue(com.example.integrations.upi.UpiNotificationListenerService.isTrustedSourcePackage("com.google.android.apps.messaging"))
        assertTrue(com.example.integrations.upi.UpiNotificationListenerService.isTrustedSourcePackage("com.icicibank.mobileapp"))
        assertTrue(com.example.integrations.upi.UpiNotificationListenerService.isTrustedSourcePackage("com.google.android.apps.nbu.paisa.user"))
    }

    @Test
    fun accountingRules_excludeMixedCurrencyEntries() {
        val txns = listOf(
            TransactionEntity(counterparty = "Local Cafe", amountMinorUnits = 20000L, currency = "INR", direction = TransactionDirection.OUTFLOW, kind = TransactionKind.EXPENSE, category = "Coffee & Cafes"),
            TransactionEntity(counterparty = "US SaaS", amountMinorUnits = 1500L, currency = "USD", direction = TransactionDirection.OUTFLOW, kind = TransactionKind.EXPENSE, category = "Subscriptions")
        )
        val summary = FinanceCalculator.summarize(txns, yearMonthFilter = null, activeCurrency = "INR")
        assertEquals(20000L, summary.netOutflowMinorUnits)
        assertEquals(1, summary.otherCurrencyExcludedCount)
    }

    @Test
    fun financeCalculator_summarizeRange_handlesWeekAndYearBounds() {
        val cal = java.util.Calendar.getInstance()
        cal.set(2026, java.util.Calendar.DECEMBER, 30, 12, 0, 0)
        cal.set(java.util.Calendar.MILLISECOND, 0)
        val dec30 = cal.timeInMillis

        cal.set(2026, java.util.Calendar.DECEMBER, 1, 12, 0, 0)
        val dec1 = cal.timeInMillis

        cal.set(2025, java.util.Calendar.DECEMBER, 31, 12, 0, 0)
        val prevYear = cal.timeInMillis

        val txns = listOf(
            TransactionEntity(counterparty = "Amazon", amountMinorUnits = 50400L, currency = "INR", transactionDateMillis = dec30, direction = TransactionDirection.OUTFLOW, kind = TransactionKind.EXPENSE, category = "Shopping"),
            TransactionEntity(counterparty = "Grocer", amountMinorUnits = 100000L, currency = "INR", transactionDateMillis = dec1, direction = TransactionDirection.OUTFLOW, kind = TransactionKind.EXPENSE, category = "Groceries"),
            TransactionEntity(counterparty = "Old Trip", amountMinorUnits = 250000L, currency = "INR", transactionDateMillis = prevYear, direction = TransactionDirection.OUTFLOW, kind = TransactionKind.EXPENSE, category = "Travel")
        )

        val (wStart, wEnd) = com.example.integrations.notifications.ReportNotificationHelper.weekBoundsMillis(dec30)
        val weekSummary = FinanceCalculator.summarizeRange(txns, wStart, wEnd, activeCurrency = "INR")
        assertEquals(50400L, weekSummary.netOutflowMinorUnits)

        val (yStart, yEnd) = com.example.integrations.notifications.ReportNotificationHelper.yearBoundsMillis(dec30)
        val yearSummary = FinanceCalculator.summarizeRange(txns, yStart, yEnd, activeCurrency = "INR")
        assertEquals(150400L, yearSummary.netOutflowMinorUnits)
    }

    @Test
    fun reportScheduler_computesFutureSundayMonthEndAndYearEndTriggers() {
        val cal = java.util.Calendar.getInstance()
        cal.set(2026, java.util.Calendar.DECEMBER, 30, 10, 0, 0)
        cal.set(java.util.Calendar.MILLISECOND, 0)
        val now = cal.timeInMillis

        val nextWeek = com.example.integrations.notifications.ReportNotificationHelper.nextTriggerMillis(
            com.example.integrations.notifications.ReportPeriod.WEEK, now
        )
        val nextMonth = com.example.integrations.notifications.ReportNotificationHelper.nextTriggerMillis(
            com.example.integrations.notifications.ReportPeriod.MONTH, now
        )
        val nextYear = com.example.integrations.notifications.ReportNotificationHelper.nextTriggerMillis(
            com.example.integrations.notifications.ReportPeriod.YEAR, now
        )

        assertTrue(nextWeek > now)
        assertTrue(nextMonth > now)
        assertTrue(nextYear > now)

        val monthCal = java.util.Calendar.getInstance().apply { timeInMillis = nextMonth }
        assertEquals(31, monthCal.get(java.util.Calendar.DAY_OF_MONTH))
        assertEquals(java.util.Calendar.DECEMBER, monthCal.get(java.util.Calendar.MONTH))

        val weekCal = java.util.Calendar.getInstance().apply { timeInMillis = nextWeek }
        assertEquals(java.util.Calendar.SUNDAY, weekCal.get(java.util.Calendar.DAY_OF_WEEK))
    }

    @Test
    fun realScreenshotSms_allFormatsParseAndFilterCorrectly() {
        // 1. HDFC Bank A/C *6479 UPI (Zepto)
        val hdfcUpi = """
            Sent Rs.117.00
            From HDFC Bank A/C *6479
            To Zepto
            On 24/12/26
            Ref 672410233597
            Not You?
            Call 18002586161/SMS BLOCK UPI to 7308080808
        """.trimIndent()
        val p1 = TransactionParser.parseUpiOrAlertText(hdfcUpi)
        assertEquals(11700L, p1.amountMinorUnits)
        assertEquals("Zepto", p1.counterparty)
        assertEquals("6479", p1.cardLastFour)
        assertEquals("Groceries", p1.category)
        assertEquals("672410233597", DuplicateDetector.extractReferenceId(hdfcUpi))
        assertEquals("2026-12", MoneyUtils.yearMonthOf(p1.dateMillis!!))

        // 2. HDFC Bank A/C *6479 multiline name
        val hdfcMulti = """
            Sent Rs.15.00
            From HDFC Bank A/C *6479
            To MR SARAVANAMOORTHY
            MUNIRA
            On 25/12/26
            Ref 008897533028
            Not You?
            Call 18002586161/SMS BLOCK UPI to 7308080808
        """.trimIndent()
        val p2 = TransactionParser.parseUpiOrAlertText(hdfcMulti)
        assertEquals(1500L, p2.amountMinorUnits)
        assertEquals("6479", p2.cardLastFour)
        assertEquals("MR SARAVANAMOORTHY MUNIRA", p2.counterparty)

        // 3. ICICI Bank Card XX2006
        val icici = "INR 733.00 spent using ICICI Bank Card XX2006 on 25-Dec-26 on AMAZON PAY IN E. Avl Limit: INR 1,06,405.00. If not you, call 1800 2662/SMS BLOCK 2006 to 9215676766."
        val p3 = TransactionParser.parseUpiOrAlertText(icici)
        assertEquals(73300L, p3.amountMinorUnits)
        assertEquals("2006", p3.cardLastFour)
        assertEquals("AMAZON PAY IN E", p3.counterparty)
        assertEquals("Shopping", p3.category)

        // 4. SBI UPI A/C X2414 (no currency symbol + compact date 24Dec26 + Refno)
        val sbi = "Dear UPI user A/C X2414 debited by 6610.62 on date 24Dec26 trf to Agodacom Refno 008882553246 If not u? call-1800111109 for other services-18001234-SBI"
        val p4 = TransactionParser.parseUpiOrAlertText(sbi)
        assertEquals(661062L, p4.amountMinorUnits)
        assertEquals("2414", p4.cardLastFour)
        assertEquals("Agodacom", p4.counterparty)
        assertEquals("Travel", p4.category)
        assertEquals("008882553246", DuplicateDetector.extractReferenceId(sbi))
        assertEquals("2026-12", MoneyUtils.yearMonthOf(p4.dateMillis!!))

        // 5. SBI UPI-Mandate cancelled must be rejected
        val mandateCancelled = "Your UPI-Mandate is successfully cancelled towards AWS India for 15000.00 from A/c No.XXXXXX2414. UMN:d3e6701c41ae44d9b7dad486be76d01f@axisb -SBI"
        assertFalse(com.example.integrations.upi.UpiNotificationListenerService.looksLikeFinancialAlert(mandateCancelled))

        // 6. HDFC Bank Card x3386 (single x + timestamp + .Not U?)
        val hdfcCard = "Rs.1233 spent on HDFC Bank Card x3386 at CALIFORNIA BURRITO on 2024-07-15:22:54:36.Not U? To Block & Reissue Call 18002586161/SMS BLOCK CC 3386 to 7308080808"
        val p6 = TransactionParser.parseUpiOrAlertText(hdfcCard)
        assertEquals(123300L, p6.amountMinorUnits)
        assertEquals("3386", p6.cardLastFour)
        assertEquals("CALIFORNIA BURRITO", p6.counterparty)
        assertEquals("Food & Dining", p6.category)
        assertEquals("2024-07", MoneyUtils.yearMonthOf(p6.dateMillis!!))
    }

    @Test
    fun creditAlertVpaSms_and_gpaySentYouNotification_parseAndDeduplicateProperly() {
        val sms = """
            Credit Alert!
            Rs.10.00 credited to HDFC Bank A/c XX6479 on 30-12-26 from VPA *ha95@okaxis (UPI 291501650112)
        """.trimIndent()
        val liveSmsTime = java.util.Calendar.getInstance().apply {
            set(2026, java.util.Calendar.DECEMBER, 30, 20, 50, 10)
            set(java.util.Calendar.MILLISECOND, 0)
        }.timeInMillis

        val parsedSms = TransactionParser.parseUpiOrAlertText(
            rawText = sms,
            notificationTimestampMillis = liveSmsTime
        )
        assertEquals(1000L, parsedSms.amountMinorUnits)
        assertEquals(TransactionDirection.INFLOW, parsedSms.direction)
        assertEquals(TransactionStatus.SUCCESS, parsedSms.status)
        assertEquals("6479", parsedSms.cardLastFour)
        assertEquals("*ha95@okaxis", parsedSms.counterparty)
        assertEquals("291501650112", DuplicateDetector.extractReferenceId(sms))
        assertEquals(liveSmsTime, parsedSms.dateMillis)

        // Google Pay notification without currency symbol and with "tap to check" CTA tail
        val gpayNoSymbol = "Katta Sirisha sent you 10 — HDFC bank account has been successfully credited tap to check"
        val liveGpayTime = liveSmsTime - 8_000L
        val parsedGpay = TransactionParser.parseUpiOrAlertText(
            rawText = gpayNoSymbol,
            notificationTimestampMillis = liveGpayTime
        )
        assertEquals(1000L, parsedGpay.amountMinorUnits)
        assertEquals(TransactionDirection.INFLOW, parsedGpay.direction)
        assertEquals(TransactionStatus.SUCCESS, parsedGpay.status)
        assertEquals("Katta Sirisha", parsedGpay.counterparty)
        assertNull(parsedGpay.cardLastFour)

        // Cross-app echo between GPay push (no cardLastFour) and HDFC Bank SMS (cardLastFour 6479) within 3 min
        assertTrue(
            DuplicateDetector.isLikelyDuplicate(
                existingHash = "gpay_hash",
                existingAmount = parsedGpay.amountMinorUnits!!,
                existingCounterparty = parsedGpay.counterparty,
                existingDateMillis = parsedGpay.dateMillis,
                newHash = "sms_hash",
                newAmount = parsedSms.amountMinorUnits,
                newCounterparty = parsedSms.counterparty,
                newDateMillis = parsedSms.dateMillis,
                existingDirection = parsedGpay.direction.name,
                newDirection = parsedSms.direction.name,
                existingCardLastFour = parsedGpay.cardLastFour,
                newCardLastFour = parsedSms.cardLastFour,
                existingSource = "UPI_NOTIFICATION",
                newSource = "UPI_NOTIFICATION"
            )
        )
    }

    @Test
    fun dec31HdfcSms_parsesDistinctFromDec25AndCustomSmsTrustWorks() {
        val dec25Sms = """
            Sent Rs.15.00
            From HDFC Bank A/C *6479
            To MR SARAVANAMOORTHY
            MUNIRA
            On 25/12/26
            Ref 008897533028
            Not You?
            Call 18002586161/SMS BLOCK UPI to 7308080808
        """.trimIndent()
        val dec31Sms = """
            Sent Rs.15.00
            From HDFC Bank A/C *6479
            To MR SARAVANAMOORTHY MUNIRA
            On 31/12/26
            Ref 673119151446
            Not You?
            Call 18002586161/SMS BLOCK UPI to 7308080808
        """.trimIndent()

        val p25 = TransactionParser.parseUpiOrAlertText(dec25Sms)
        val p31 = TransactionParser.parseUpiOrAlertText(dec31Sms)

        assertEquals(1500L, p31.amountMinorUnits)
        assertEquals("6479", p31.cardLastFour)
        assertEquals("MR SARAVANAMOORTHY MUNIRA", p31.counterparty)
        assertEquals("2026-12", MoneyUtils.yearMonthOf(p31.dateMillis!!))
        val ref25 = DuplicateDetector.extractReferenceId(dec25Sms)
        val ref31 = DuplicateDetector.extractReferenceId(dec31Sms)
        assertEquals("673119151446", ref31)

        assertFalse(
            DuplicateDetector.isLikelyDuplicate(
                existingHash = DuplicateDetector.packSourceReference(DuplicateDetector.hashText(dec25Sms), ref25),
                existingAmount = p25.amountMinorUnits!!,
                existingCounterparty = p25.counterparty,
                existingDateMillis = p25.dateMillis,
                newHash = DuplicateDetector.packSourceReference(DuplicateDetector.hashText(dec31Sms), ref31),
                newAmount = p31.amountMinorUnits,
                newCounterparty = p31.counterparty,
                newDateMillis = p31.dateMillis,
                existingDirection = p25.direction.name,
                newDirection = p31.direction.name,
                existingCardLastFour = p25.cardLastFour,
                newCardLastFour = p31.cardLastFour
            )
        )

        val customPkg = "com.custom.mymsgs"
        assertFalse(com.example.integrations.upi.UpiNotificationListenerService.isTrustedSourcePackage(customPkg))
        assertFalse(com.example.integrations.upi.UpiNotificationListenerService.isSmsPackage(customPkg))

        assertTrue(
            com.example.integrations.upi.UpiNotificationListenerService.isTrustedSourcePackage(
                packageName = customPkg,
                defaultSmsPackage = customPkg
            )
        )
        assertTrue(
            com.example.integrations.upi.UpiNotificationListenerService.isSmsPackage(
                packageName = customPkg,
                defaultSmsPackage = customPkg
            )
        )
        assertTrue(
            com.example.integrations.upi.UpiNotificationListenerService.isTrustedSourcePackage(
                packageName = customPkg,
                customTrustedPackages = setOf(customPkg)
            )
        )
        assertTrue(
            com.example.integrations.upi.UpiNotificationListenerService.isSmsPackage(
                packageName = customPkg,
                customTrustedPackages = setOf(customPkg)
            )
        )
        // Chat apps stay blocked even if passed in customTrustedPackages
        assertFalse(
            com.example.integrations.upi.UpiNotificationListenerService.isTrustedSourcePackage(
                packageName = "com.whatsapp",
                customTrustedPackages = setOf("com.whatsapp")
            )
        )
    }

    @Test
    fun rewardWrappedPurchaseNotification_parsesAsOutflowMerchantAndDeduplicates() {
        val now = 1_767_160_000_000L
        val rewardNotif = "Good news! You've earned a reward. Your payment of ₹363.72 for your purchase on BookMyShow was successfully completed. Click here to claim your reward"

        assertTrue(com.example.integrations.upi.UpiNotificationListenerService.looksLikeFinancialAlert(rewardNotif))
        val parsed = TransactionParser.parseUpiOrAlertText(
            rawText = rewardNotif,
            notificationTimestampMillis = now
        )
        assertEquals(36372L, parsed.amountMinorUnits)
        assertEquals(TransactionDirection.OUTFLOW, parsed.direction)
        assertEquals(TransactionKind.EXPENSE, parsed.kind)
        assertEquals(TransactionStatus.SUCCESS, parsed.status)
        assertEquals("BookMyShow", parsed.counterparty)
        assertEquals("Entertainment", parsed.category)

        // Also handles variant without punctuation after "earned a reward"
        val noPunct = "good news you've earned a reward your payment of ₹363.72 for your purchase on bookmyshow was successfully completed. click here to claim your reward"
        val parsedNoPunct = TransactionParser.parseUpiOrAlertText(noPunct, notificationTimestampMillis = now)
        assertEquals(36372L, parsedNoPunct.amountMinorUnits)
        assertEquals(TransactionDirection.OUTFLOW, parsedNoPunct.direction)
        assertEquals("bookmyshow", parsedNoPunct.counterparty)
        assertEquals("Entertainment", parsedNoPunct.category)

        // Deduplicates cleanly against the corresponding bank debit SMS
        assertTrue(
            DuplicateDetector.isLikelyDuplicate(
                existingHash = "sms_hash",
                existingAmount = 36372L,
                existingCounterparty = "BookMyShow",
                existingDateMillis = now - 15_000L,
                newHash = DuplicateDetector.hashText(rewardNotif),
                newAmount = parsed.amountMinorUnits,
                newCounterparty = parsed.counterparty,
                newDateMillis = parsed.dateMillis,
                existingDirection = TransactionDirection.OUTFLOW.name,
                newDirection = parsed.direction.name,
                existingCardLastFour = "6479",
                newCardLastFour = parsed.cardLastFour,
                existingSource = "UPI_NOTIFICATION",
                newSource = "UPI_NOTIFICATION"
            )
        )

        // Pure promo reward teaser without completed payment must be ignored
        val promoOnly = "Good news! You've earned a scratch card worth up to ₹500 on your next order. Click here to claim your reward"
        assertFalse(com.example.integrations.upi.UpiNotificationListenerService.looksLikeFinancialAlert(promoOnly))
    }

    @Test
    fun geminiAlertParser_shouldCheckWithAi_filtersNoise() {
        assertFalse(com.example.integrations.ai.GeminiAlertParser.shouldCheckWithAi("ok"))
        assertFalse(com.example.integrations.ai.GeminiAlertParser.shouldCheckWithAi("Hey how are you"))
        assertFalse(com.example.integrations.ai.GeminiAlertParser.shouldCheckWithAi("Call me at 5pm today"))
        assertFalse(com.example.integrations.ai.GeminiAlertParser.shouldCheckWithAi("Your order arrives in 2 hours"))
        assertFalse(com.example.integrations.ai.GeminiAlertParser.shouldCheckWithAi("I sent you the photos"))
        assertTrue(com.example.integrations.ai.GeminiAlertParser.shouldCheckWithAi("Sent Rs.15.00 from HDFC Bank A/C *6479"))
        assertTrue(com.example.integrations.ai.GeminiAlertParser.shouldCheckWithAi("CONGRATULATIONS! Claim your reward link"))
    }

    @Test
    fun allEightScreenshots_remainingMessagesAndPromoRejections_workEndToEnd() {
        // Img 3: SBI bare-amount 20.0 trf to RAJU RAM on 28Jul25
        val sbiRaju = "Dear UPI user A/C X2414 debited by 20.0 on date 28Jul25 trf to RAJU RAM Refno 557530847548. If not u? call 1800111109. -SBI"
        assertTrue(com.example.integrations.upi.UpiNotificationListenerService.looksLikeFinancialAlert(sbiRaju))
        val pSbiRaju = TransactionParser.parseUpiOrAlertText(sbiRaju)
        assertEquals(2000L, pSbiRaju.amountMinorUnits)
        assertEquals("2414", pSbiRaju.cardLastFour)
        assertEquals("RAJU RAM", pSbiRaju.counterparty)
        assertEquals("2025-07", MoneyUtils.yearMonthOf(pSbiRaju.dateMillis!!))
        assertEquals("557530847548", DuplicateDetector.extractReferenceId(sbiRaju))

        // Img 4: JD-HDFCBK-S — Jose World (22/12/26) & MR SARAVANAMOORTHY MUNIRA (24/12/26)
        val joseWorld = """
            JD-HDFCBK-S — Sent Rs.170.00
            From HDFC Bank A/C *6479
            To Jose World
            On 22/12/26
            Ref 672200895554
            Not You?
            Call 18002586161/SMS BLOCK UPI to 7308080808
        """.trimIndent()
        val pJose = TransactionParser.parseUpiOrAlertText(DuplicateDetector.stripCarrierPrefix(joseWorld))
        assertEquals(17000L, pJose.amountMinorUnits)
        assertEquals("Jose World", pJose.counterparty)
        assertEquals("6479", pJose.cardLastFour)
        assertEquals("2026-12", MoneyUtils.yearMonthOf(pJose.dateMillis!!))

        val dec24Saravana = """
            Sent Rs.15.00
            From HDFC Bank A/C *6479
            To MR SARAVANAMOORTHY
            MUNIRA
            On 24/12/26
            Ref 672431094049
            Not You?
            Call 18002586161/SMS BLOCK UPI to 7308080808
        """.trimIndent()
        val pDec24 = TransactionParser.parseUpiOrAlertText(dec24Saravana)
        assertEquals(1500L, pDec24.amountMinorUnits)
        assertEquals("672431094049", DuplicateDetector.extractReferenceId(dec24Saravana))

        // Img 5: HDFCBK — Rs.2000 spent on HDFC Bank Card x3386 at SLN FUELS
        val slnFuels = "Rs.2000 spent on HDFC Bank Card x3386 at SLN FUELS on 2024-07-15:14:36:45.Not U? To Block & Reissue Call 18002586161/SMS BLOCK CC 3386 to 7308080808"
        assertTrue(com.example.integrations.upi.UpiNotificationListenerService.looksLikeFinancialAlert(slnFuels))
        val pSln = TransactionParser.parseUpiOrAlertText(slnFuels)
        assertEquals(200000L, pSln.amountMinorUnits)
        assertEquals("3386", pSln.cardLastFour)
        assertEquals("SLN FUELS", pSln.counterparty)
        assertEquals("Fuel", pSln.category)
        assertEquals("2024-07", MoneyUtils.yearMonthOf(pSln.dateMillis!!))

        // Img 5: HDFCBK — Amt Sent Rs.100.00 / To SAVAD P K / On 16-07 (yearless date)
        val savad = """
            Amt Sent Rs.100.00
            From HDFC Bank A/C *6479
            To SAVAD P K
            On 16-07
            Ref 419890103654
            Not You? Call 18002586161/SMS BLOCK UPI to 7308080808
        """.trimIndent()
        assertTrue(com.example.integrations.upi.UpiNotificationListenerService.looksLikeFinancialAlert(savad))
        val pSavad = TransactionParser.parseUpiOrAlertText(savad)
        assertEquals(10000L, pSavad.amountMinorUnits)
        assertEquals("6479", pSavad.cardLastFour)
        assertEquals("SAVAD P K", pSavad.counterparty)
        assertEquals("419890103654", DuplicateDetector.extractReferenceId(savad))
        assertNotNull(pSavad.dateMillis)
        val calSavad = java.util.Calendar.getInstance().apply { timeInMillis = pSavad.dateMillis!! }
        assertEquals(java.util.Calendar.JULY, calSavad.get(java.util.Calendar.MONTH))
        assertEquals(16, calSavad.get(java.util.Calendar.DAY_OF_MONTH))

        // Img 7: OTP must be rejected even with INR amount & HDFC Bank card ending 3386
        val linkOtp = "OTP is 596423 for txn of INR 1230.75 at LINK-COM* O on HDFC Bank card ending 3386. Valid till  09:08. Do not share OTP for security reasons"
        assertFalse(com.example.integrations.upi.UpiNotificationListenerService.looksLikeFinancialAlert(linkOtp))

        // Img 6: JM-HDFCBN-P promotional messages must be rejected both by DLT -P header AND body rules
        val hdfcLimitPromo = "Enjoy seamless spending with HDFC Bank. FREE limit increase from Rs 80000 to Rs 96000. Tap: https://1.hdfc.bank.in/HDFCBK/s/LEv1od87"
        assertTrue(com.example.integrations.upi.UpiNotificationListenerService.isPromotionalSenderHeader("JM-HDFCBN-P — $hdfcLimitPromo"))
        assertFalse(com.example.integrations.upi.UpiNotificationListenerService.isPromotionalSenderHeader("JM-HDFCBK-S — Credit Alert! Rs.10.00 credited"))
        assertFalse(com.example.integrations.upi.UpiNotificationListenerService.looksLikeFinancialAlert(hdfcLimitPromo))

        val rupayPromo = "Celebrate Festive Treats with the Lifetime FREE HDFC Bank UPI RuPay Credit Card. Rs.500 benefits + up to 3% CashPoints: https://1.hdfc.bank.in/HDFCBK/s/EAKImJbo"
        assertFalse(com.example.integrations.upi.UpiNotificationListenerService.looksLikeFinancialAlert(rupayPromo))

        val instaLoanPromo = "Your HDFC Bank Insta Loan on Credit Card offer got better! Processing Fee now just Rs.199. https://1.hdfc.bank.in/HDFCBK/s/x8AgKOBa T&C"
        assertFalse(com.example.integrations.upi.UpiNotificationListenerService.looksLikeFinancialAlert(instaLoanPromo))

        // Img 8: AT-650001-P Airtel recharge offer must be rejected by both DLT -P header AND body rules
        val airtelPromo = "Offer for 9944XXX679 ! Recharge with Rs. 399 & get unlimited calls, Unlimited 4G + 5G data on all handsets & 100 SMS/day, for 28 days. Recharge on Airtel Thanks App with ZERO CONVENIENCE FEE i.airtel.in/AirRech"
        assertTrue(com.example.integrations.upi.UpiNotificationListenerService.isPromotionalSenderHeader("AT-650001-P — $airtelPromo"))
        assertFalse(com.example.integrations.upi.UpiNotificationListenerService.looksLikeFinancialAlert(airtelPromo))
    }

    @Test
    fun neftDepositAlert_andAllDltSenderHeaders_parseAccurately() {
        val svc = com.example.integrations.upi.UpiNotificationListenerService

        // TRAI DLT Sender ID breakdown checks (-S, -T, -P, -G, numeric promo)
        val hdfcService = svc.parseDltSenderHeader("AD-HDFCBK-S")
        assertNotNull(hdfcService)
        assertEquals("AD", hdfcService!!.operatorCircle)
        assertEquals("HDFCBK", hdfcService.entityId)
        assertEquals(com.example.integrations.upi.UpiNotificationListenerService.Companion.DltCategory.SERVICE, hdfcService.category)
        assertFalse(hdfcService.isNumericEntity)

        val amazonTxn = svc.parseDltSenderHeader("VM-AMAZON-T — Alert")
        assertNotNull(amazonTxn)
        assertEquals(com.example.integrations.upi.UpiNotificationListenerService.Companion.DltCategory.TRANSACTIONAL, amazonTxn!!.category)

        val swiggyService = svc.parseDltSenderHeader("JK-SWIGGY-S")
        assertNotNull(swiggyService)
        assertEquals(com.example.integrations.upi.UpiNotificationListenerService.Companion.DltCategory.SERVICE, swiggyService!!.category)

        val myntraPromo = svc.parseDltSenderHeader("BP-MYNTRA-P")
        assertNotNull(myntraPromo)
        assertEquals(com.example.integrations.upi.UpiNotificationListenerService.Companion.DltCategory.PROMOTIONAL, myntraPromo!!.category)
        assertTrue(svc.isPromotionalSenderHeader("BP-MYNTRA-P — 50% off sale"))

        val govtHeader = svc.parseDltSenderHeader("AX-GOVTIN-G")
        assertNotNull(govtHeader)
        assertEquals(com.example.integrations.upi.UpiNotificationListenerService.Companion.DltCategory.GOVERNMENT, govtHeader!!.category)

        val numericPromo = svc.parseDltSenderHeader("VM-650012-P")
        assertNotNull(numericPromo)
        assertEquals(com.example.integrations.upi.UpiNotificationListenerService.Companion.DltCategory.PROMOTIONAL, numericPromo!!.category)
        assertTrue(numericPromo.isNumericEntity)

        // HDFC NEFT Deposit alert reported by user
        val neftSms = "Update! INR 1,12,800.00 deposited in HDFC Bank A/c XX6479 on 01-JAN-27 for NEFT Cr-HSBC0110005-ERNST + YOUNG LLP-TARUNGIRI K R-HSBCN00123986706.Avl bal INR 1,12,840.46. Cheque deposits in A/C are subject to clearing"
        assertTrue(svc.looksLikeFinancialAlert(neftSms))
        assertTrue(svc.isHighSignalBankAlert(neftSms, hdfcService))
        assertTrue(com.example.integrations.ai.GeminiAlertParser.shouldCheckWithAi(neftSms))

        val parsed = TransactionParser.parseUpiOrAlertText(DuplicateDetector.stripCarrierPrefix("AD-HDFCBK-S — $neftSms"))
        assertEquals(11280000L, parsed.amountMinorUnits)
        assertEquals(TransactionDirection.INFLOW, parsed.direction)
        assertEquals(TransactionKind.INCOME, parsed.kind)
        assertEquals(TransactionStatus.SUCCESS, parsed.status)
        assertEquals("ERNST + YOUNG LLP", parsed.counterparty)
        assertEquals("6479", parsed.cardLastFour)
        assertEquals("2027-01", MoneyUtils.yearMonthOf(parsed.dateMillis!!))
        assertEquals("HSBCN00123986706", DuplicateDetector.extractReferenceId(neftSms))

        // Confirm high-signal guard stays false for OTP, cancelled mandate, and promo headers
        assertFalse(svc.isHighSignalBankAlert(neftSms, myntraPromo))
        assertFalse(svc.isHighSignalBankAlert("OTP is 596423 for txn of INR 1230.75 at LINK-COM* O on HDFC Bank card ending 3386.", amazonTxn))
        assertFalse(svc.isHighSignalBankAlert("Your UPI-Mandate is successfully cancelled towards AWS India for 15000.00 from A/c No.XXXXXX2414.", hdfcService))
    }

    @Test
    fun investments_parsingAndAccountingSeparation_keepExpensesClean() {
        val licSms = "Sent Rs.12000.00 From HDFC Bank A/C *6479 To LIC of India On 01/01/27 Ref 700112233445"
        val pLic = TransactionParser.parseUpiOrAlertText(licSms)
        assertEquals(1200000L, pLic.amountMinorUnits)
        assertEquals(TransactionDirection.OUTFLOW, pLic.direction)
        assertEquals(TransactionKind.INVESTMENT, pLic.kind)
        assertEquals(com.example.domain.model.DefaultCategories.INVESTMENTS_CATEGORY, pLic.category)

        val mfSms = "INR 5,000.00 debited from A/c XX6479 towards Groww Mutual Fund SIP on 02-Jan-27."
        val pMf = TransactionParser.parseUpiOrAlertText(mfSms)
        assertEquals(500000L, pMf.amountMinorUnits)
        assertEquals(TransactionDirection.OUTFLOW, pMf.direction)
        assertEquals(TransactionKind.INVESTMENT, pMf.kind)
        assertEquals(com.example.domain.model.DefaultCategories.INVESTMENTS_CATEGORY, pMf.category)

        // Word-boundary check: "Comfort" contains "mf" and must not classify as investment
        val comfortSms = "Paid Rs 500 to Comfort Inn"
        val pComfort = TransactionParser.parseUpiOrAlertText(comfortSms)
        assertEquals(TransactionKind.EXPENSE, pComfort.kind)
        assertFalse(com.example.domain.model.DefaultCategories.isInvestmentCategory(pComfort.category))

        val txns = listOf(
            TransactionEntity(
                counterparty = "Employer",
                amountMinorUnits = 5000000L,
                direction = TransactionDirection.INFLOW,
                kind = TransactionKind.SALARY,
                category = "Salary",
                status = TransactionStatus.SUCCESS
            ),
            TransactionEntity(
                counterparty = "Swiggy",
                amountMinorUnits = 100000L,
                direction = TransactionDirection.OUTFLOW,
                kind = TransactionKind.EXPENSE,
                category = "Food & Dining",
                accountId = "hdfc_6479",
                status = TransactionStatus.SUCCESS
            ),
            TransactionEntity(
                counterparty = "LIC of India",
                amountMinorUnits = 1200000L,
                direction = TransactionDirection.OUTFLOW,
                kind = TransactionKind.INVESTMENT,
                category = com.example.domain.model.DefaultCategories.INVESTMENTS_CATEGORY,
                accountId = "hdfc_6479",
                status = TransactionStatus.SUCCESS
            ),
            TransactionEntity(
                counterparty = "HDFC Mutual Fund",
                amountMinorUnits = 500000L,
                direction = TransactionDirection.OUTFLOW,
                kind = TransactionKind.EXPENSE, // tagged only by category
                category = com.example.domain.model.DefaultCategories.INVESTMENTS_CATEGORY,
                accountId = "hdfc_6479",
                status = TransactionStatus.SUCCESS
            )
        )

        val summary = FinanceCalculator.summarize(txns, yearMonthFilter = null)
        assertEquals(5000000L, summary.incomeMinorUnits)
        assertEquals(100000L, summary.netOutflowMinorUnits)
        assertEquals(1700000L, summary.investmentsMinorUnits)
        assertEquals(1800000L, summary.totalOutflowIncludingInvestmentsMinorUnits)
        assertEquals(3200000L, summary.netCashflowMinorUnits) // 50,000 - 1,000 - 17,000
        assertEquals(listOf("Food & Dining" to 100000L), summary.categorySpend)
        assertEquals(mapOf("hdfc_6479" to 100000L), summary.cardSpend)
        assertEquals(mapOf("hdfc_6479" to 1), summary.cardTxnCount)
    }

    @Test
    fun gmailUtils_stripsHtmlFiltersNoiseAndParsesBankEmail() {
        val utils = com.example.integrations.gmail.GmailHtmlUtils

        // Validates safe Gmail message IDs only
        assertTrue(utils.isValidMessageId("193a8b7c6d5e4f01"))
        assertFalse(utils.isValidMessageId("../users/me/settings"))
        assertFalse(utils.isValidMessageId("id?foo=bar"))

        // Strips scripts/styles/tags and decodes INR entity
        val rawHtml = """
            <html><head><style>.x{color:red}</style><script>alert(1)</script></head>
            <body><!-- hidden --><p>Dear Customer,</p>
            <p>&#8377;2,450.00 debited from HDFC Bank A/c XX6479 on 02-Jan-27 to SWIGGY&amp;CO.</p>
            <p>Ref 673299881122</p>
            <p>Warm Regards,<br/>HDFC Bank</p></body></html>
        """.trimIndent()
        val plain = utils.htmlToPlainText(rawHtml)
        assertFalse(plain.contains("alert(1)"))
        assertFalse(plain.contains("color:red"))
        assertFalse(plain.contains("hidden"))
        assertTrue(plain.contains("₹2,450.00"))
        assertTrue(plain.contains("SWIGGY&CO"))

        val compact = utils.compactForParsing(
            subject = "Transaction Alert: HDFC Bank",
            sender = "alerts@hdfcbank.net",
            plainBody = plain
        )
        assertFalse(compact.contains("Warm Regards"))
        assertTrue(utils.looksLikeTransactionEmail("alerts@hdfcbank.net", "Transaction Alert: HDFC Bank", compact))

        val parsed = TransactionParser.parseUpiOrAlertText(
            rawText = compact,
            source = com.example.domain.model.TransactionSource.EMAIL
        )
        assertEquals(245000L, parsed.amountMinorUnits)
        assertEquals(TransactionDirection.OUTFLOW, parsed.direction)
        assertEquals("6479", parsed.cardLastFour)
        assertEquals(com.example.domain.model.TransactionSource.EMAIL, parsed.source)

        // Investment SIP email passes filter and classifies as INVESTMENT
        val sipBody = "Your Mutual Fund SIP of Rs. 5,000.00 for Groww was debited from A/c XX6479 on 02-Jan-27."
        assertTrue(utils.looksLikeTransactionEmail("noreply@groww.in", "SIP Processed", sipBody))
        val parsedSip = TransactionParser.parseUpiOrAlertText(sipBody, com.example.domain.model.TransactionSource.EMAIL)
        assertEquals(TransactionKind.INVESTMENT, parsedSip.kind)

        // OTP, promo, and cancelled mandate emails must be rejected
        assertFalse(utils.looksLikeTransactionEmail("alerts@hdfcbank.net", "OTP Alert", "OTP is 596423 for txn of INR 1230.75 at LINK-COM. Do not share OTP."))
        assertFalse(utils.looksLikeTransactionEmail("offers@hdfcbank.net", "Pre-approved Insta Loan Offer", "Get instant loan offer Rs. 5,00,000 processing fee Rs. 199. Unsubscribe."))
        assertFalse(utils.looksLikeTransactionEmail("alerts@sbi.co.in", "UPI Mandate Cancelled", "Your UPI-Mandate is successfully cancelled towards AWS India for 15000.00."))
        assertFalse(utils.looksLikeTransactionEmail("news@example.com", "Weekly Digest", "Here are the top stories this week."))
    }

    @Test
    fun gmailIncrementalQuery_newOnlyCursorAndBackfillModes() {
        val utils = com.example.integrations.gmail.GmailHtmlUtils

        // Baseline "New only" mode fetches zero old mail
        assertEquals("", utils.buildIncrementalQuery(afterCursorMillis = 0L, daysBack = 0))

        // Once cursor is set, always queries strictly after (cursor - 120s) even if daysBack > 0
        val cursorMillis = 1_767_300_000_000L
        val expectedAfterSec = (cursorMillis / 1000L) - 120L
        val incremental = utils.buildIncrementalQuery(afterCursorMillis = cursorMillis, daysBack = 30)
        assertTrue(incremental.startsWith("after:$expectedAfterSec "))
        assertFalse(incremental.contains("newer_than:"))

        // Explicit backfill before cursor is set uses bounded newer_than window
        val backfill = utils.buildIncrementalQuery(afterCursorMillis = 0L, daysBack = 7)
        assertTrue(backfill.startsWith("newer_than:7d "))
    }

    @Test
    fun crossSourceEmailAndNotification_deduplicatesSafely() {
        val baseTime = 1_767_300_000_000L

        // 1. Same UTR / UPI ref deduplicates even hours apart across notification and email
        val refA = DuplicateDetector.packSourceReference("hash_sms", "673299881122")
        val refB = DuplicateDetector.packSourceReference("hash_email", "673299881122")
        assertTrue(
            DuplicateDetector.isLikelyDuplicate(
                existingHash = refA,
                existingAmount = 245000L,
                existingCounterparty = "Swiggy",
                existingDateMillis = baseTime,
                newHash = refB,
                newAmount = 245000L,
                newCounterparty = "SWIGGY TECHNOLOGIES",
                newDateMillis = baseTime + 4 * 60 * 60_000L,
                existingSource = "UPI_NOTIFICATION",
                newSource = "EMAIL"
            )
        )

        // 2. Different UPI refs stay separate even within 1 minute on the same card
        val refC = DuplicateDetector.packSourceReference("hash_email_2", "673299881199")
        assertFalse(
            DuplicateDetector.isLikelyDuplicate(
                existingHash = refA,
                existingAmount = 1500L,
                existingCounterparty = "Chai Point",
                existingDateMillis = baseTime,
                newHash = refC,
                newAmount = 1500L,
                newCounterparty = "Chai Point",
                newDateMillis = baseTime + 60_000L,
                existingCardLastFour = "6479",
                newCardLastFour = "6479",
                existingDirection = "OUTFLOW",
                newDirection = "OUTFLOW",
                existingSource = "UPI_NOTIFICATION",
                newSource = "EMAIL"
            )
        )

        // 3. Delayed bank email (20 min later) with same card + amount catches echo when ref ID is absent
        assertTrue(
            DuplicateDetector.isLikelyDuplicate(
                existingHash = "hash_sms_only",
                existingAmount = 73300L,
                existingCounterparty = "Amazon",
                existingDateMillis = baseTime,
                newHash = "hash_email_only",
                newAmount = 73300L,
                newCounterparty = "AMAZON PAY IN E",
                newDateMillis = baseTime + 20 * 60_000L,
                existingCardLastFour = "2006",
                newCardLastFour = "2006",
                existingDirection = "OUTFLOW",
                newDirection = "OUTFLOW",
                existingSource = "UPI_NOTIFICATION",
                newSource = "EMAIL"
            )
        )

        // 4. UPI app push (no cardLastFour) + delayed bank email (6 min later, has cardLastFour) deduplicates
        assertTrue(
            DuplicateDetector.isLikelyDuplicate(
                existingHash = "hash_gpay",
                existingAmount = 50000L,
                existingCounterparty = "Katta Sirisha",
                existingDateMillis = baseTime,
                newHash = "hash_bank_email",
                newAmount = 50000L,
                newCounterparty = "*ha95@okaxis",
                newDateMillis = baseTime + 6 * 60_000L,
                existingCardLastFour = null,
                newCardLastFour = "6479",
                existingDirection = "INFLOW",
                newDirection = "INFLOW",
                existingSource = "UPI_NOTIFICATION",
                newSource = "EMAIL"
            )
        )
    }
}
