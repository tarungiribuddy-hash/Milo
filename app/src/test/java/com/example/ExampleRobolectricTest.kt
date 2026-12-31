package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.domain.model.TransactionDirection
import com.example.domain.model.TransactionKind
import com.example.domain.money.MoneyUtils
import com.example.integrations.ai.AlertMessageClass
import com.example.integrations.ai.GeminiAlertParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ExampleRobolectricTest {

  @Test
  fun `read string from context`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val appName = context.getString(R.string.app_name)
    assertTrue("Expected non-blank app_name", appName.isNotBlank())
  }

  @Test
  fun `geminiAlertParser parses structured JSON and blocks spam or otp`() {
    val rawBookMyShow = "Good news! You've earned a reward. Your payment of ₹363.72 for your purchase on BookMyShow was successfully completed. Click here to claim your reward"
    val txnJson = """
      {
        "classification": "TRANSACTION",
        "reason": "Completed payment of Rs 363.72 on BookMyShow despite reward teaser",
        "counterparty": "BookMyShow",
        "amount": 363.72,
        "currency": "INR",
        "direction": "OUTFLOW",
        "kind": "EXPENSE",
        "status": "SUCCESS",
        "category": "Entertainment",
        "cardOrAccountLastFour": "6479",
        "dateIso": "2026-12-30",
        "referenceId": "673119151446"
      }
    """.trimIndent()
    val txnRes = GeminiAlertParser.parseClassificationJson(
      jsonString = txnJson,
      rawText = rawBookMyShow
    )
    assertTrue(txnRes.classification.isTransaction)
    assertEquals("673119151446", txnRes.extractedReferenceId)
    val cand = txnRes.candidate!!
    assertEquals(36372L, cand.amountMinorUnits)
    assertEquals("BookMyShow", cand.counterparty)
    assertEquals(TransactionDirection.OUTFLOW, cand.direction)
    assertEquals(TransactionKind.EXPENSE, cand.kind)
    assertEquals("Entertainment", cand.category)
    assertEquals("6479", cand.cardLastFour)
    assertEquals("2026-12", MoneyUtils.yearMonthOf(cand.dateMillis!!))

    val spamJson = """
      {
        "classification": "SPAM",
        "reason": "Phishing KYC suspension link with no real payment",
        "direction": "OUTFLOW",
        "kind": "EXPENSE",
        "status": "UNKNOWN",
        "category": "Other Expense"
      }
    """.trimIndent()
    val spamRes = GeminiAlertParser.parseClassificationJson(
      jsonString = spamJson,
      rawText = "Your bank KYC expired. Update at bit.ly/kyc to avoid Rs 10000 block."
    )
    assertEquals(AlertMessageClass.SPAM, spamRes.classification)
    assertFalse(spamRes.classification.isTransaction)
    assertNull(spamRes.candidate)

    val otpJson = """
      {
        "classification": "OTP",
        "reason": "One-time verification code for card transaction",
        "direction": "OUTFLOW",
        "kind": "EXPENSE",
        "status": "PENDING",
        "category": "Other Expense"
      }
    """.trimIndent()
    val otpRes = GeminiAlertParser.parseClassificationJson(
      jsonString = otpJson,
      rawText = "482910 is your OTP for Rs 504 on Card XX2006"
    )
    assertEquals(AlertMessageClass.OTP, otpRes.classification)
    assertFalse(otpRes.classification.isTransaction)
    assertNull(otpRes.candidate)

    val promoJson = """
      {
        "classification": "PROMO",
        "reason": "Credit limit increase promotional offer link, not a payment",
        "direction": "OUTFLOW",
        "kind": "EXPENSE",
        "status": "UNKNOWN",
        "category": "Other Expense"
      }
    """.trimIndent()
    val promoRes = GeminiAlertParser.parseClassificationJson(
      jsonString = promoJson,
      rawText = "Enjoy seamless spending with HDFC Bank. FREE limit increase from Rs 80000 to Rs 96000. Tap: https://1.hdfc.bank.in/HDFCBK/s/LEv1od87"
    )
    assertEquals(AlertMessageClass.PROMO, promoRes.classification)
    assertFalse(promoRes.classification.isTransaction)
    assertNull(promoRes.candidate)

    val mandateJson = """
      {
        "classification": "REMINDER",
        "reason": "UPI mandate cancellation notice, no funds debited",
        "direction": "OUTFLOW",
        "kind": "EXPENSE",
        "status": "UNKNOWN",
        "category": "Subscriptions"
      }
    """.trimIndent()
    val mandateRes = GeminiAlertParser.parseClassificationJson(
      jsonString = mandateJson,
      rawText = "Your UPI-Mandate is successfully cancelled towards AWS India for 15000.00 from A/c No.XXXXXX2414."
    )
    assertEquals(AlertMessageClass.REMINDER, mandateRes.classification)
    assertFalse(mandateRes.classification.isTransaction)
    assertNull(mandateRes.candidate)
  }
}
