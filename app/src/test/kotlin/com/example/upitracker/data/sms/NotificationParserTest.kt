package com.example.upitracker.data.sms

import com.example.upitracker.data.local.entity.TransactionType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NotificationParserTest {

    companion object {
        private const val GPAY_PKG = "com.google.android.apps.nbu.paisa.user"
        private const val PHONEPE_PKG = "com.phonepe.app"
        private const val PAYTM_PKG = "net.one97.paytm"
        private const val BHIM_PKG = "in.org.npci.upiapp"
        private const val TS = 1710000000000L
    }

    @Test
    fun gpayUpiLiteSplitDebit_parsesMerchantPaiseAndUpiLiteBank() {
        val result = NotificationParser.parse(
            packageName = GPAY_PKG,
            title = "Paid ₹50",
            text = "to Chai Point • Paid using UPI Lite",
            bigText = null,
            timestamp = TS
        )

        assertNotNull(result)
        assertEquals(5000L, result?.amountPaise)
        assertEquals(TransactionType.DEBIT, result?.type)
        assertEquals("Chai Point", result?.merchant)
        assertEquals("UPI Lite", result?.bankName)
        assertNull(result?.balanceAfterPaise)
    }

    @Test
    fun gpayDebitWithAxisBank_normalizesBankToSmsShortCode() {
        val result = NotificationParser.parse(
            packageName = GPAY_PKG,
            title = "Paid ₹50 to Ramesh Kumar",
            text = "Paid using Axis Bank ••••1234",
            bigText = null,
            timestamp = TS
        )

        assertNotNull(result)
        assertEquals(5000L, result?.amountPaise)
        assertEquals(TransactionType.DEBIT, result?.type)
        assertEquals("Ramesh Kumar", result?.merchant)
        assertEquals("AXIS", result?.bankName)
    }

    @Test
    fun gpayYouPaidDecimalDebit_fallsBackToAppLabelWhenBankNotSpecified() {
        val result = NotificationParser.parse(
            packageName = GPAY_PKG,
            title = "You paid ₹120.50 to Zomato",
            text = "Money sent via Google Pay",
            bigText = null,
            timestamp = TS
        )

        assertNotNull(result)
        assertEquals(12050L, result?.amountPaise)
        assertEquals(TransactionType.DEBIT, result?.type)
        assertEquals("Zomato", result?.merchant)
        assertEquals("GPay", result?.bankName)
    }

    @Test
    fun gpayReceivedFromCredit_parsesCorrectly() {
        val result = NotificationParser.parse(
            packageName = GPAY_PKG,
            title = "Received ₹200 from Amit Verma",
            text = "Credited to HDFC Bank XX4321",
            bigText = null,
            timestamp = TS
        )

        assertNotNull(result)
        assertEquals(20000L, result?.amountPaise)
        assertEquals(TransactionType.CREDIT, result?.type)
        assertEquals("Amit Verma", result?.merchant)
        assertEquals("HDFC", result?.bankName)
    }

    @Test
    fun gpayInlinePaidYouCredit_parsesCorrectly() {
        val result = NotificationParser.parse(
            packageName = GPAY_PKG,
            title = "Ramesh Kumar paid you ₹150",
            text = "Money received",
            bigText = null,
            timestamp = TS
        )

        assertNotNull(result)
        assertEquals(15000L, result?.amountPaise)
        assertEquals(TransactionType.CREDIT, result?.type)
        assertEquals("Ramesh Kumar", result?.merchant)
        assertEquals("GPay", result?.bankName)
    }

    @Test
    fun gpaySplitTitleSenderPaidYouCredit_parsesCorrectly() {
        val result = NotificationParser.parse(
            packageName = GPAY_PKG,
            title = "Ramesh Kumar",
            text = "Paid you ₹200",
            bigText = "Sent you ₹200 • Credited to State Bank of India",
            timestamp = TS
        )

        assertNotNull(result)
        assertEquals(20000L, result?.amountPaise)
        assertEquals(TransactionType.CREDIT, result?.type)
        assertEquals("Ramesh Kumar", result?.merchant)
        assertEquals("SBI", result?.bankName)
    }

    @Test
    fun phonePePaytmAndBhimDebits_parseWithExpectedAppLabels() {
        val phonePe = NotificationParser.parse(
            packageName = PHONEPE_PKG,
            title = "PhonePe",
            text = "Paid ₹75 to Swiggy",
            bigText = null,
            timestamp = TS
        )
        assertNotNull(phonePe)
        assertEquals(7500L, phonePe?.amountPaise)
        assertEquals(TransactionType.DEBIT, phonePe?.type)
        assertEquals("Swiggy", phonePe?.merchant)
        assertEquals("PhonePe", phonePe?.bankName)

        val paytm = NotificationParser.parse(
            packageName = PAYTM_PKG,
            title = "Paid Rs. 1,240.50 to BigBasket",
            text = "Paid using ICICI Bank",
            bigText = null,
            timestamp = TS
        )
        assertNotNull(paytm)
        assertEquals(124050L, paytm?.amountPaise)
        assertEquals(TransactionType.DEBIT, paytm?.type)
        assertEquals("BigBasket", paytm?.merchant)
        assertEquals("ICICI", paytm?.bankName)

        val bhim = NotificationParser.parse(
            packageName = BHIM_PKG,
            title = "Paid ₹40 to Metro Rail",
            text = "Transaction successful",
            bigText = null,
            timestamp = TS
        )
        assertNotNull(bhim)
        assertEquals(4000L, bhim?.amountPaise)
        assertEquals("Metro Rail", bhim?.merchant)
        assertEquals("BHIM", bhim?.bankName)
    }

    @Test
    fun merchantNameIsTruncatedTo50CharsAndCleansTrailingPunctuation() {
        val longName = "Very Long Artisan Coffee And Bakery House Bengaluru East Branch"
        val result = NotificationParser.parse(
            packageName = GPAY_PKG,
            title = "Paid ₹99 to $longName...",
            text = "Paid using UPI Lite",
            bigText = null,
            timestamp = TS
        )

        assertNotNull(result)
        assertTrue((result?.merchant?.length ?: 999) <= 50)
        assertFalse(result?.merchant?.endsWith(".") == true)
    }

    @Test
    fun nonCompletedAndPromotionalNotifications_returnNull() {
        val rejectedCases = listOf(
            "Ramesh Kumar requested ₹500" to "Pay before tomorrow",
            "Collect request of ₹250" to "From Swiggy",
            "Payment failed" to "Paid ₹50 to Chai Point was declined",
            "Payment pending" to "₹100 to Zomato is processing",
            "You won a scratch card!" to "Earn cashback up to ₹50",
            "Special offer on UPI" to "Get reward on next payment of ₹100",
            "Electricity bill due" to "Reminder to pay ₹1,200",
            "UPI Autopay mandate" to "₹499 will be debited on 5th",
            "OTP 445566" to "OTP for ₹200 payment to Shop"
        )

        for ((title, text) in rejectedCases) {
            val parsed = NotificationParser.parse(
                packageName = GPAY_PKG,
                title = title,
                text = text,
                bigText = null,
                timestamp = TS
            )
            assertNull("Expected rejection for '$title' / '$text'", parsed)
        }
    }

    @Test
    fun nonUpiPackages_alwaysReturnNull() {
        val whatsapp = NotificationParser.parse(
            packageName = "com.whatsapp",
            title = "Ramesh Kumar",
            text = "Paid ₹50 to Chai Point",
            bigText = null,
            timestamp = TS
        )
        assertNull(whatsapp)
        assertFalse(NotificationParser.isSupportedPackage("com.whatsapp"))
        assertTrue(NotificationParser.isSupportedPackage(GPAY_PKG))
    }

    @Test
    fun computeNotificationHash_hasNotifPrefixAndIsDeterministic() {
        val h1 = NotificationParser.computeNotificationHash(GPAY_PKG, TS, "Paid ₹50", "to Chai Point")
        val h2 = NotificationParser.computeNotificationHash(GPAY_PKG, TS, "Paid ₹50", "to Chai Point")
        val h3 = NotificationParser.computeNotificationHash(GPAY_PKG, TS + 1000L, "Paid ₹50", "to Chai Point")

        assertTrue(h1.startsWith("notif_"))
        assertEquals(h1, h2)
        assertNotEquals(h1, h3)
    }
}
