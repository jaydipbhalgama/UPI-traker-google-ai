package com.example.upitracker.data.sms

import com.example.upitracker.data.local.entity.TransactionType
import java.math.BigDecimal
import java.security.MessageDigest

/**
 * Pure Kotlin parser that extracts completed UPI payment details from status-bar
 * notifications posted by supported Indian UPI apps (GPay, PhonePe, Paytm, BHIM).
 *
 * Intentionally free of Android framework dependencies so it can be unit-tested on the JVM.
 */
object NotificationParser {

    val SUPPORTED_PACKAGES: Map<String, String> = mapOf(
        "com.google.android.apps.nbu.paisa.user" to "GPay",
        "com.phonepe.app" to "PhonePe",
        "net.one97.paytm" to "Paytm",
        "in.org.npci.upiapp" to "BHIM"
    )

    private const val CURRENCY_AMOUNT_PATTERN =
        """(?:₹|Rs\.?|INR)\s*([0-9]+(?:,[0-9]+)*(?:\.[0-9]{1,2})?)"""

    // Reject requests, failures, pending states, promos, mandates, and OTPs.
    private val REJECT_REGEX = Regex(
        """(?i)\b(?:requests?|requested|collect|declined|failed|unsuccessful|pending|processing|rewards?|scratch\s+cards?|cashback|offers?|bill\s+due|reminders?|autopay|mandate|will\s+be\s+debited|otp)\b"""
    )

    // Credit patterns (checked before generic debit patterns so "paid you" is never treated as a debit)
    private val CREDIT_RECEIVED_FROM_REGEX = Regex(
        """(?i)(?:you\s+)?received\s+$CURRENCY_AMOUNT_PATTERN(?:\s+from\s+(.+))?"""
    )
    private val CREDIT_AMOUNT_RECEIVED_FROM_REGEX = Regex(
        """(?i)$CURRENCY_AMOUNT_PATTERN\s+received\s+from\s+(.+)"""
    )
    private val CREDIT_NAME_PAID_YOU_REGEX = Regex(
        """(?i)^(.+?)\s+(?:has\s+)?(?:paid|sent)\s+you\s+$CURRENCY_AMOUNT_PATTERN"""
    )
    private val CREDIT_PAID_YOU_SPLIT_REGEX = Regex(
        """(?i)^(?:has\s+)?(?:paid|sent)\s+you\s+$CURRENCY_AMOUNT_PATTERN"""
    )
    private val CREDIT_CREDITED_FROM_REGEX = Regex(
        """(?i)(?:credited|deposited)\s+(?:with\s+)?$CURRENCY_AMOUNT_PATTERN(?:\s+from\s+(.+))?"""
    )

    // Debit patterns
    private val DEBIT_PAID_TO_REGEX = Regex(
        """(?i)(?:you\s+)?(?:paid|sent|transferred)\s+$CURRENCY_AMOUNT_PATTERN(?:\s+to\s+(.+))?"""
    )
    private val DEBIT_PAYMENT_OF_TO_REGEX = Regex(
        """(?i)payment\s+of\s+$CURRENCY_AMOUNT_PATTERN\s+to\s+(.+)"""
    )
    private val DEBIT_AMOUNT_PAID_TO_REGEX = Regex(
        """(?i)$CURRENCY_AMOUNT_PATTERN\s+(?:paid|sent|debited)\s+to\s+(.+)"""
    )
    private val DEBIT_SPLIT_TO_MERCHANT_REGEX = Regex(
        """(?i)^to\s+(.+)"""
    )

    private val CREDIT_SPLIT_FROM_SENDER_REGEX = Regex(
        """(?i)^from\s+(.+)"""
    )

    private val UPI_LITE_REGEX = Regex("""(?i)\bupi\s*lite\b""")

    private val BANK_CLAUSE_REGEX = Regex(
        """(?i)\b(?:paid\s+(?:using|via|with|from)|credited\s+to|received\s+(?:in|to)|deposited\s+(?:in|to)|using)\s+(.+)"""
    )

