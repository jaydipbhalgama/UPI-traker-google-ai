package com.example.upitracker.data.backup

import com.example.upitracker.data.local.entity.Budget
import com.example.upitracker.data.local.entity.MerchantAlias
import com.example.upitracker.data.local.entity.MerchantRule
import com.example.upitracker.data.local.entity.Transaction
import com.example.upitracker.data.local.entity.TransactionType
import com.example.upitracker.domain.budget.MAX_BUDGET_PAISE
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BackupJsonCodecTest {

    @Test
    fun `plain envelope round-trip preserves exact Long paise and special characters`() {
        val payload = BackupPayload(
            version = BackupFormat.CURRENT_VERSION,
            createdAt = 1_764_672_000_000L,
            transactions = listOf(
                Transaction(
                    id = 42L,
                    amountPaise = 999_999_999_999L,
                    type = TransactionType.DEBIT,
                    merchant = "Cafe \"Brew & Co\" \\ Test\nLine",
                    category = "Food & Dining",
                    timestamp = 1_764_600_123_456L,
                    bankName = "HDFC",
                    balanceAfterPaise = 123_456_789_012L,
                    smsHash = "hash-1",
                    note = "Lunch\twith team"
                ),
                Transaction(
                    id = 99L,
                    amountPaise = 1L,
                    type = TransactionType.CREDIT,
                    merchant = "Refund UPI",
                    category = "Income",
                    timestamp = 1_764_600_999_999L,
                    bankName = null,
                    balanceAfterPaise = null,
                    smsHash = "hash-2",
                    note = null
                )
            ),
            merchantRules = listOf(
                MerchantRule(
                    merchantKey = "zomato",
                    category = "Food & Dining",
                    updatedAt = 1_764_600_000_000L
                )
            ),
            merchantAliases = listOf(
                MerchantAlias(
                    aliasKey = "zomato media pvt",
                    canonicalName = "Zomato",
                    updatedAt = 1_764_600_000_000L
                )
            ),
            budgets = listOf(
                Budget(
                    budgetKey = Budget.TOTAL_BUDGET_KEY,
                    limitPaise = MAX_BUDGET_PAISE,
                    updatedAt = 1_764_600_000_000L
                )
            ),
            settings = BackupSettings(
                dailySummaryEnabled = false,
                upiNotificationCaptureEnabled = true,
                dismissedRecurringMerchants = setOf("netflix", "jiofiber")
            )
        )

        val encoded = BackupJsonCodec.encodeEnvelope(
            BackupEnvelope.Plain(createdAt = payload.createdAt, payload = payload)
        )
        val decoded = BackupJsonCodec.decodeEnvelope(encoded) as BackupEnvelope.Plain

        assertEquals(BackupFormat.FORMAT_ID, decoded.format)
        assertEquals(1, decoded.version)
        assertEquals(payload.createdAt, decoded.createdAt)
        assertEquals(2, decoded.payload.transactions.size)

        // IDs are intentionally reset to 0 on restore so Room assigns fresh PKs cleanly
        val first = decoded.payload.transactions[0]
        assertEquals(0L, first.id)
        assertEquals(999_999_999_999L, first.amountPaise)
        assertEquals(123_456_789_012L, first.balanceAfterPaise)
        assertEquals("Cafe \"Brew & Co\" \\ Test\nLine", first.merchant)
        assertEquals("Lunch\twith team", first.note)

        val second = decoded.payload.transactions[1]
        assertEquals(TransactionType.CREDIT, second.type)
        assertNull(second.bankName)
        assertNull(second.balanceAfterPaise)
        assertNull(second.note)

        assertEquals(payload.merchantRules, decoded.payload.merchantRules)
        assertEquals(payload.merchantAliases, decoded.payload.merchantAliases)
        assertEquals(payload.budgets, decoded.payload.budgets)
        assertEquals(payload.settings, decoded.payload.settings)
    }

    @Test(expected = UnsupportedBackupVersionException::class)
    fun `rejects newer backup format version`() {
        val json = """
            {
              "format": "${BackupFormat.FORMAT_ID}",
              "version": 99,
              "createdAt": 1700000000000,
              "encrypted": false,
              "payload": {}
            }
        """.trimIndent()
        BackupJsonCodec.decodeEnvelope(json)
    }

    @Test(expected = InvalidBackupFormatException::class)
    fun `rejects non-integer floating-point amountPaise`() {
        val json = """
            {
              "format": "${BackupFormat.FORMAT_ID}",
              "version": 1,
              "createdAt": 1700000000000,
              "encrypted": false,
              "payload": {
                "version": 1,
                "createdAt": 1700000000000,
                "transactions": [
                  {
                    "amountPaise": 125.50,
                    "type": "DEBIT",
                    "merchant": "Zomato",
                    "category": "Food & Dining",
                    "timestamp": 1700000000000,
                    "bankName": null,
                    "balanceAfterPaise": null,
                    "smsHash": "abc",
                    "note": null
                  }
                ],
                "merchantRules": [],
                "merchantAliases": [],
                "budgets": [],
                "settings": {
                  "dailySummaryEnabled": true,
                  "upiNotificationCaptureEnabled": true,
                  "dismissedRecurringMerchants": []
                }
              }
            }
        """.trimIndent()
        BackupJsonCodec.decodeEnvelope(json)
    }

    @Test(expected = InvalidBackupFormatException::class)
    fun `rejects unrelated JSON object`() {
        BackupJsonCodec.decodeEnvelope("""{"hello": "world"}""")
    }

    @Test(expected = InvalidBackupFormatException::class)
    fun `rejects trailing garbage after JSON`() {
        val valid = BackupJsonCodec.encodeEnvelope(
            BackupEnvelope.Encrypted(
                createdAt = 100L,
                crypto = BackupCryptoHeader(
                    kdf = BackupFormat.KDF_PBKDF2_SHA256,
                    iterations = 120_000,
                    saltBase64 = "c2FsdHNhbHRzYWx0c2FsdA==",
                    ivBase64 = "aXZpdml2aXZpdml2",
                    cipher = BackupFormat.CIPHER_AES_GCM,
                    ciphertextBase64 = "Y2lwaGVydGV4dGNpcGhlcnRleHQ="
                )
            )
        )
        assertTrue(valid.startsWith("{"))
        BackupJsonCodec.decodeEnvelope("$valid trailing")
    }
}