    private val MERCHANT_STOP_REGEX = Regex(
        """(?i)\s*(?:•|\||\n|\r|\bpaid\s+(?:using|via|with|from)\b|\bcredited\s+(?:to|in)\b|\breceived\s+(?:in|to)\b|\bdeposited\s+(?:in|to)\b|\bvia\s+upi\b|\busing\s+upi\b|\bon\s+upi\b|••••+|xxxx+\d*|xx+\d{2,})"""
    )

    private val NON_MERCHANT_TITLES = setOf(
        "google pay",
        "gpay",
        "phonepe",
        "paytm",
        "bhim",
        "payment successful",
        "money sent",
        "money received",
        "payment received",
        "transaction successful",
        "upi payment"
    )

    private val BANK_NORMALIZATION_RULES: List<Pair<Regex, String>> = listOf(
        Regex("""(?i)\baxis\b""") to "AXIS",
        Regex("""(?i)\bhdfc\b""") to "HDFC",
        Regex("""(?i)\b(?:sbi|state\s+bank(?:\s+of\s+india)?)\b""") to "SBI",
        Regex("""(?i)\bicici\b""") to "ICICI",
        Regex("""(?i)\bkotak\b""") to "KOTAK",
        Regex("""(?i)\b(?:pnb|punjab\s+national)\b""") to "PNB",
        Regex("""(?i)\b(?:bob|bank\s+of\s+baroda)\b""") to "BOB",
        Regex("""(?i)\bcanara\b""") to "CANARA",
        Regex("""(?i)\bunion\s+bank\b""") to "UNION",
        Regex("""(?i)\bidfc\b""") to "IDFC",
        Regex("""(?i)\byes\s+bank\b|\byes\b""") to "YES",
        Regex("""(?i)\bindusind\b|\bindus\b""") to "INDUSIND",
        Regex("""(?i)\bpaytm\b""") to "PAYTM",
        Regex("""(?i)\bairtel\b""") to "AIRTEL",
        Regex("""(?i)\bfederal\b""") to "FEDERAL",
        Regex("""(?i)\bjupiter\b""") to "JUPITER",
        Regex("""(?i)\bau\s+(?:small\s+finance|bank)\b""") to "AU SMALL FINANCE",
        Regex("""(?i)\bidbi\b""") to "IDBI",
        Regex("""(?i)\b(?:boi|bank\s+of\s+india)\b""") to "BOI",
        Regex("""(?i)\brbl\b""") to "RBL"
    )

    fun isSupportedPackage(packageName: String): Boolean =
        packageName in SUPPORTED_PACKAGES

    /**
     * Generates a deterministic unique `smsHash` key with `"notif_"` prefix so notification-captured
     * transactions reuse the existing `transactions.smsHash` unique index without a DB schema change.
     */
    fun computeNotificationHash(
        packageName: String,
        timestamp: Long,
        title: String,
        text: String
    ): String {
        val input = "$packageName|$timestamp|$title|$text"
        val digest = MessageDigest.getInstance("SHA-256").digest(input.toByteArray(Charsets.UTF_8))
        val hex = digest.joinToString("") { "%02x".format(it) }
        return "notif_$hex"
    }

    /**
     * Parses a UPI app notification into a [ParsedTransaction], or returns `null` if the
     * package is unsupported, the notification is non-completed/promotional, or no completed
     * payment pattern matches.
     */
    fun parse(
        packageName: String,
        title: String,
        text: String,
        bigText: String?,
        timestamp: Long
    ): ParsedTransaction? {
        val appLabel = SUPPORTED_PACKAGES[packageName] ?: return null

        val cleanTitle = title.trim()
        val cleanText = text.trim()
        val cleanBigText = bigText?.trim().orEmpty()
        val detailText = cleanBigText.ifBlank { cleanText }

        if (cleanTitle.isBlank() && detailText.isBlank()) return null

        val combinedForChecks = listOf(cleanTitle, cleanText, cleanBigText)
            .filter { it.isNotBlank() }
            .distinct()
            .joinToString(" • ")

        if (REJECT_REGEX.containsMatchIn(combinedForChecks)) {
            return null
        }

        val (type, amountPaise, rawMerchant) =
            extractPaymentCore(cleanTitle, cleanText, detailText) ?: return null

        val merchant = cleanMerchantName(rawMerchant ?: "")
        val bankName = extractBankName(combinedForChecks, appLabel)

        return ParsedTransaction(
            amountPaise = amountPaise,
            type = type,
            merchant = merchant,
            bankName = bankName,
            balanceAfterPaise = null
        )
    }

    private data class PaymentCore(
        val type: TransactionType,
        val amountPaise: Long,
        val rawMerchant: String?
    )

    private fun extractPaymentCore(
        title: String,
        text: String,
        detailText: String
    ): PaymentCore? {
        val candidates = listOfNotNull(
            title.takeIf { it.isNotBlank() },
            detailText.takeIf { it.isNotBlank() },
            text.takeIf { it.isNotBlank() && it != detailText },
            listOf(title, detailText).filter { it.isNotBlank() }.joinToString(" ").takeIf { it.isNotBlank() }
        )

        // 1. Check split credit format: Title = "<Sender Name>", Detail/Text = "Paid you ₹200 ..."
        if (title.isNotBlank() && detailText.isNotBlank()) {
            CREDIT_PAID_YOU_SPLIT_REGEX.find(detailText)?.let { match ->
                val amount = parsePaise(match.groupValues[1])
                if (amount != null && amount > 0L && !isGenericNotificationTitle(title)) {
                    return PaymentCore(TransactionType.CREDIT, amount, title)
                }
            }
            if (text.isNotBlank() && text != detailText) {
                CREDIT_PAID_YOU_SPLIT_REGEX.find(text)?.let { match ->
                    val amount = parsePaise(match.groupValues[1])
                    if (amount != null && amount > 0L && !isGenericNotificationTitle(title)) {
                        return PaymentCore(TransactionType.CREDIT, amount, title)
                    }
                }
            }
        }

        // 2. Check credit patterns on single strings or joined text
        for (source in candidates) {
            CREDIT_NAME_PAID_YOU_REGEX.find(source)?.let { match ->
                val amount = parsePaise(match.groupValues[2])
                if (amount != null && amount > 0L) {
                    return PaymentCore(TransactionType.CREDIT, amount, match.groupValues[1])
                }
            }
            CREDIT_RECEIVED_FROM_REGEX.find(source)?.let { match ->
                val amount = parsePaise(match.groupValues[1])
                if (amount != null && amount > 0L) {
                    val sender = match.groupValues.getOrNull(2)?.takeIf { it.isNotBlank() }
                        ?: extractSplitFromSender(detailText, text)
                    return PaymentCore(TransactionType.CREDIT, amount, sender)
                }
            }
            CREDIT_AMOUNT_RECEIVED_FROM_REGEX.find(source)?.let { match ->
                val amount = parsePaise(match.groupValues[1])
                if (amount != null && amount > 0L) {
                    return PaymentCore(TransactionType.CREDIT, amount, match.groupValues[2])
                }
            }
            CREDIT_CREDITED_FROM_REGEX.find(source)?.let { match ->
                val amount = parsePaise(match.groupValues[1])
                if (amount != null && amount > 0L) {
                    val sender = match.groupValues.getOrNull(2)?.takeIf { it.isNotBlank() }
                        ?: extractSplitFromSender(detailText, text)
                    return PaymentCore(TransactionType.CREDIT, amount, sender)
                }
            }
        }

        // 3. Check debit patterns on single strings or split title + detail/text
        for (source in candidates) {
            DEBIT_PAYMENT_OF_TO_REGEX.find(source)?.let { match ->
                val amount = parsePaise(match.groupValues[1])
                if (amount != null && amount > 0L) {
                    return PaymentCore(TransactionType.DEBIT, amount, match.groupValues[2])
                }
            }
            DEBIT_AMOUNT_PAID_TO_REGEX.find(source)?.let { match ->
                val amount = parsePaise(match.groupValues[1])
                if (amount != null && amount > 0L) {
                    return PaymentCore(TransactionType.DEBIT, amount, match.groupValues[2])
                }
            }
            DEBIT_PAID_TO_REGEX.find(source)?.let { match ->
                val amount = parsePaise(match.groupValues[1])
                if (amount != null && amount > 0L) {
                    val directMerchant = match.groupValues.getOrNull(2)?.takeIf { it.isNotBlank() }
                    val splitMerchant = directMerchant
                        ?: extractSplitToMerchant(detailText, text)
                        ?: title.takeIf {
                            source != title && !isGenericNotificationTitle(it) && !DEBIT_PAID_TO_REGEX.containsMatchIn(it)
                        }
                    return PaymentCore(TransactionType.DEBIT, amount, splitMerchant)
                }
            }
        }

        return null
    }

    private fun extractSplitToMerchant(detailText: String, text: String): String? {
        for (candidate in listOf(detailText, text)) {
            if (candidate.isBlank()) continue
            DEBIT_SPLIT_TO_MERCHANT_REGEX.find(candidate)?.let { match ->
                val value = match.groupValues[1]
                if (value.isNotBlank()) return value
            }
        }
        return null
    }

    private fun extractSplitFromSender(detailText: String, text: String): String? {
        for (candidate in listOf(detailText, text)) {
            if (candidate.isBlank()) continue
            CREDIT_SPLIT_FROM_SENDER_REGEX.find(candidate)?.let { match ->
                val value = match.groupValues[1]
                if (value.isNotBlank()) return value
            }
        }
        return null
    }

    private fun isGenericNotificationTitle(title: String): Boolean {
        val normalized = title.trim().lowercase()
        return normalized in NON_MERCHANT_TITLES ||
            normalized.startsWith("paid ") ||
            normalized.startsWith("you paid ") ||
            normalized.startsWith("received ") ||
            normalized.startsWith("sent ")
    }

    private fun parsePaise(amountStr: String): Long? {
        val cleaned = amountStr.replace(",", "").trim()
        if (cleaned.isEmpty()) return null
        return runCatching {
            BigDecimal(cleaned).multiply(BigDecimal(100)).toLong()
        }.getOrNull()
    }

    private fun cleanMerchantName(raw: String): String {
        if (raw.isBlank()) return "Unknown"
        val stopMatch = MERCHANT_STOP_REGEX.find(raw)
        val cut = if (stopMatch != null) raw.substring(0, stopMatch.range.first) else raw

        var cleaned = cut
            .trim()
            .trimStart('.', ',', ':', ';', '-', '?', '!', '•', '|', ' ')
            .trimEnd('.', ',', ':', ';', '-', '?', '!', '•', '|', ' ')
            .replace(Regex("""\s+"""), " ")
            .trim()

        if (cleaned.length > 50) {
            cleaned = cleaned.substring(0, 50).trim()
                .trimEnd('.', ',', ':', ';', '-', '?', '!', '•', '|', ' ')
        }
        return if (cleaned.isBlank()) "Unknown" else cleaned
    }

    private fun extractBankName(combinedText: String, appLabel: String): String {
        if (UPI_LITE_REGEX.containsMatchIn(combinedText)) {
            return "UPI Lite"
        }

        val clauseMatch = BANK_CLAUSE_REGEX.find(combinedText)
        if (clauseMatch != null) {
            val rawBankClause = clauseMatch.groupValues[1]
            // Cut off trailing bullets, masked digits, or secondary details
            val bankSegment = rawBankClause
                .split('•', '|', '\n', '\r')
                .firstOrNull()
                .orEmpty()
                .replace(Regex("""(?i)\b(?:a/c|account|ending\s+in)\b.*$"""), "")
                .replace(Regex("""[xX*•]{2,}\d*"""), "")
                .replace(Regex("""\d{4,}"""), "")
                .trim()

            if (bankSegment.isNotBlank() && !bankSegment.equals("upi", ignoreCase = true)) {
                for ((regex, normalizedCode) in BANK_NORMALIZATION_RULES) {
                    if (regex.containsMatchIn(bankSegment)) {
                        return normalizedCode
                    }
                }
                val cleanedFallback = bankSegment
                    .trim('.', ',', ':', ';', '-', ' ')
                    .replace(Regex("""\s+"""), " ")
                if (cleanedFallback.isNotBlank()) {
                    return cleanedFallback.uppercase()
                }
            }
        }

        return appLabel
    }
}
