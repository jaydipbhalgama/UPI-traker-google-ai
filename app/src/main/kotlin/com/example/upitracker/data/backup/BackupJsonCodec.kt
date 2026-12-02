package com.example.upitracker.data.backup

import com.example.upitracker.data.local.entity.Budget
import com.example.upitracker.data.local.entity.MerchantAlias
import com.example.upitracker.data.local.entity.MerchantRule
import com.example.upitracker.data.local.entity.Transaction
import com.example.upitracker.data.local.entity.TransactionType
import com.example.upitracker.domain.budget.MAX_BUDGET_PAISE

/**
 * Pure Kotlin RFC-8259 JSON serializer/parser for `.utbk` backup files.
 * Preserves exact 64-bit `Long` integers without floating-point intermediaries.
 */
object BackupJsonCodec {

    private const val MAX_JSON_DEPTH = 32

    fun encodeEnvelope(envelope: BackupEnvelope): String {
        val sb = StringBuilder(4096)
        writeObject(sb) {
            appendField("format", envelope.format)
            appendComma(sb)
            appendField("version", envelope.version.toLong())
            appendComma(sb)
            appendField("createdAt", envelope.createdAt)
            appendComma(sb)
            when (envelope) {
                is BackupEnvelope.Plain -> {
                    appendField("encrypted", false)
                    appendComma(sb)
                    appendKey(sb, "payload")
                    writePayload(sb, envelope.payload)
                }
                is BackupEnvelope.Encrypted -> {
                    appendField("encrypted", true)
                    appendComma(sb)
                    appendKey(sb, "crypto")
                    writeCryptoHeader(sb, envelope.crypto)
                }
            }
        }
        return sb.toString()
    }

    fun encodePayload(payload: BackupPayload): String {
        val sb = StringBuilder(4096)
        writePayload(sb, payload)
        return sb.toString()
    }

    fun decodeEnvelope(jsonText: String): BackupEnvelope {
        val root = parseRootObject(jsonText, "Backup file")
        val format = root.requireString("format")
        if (format != BackupFormat.FORMAT_ID) {
            throw InvalidBackupFormatException("Not a valid UPI Tracker backup file")
        }

        val version = root.requireInt("version")
        if (version > BackupFormat.CURRENT_VERSION) {
            throw UnsupportedBackupVersionException(version)
        }
        if (version < 1) {
            throw InvalidBackupFormatException("Invalid backup version: $version")
        }

        val createdAt = root.requireNonNegativeLong("createdAt")
        val encrypted = root.requireBoolean("encrypted")

        return if (encrypted) {
            val cryptoObj = root.requireObject("crypto")
            val header = BackupCryptoHeader(
                kdf = cryptoObj.requireNonBlankString("kdf"),
                iterations = cryptoObj.requireInt("iterations"),
                saltBase64 = cryptoObj.requireNonBlankString("salt"),
                ivBase64 = cryptoObj.requireNonBlankString("iv"),
                cipher = cryptoObj.requireNonBlankString("cipher"),
                ciphertextBase64 = cryptoObj.requireNonBlankString("ciphertext")
            )
            BackupEnvelope.Encrypted(
                format = format,
                version = version,
                createdAt = createdAt,
                crypto = header
            )
        } else {
            val payloadObj = root.requireObject("payload")
            val payload = parsePayloadObject(payloadObj)
            BackupEnvelope.Plain(
                format = format,
                version = version,
                createdAt = createdAt,
                payload = payload
            )
        }
    }

    fun decodePayload(jsonText: String): BackupPayload {
        val root = parseRootObject(jsonText, "Decrypted backup payload")
        return parsePayloadObject(root)
    }

    fun validatePayload(payload: BackupPayload) {
        if (payload.version > BackupFormat.CURRENT_VERSION) {
            throw UnsupportedBackupVersionException(payload.version)
        }
        if (payload.version < 1 || payload.createdAt < 0L) {
            throw InvalidBackupFormatException("Invalid backup metadata")
        }
        payload.transactions.forEachIndexed { index, tx ->
            if (tx.amountPaise <= 0L) {
                throw InvalidBackupFormatException("Transaction #$index has invalid amount")
            }
            if (tx.timestamp <= 0L) {
                throw InvalidBackupFormatException("Transaction #$index has invalid timestamp")
            }
            if (tx.merchant.isBlank()) {
                throw InvalidBackupFormatException("Transaction #$index has blank merchant")
            }
            if (tx.category.isBlank()) {
                throw InvalidBackupFormatException("Transaction #$index has blank category")
            }
            if (tx.smsHash.isBlank()) {
                throw InvalidBackupFormatException("Transaction #$index is missing smsHash")
            }
        }
        payload.merchantRules.forEachIndexed { index, rule ->
            if (rule.merchantKey.isBlank() || rule.category.isBlank() || rule.updatedAt < 0L) {
                throw InvalidBackupFormatException("Merchant rule #$index is invalid")
            }
        }
        payload.merchantAliases.forEachIndexed { index, alias ->
            if (alias.aliasKey.isBlank() || alias.canonicalName.isBlank() || alias.updatedAt < 0L) {
                throw InvalidBackupFormatException("Merchant alias #$index is invalid")
            }
        }
        payload.budgets.forEachIndexed { index, budget ->
            if (budget.budgetKey.isBlank() ||
                budget.limitPaise !in 1L..MAX_BUDGET_PAISE ||
                budget.updatedAt < 0L
            ) {
                throw InvalidBackupFormatException("Budget #$index is invalid")
            }
        }
    }

    private fun parsePayloadObject(obj: Map<String, JsonValue>): BackupPayload {
        val version = obj.requireInt("version")
        if (version > BackupFormat.CURRENT_VERSION) {
            throw UnsupportedBackupVersionException(version)
        }
        if (version < 1) {
            throw InvalidBackupFormatException("Invalid backup payload version: $version")
        }
        val createdAt = obj.requireNonNegativeLong("createdAt")

        val transactions = obj.requireArray("transactions").map { elem ->
            val txObj = elem.asObject("transaction entry")
            val typeStr = txObj.requireNonBlankString("type")
            val type = try {
                TransactionType.valueOf(typeStr)
            } catch (_: IllegalArgumentException) {
                throw InvalidBackupFormatException("Unknown transaction type: $typeStr")
            }
            Transaction(
                id = 0L,
                amountPaise = txObj.requirePositiveLong("amountPaise"),
                type = type,
                merchant = txObj.requireNonBlankString("merchant"),
                category = txObj.requireNonBlankString("category"),
                timestamp = txObj.requirePositiveLong("timestamp"),
                bankName = txObj.optionalStringOrNull("bankName"),
                balanceAfterPaise = txObj.optionalLongOrNull("balanceAfterPaise"),
                smsHash = txObj.requireNonBlankString("smsHash"),
                note = txObj.optionalStringOrNull("note")
            )
        }

        val rules = obj.requireArray("merchantRules").map { elem ->
            val ruleObj = elem.asObject("merchant rule entry")
            MerchantRule(
                merchantKey = ruleObj.requireNonBlankString("merchantKey"),
                category = ruleObj.requireNonBlankString("category"),
                updatedAt = ruleObj.requireNonNegativeLong("updatedAt")
            )
        }

        val aliases = obj.optionalArray("merchantAliases").map { elem ->
            val aliasObj = elem.asObject("merchant alias entry")
            MerchantAlias(
                aliasKey = aliasObj.requireNonBlankString("aliasKey"),
                canonicalName = aliasObj.requireNonBlankString("canonicalName"),
                updatedAt = aliasObj.requireNonNegativeLong("updatedAt")
            )
        }

        val budgets = obj.requireArray("budgets").map { elem ->
            val budgetObj = elem.asObject("budget entry")
            val limitPaise = budgetObj.requireLong("limitPaise")
            if (limitPaise !in 1L..MAX_BUDGET_PAISE) {
                throw InvalidBackupFormatException("Budget limit out of range: $limitPaise")
            }
            Budget(
                budgetKey = budgetObj.requireNonBlankString("budgetKey"),
                limitPaise = limitPaise,
                updatedAt = budgetObj.requireNonNegativeLong("updatedAt")
            )
        }

        val settingsObj = obj.requireObject("settings")
        val dismissed = settingsObj.optionalArray("dismissedRecurringMerchants")
            .map { elem -> elem.asString("dismissed recurring merchant").trim().lowercase() }
            .filter { it.isNotEmpty() }
            .toSet()
        val settings = BackupSettings(
            dailySummaryEnabled = settingsObj.requireBoolean("dailySummaryEnabled"),
            upiNotificationCaptureEnabled = settingsObj.requireBoolean("upiNotificationCaptureEnabled"),
            dismissedRecurringMerchants = dismissed
        )

        val payload = BackupPayload(
            version = version,
            createdAt = createdAt,
            transactions = transactions,
            merchantRules = rules,
            merchantAliases = aliases,
            budgets = budgets,
            settings = settings
        )
        validatePayload(payload)
        return payload
    }

    private fun writeCryptoHeader(sb: StringBuilder, crypto: BackupCryptoHeader) {
        writeObject(sb) {
            appendField("kdf", crypto.kdf)
            appendComma(sb)
            appendField("iterations", crypto.iterations.toLong())
            appendComma(sb)
            appendField("salt", crypto.saltBase64)
            appendComma(sb)
            appendField("iv", crypto.ivBase64)
            appendComma(sb)
            appendField("cipher", crypto.cipher)
            appendComma(sb)
            appendField("ciphertext", crypto.ciphertextBase64)
        }
    }

    private fun writePayload(sb: StringBuilder, payload: BackupPayload) {
        writeObject(sb) {
            appendField("version", payload.version.toLong())
            appendComma(sb)
            appendField("createdAt", payload.createdAt)
            appendComma(sb)

            appendKey(sb, "transactions")
            writeArray(sb, payload.transactions) { tx ->
                writeObject(sb) {
                    appendField("amountPaise", tx.amountPaise)
                    appendComma(sb)
                    appendField("type", tx.type.name)
                    appendComma(sb)
                    appendField("merchant", tx.merchant)
                    appendComma(sb)
                    appendField("category", tx.category)
                    appendComma(sb)
                    appendField("timestamp", tx.timestamp)
                    appendComma(sb)
                    appendNullableField("bankName", tx.bankName)
                    appendComma(sb)
                    appendNullableLongField("balanceAfterPaise", tx.balanceAfterPaise)
                    appendComma(sb)
                    appendField("smsHash", tx.smsHash)
                    appendComma(sb)
                    appendNullableField("note", tx.note)
                }
            }
            appendComma(sb)

            appendKey(sb, "merchantRules")
            writeArray(sb, payload.merchantRules) { rule ->
                writeObject(sb) {
                    appendField("merchantKey", rule.merchantKey)
                    appendComma(sb)
                    appendField("category", rule.category)
                    appendComma(sb)
                    appendField("updatedAt", rule.updatedAt)
                }
            }
            appendComma(sb)

            appendKey(sb, "merchantAliases")
            writeArray(sb, payload.merchantAliases) { alias ->
                writeObject(sb) {
                    appendField("aliasKey", alias.aliasKey)
                    appendComma(sb)
                    appendField("canonicalName", alias.canonicalName)
                    appendComma(sb)
                    appendField("updatedAt", alias.updatedAt)
                }
            }
            appendComma(sb)

            appendKey(sb, "budgets")
            writeArray(sb, payload.budgets) { budget ->
                writeObject(sb) {
                    appendField("budgetKey", budget.budgetKey)
                    appendComma(sb)
                    appendField("limitPaise", budget.limitPaise)
                    appendComma(sb)
                    appendField("updatedAt", budget.updatedAt)
                }
            }
            appendComma(sb)

            appendKey(sb, "settings")
            writeObject(sb) {
                appendField("dailySummaryEnabled", payload.settings.dailySummaryEnabled)
                appendComma(sb)
                appendField("upiNotificationCaptureEnabled", payload.settings.upiNotificationCaptureEnabled)
                appendComma(sb)
                appendKey(sb, "dismissedRecurringMerchants")
                writeArray(sb, payload.settings.dismissedRecurringMerchants.sorted()) { item ->
                    writeJsonString(sb, item)
                }
            }
        }
    }

    private fun parseRootObject(jsonText: String, label: String): Map<String, JsonValue> {
        val trimmed = jsonText.removePrefix("\uFEFF")
        val value = try {
            JsonParser(trimmed).parseRoot()
        } catch (e: InvalidBackupFormatException) {
            throw e
        } catch (e: Exception) {
            throw InvalidBackupFormatException("$label is not valid JSON", e)
        }
        return value.asObject(label)
    }

    // ── JSON Serialization Helpers ────────────────────────────────────────

    private inline fun writeObject(sb: StringBuilder, block: JsonObjectWriter.() -> Unit) {
        sb.append('{')
        JsonObjectWriter(sb).block()
        sb.append('}')
    }

    private inline fun <T> writeArray(
        sb: StringBuilder,
        items: List<T>,
        writeItem: (T) -> Unit
    ) {
        sb.append('[')
        items.forEachIndexed { index, item ->
            if (index > 0) sb.append(',')
            writeItem(item)
        }
        sb.append(']')
    }

    private class JsonObjectWriter(private val sb: StringBuilder) {
        fun appendField(key: String, value: String) {
            appendKey(sb, key)
            writeJsonString(sb, value)
        }

        fun appendField(key: String, value: Long) {
            appendKey(sb, key)
            sb.append(value)
        }

        fun appendField(key: String, value: Boolean) {
            appendKey(sb, key)
            sb.append(if (value) "true" else "false")
        }

        fun appendNullableField(key: String, value: String?) {
            appendKey(sb, key)
            if (value == null) sb.append("null") else writeJsonString(sb, value)
        }

        fun appendNullableLongField(key: String, value: Long?) {
            appendKey(sb, key)
            if (value == null) sb.append("null") else sb.append(value)
        }
    }

    private fun appendKey(sb: StringBuilder, key: String) {
        writeJsonString(sb, key)
        sb.append(':')
    }

    private fun appendComma(sb: StringBuilder) {
        sb.append(',')
    }

    private fun writeJsonString(sb: StringBuilder, value: String) {
        sb.append('"')
        for (ch in value) {
            when (ch) {
                '"' -> sb.append("\\\"")
                '\\' -> sb.append("\\\\")
                '\b' -> sb.append("\\b")
                '\u000C' -> sb.append("\\f")
                '\n' -> sb.append("\\n")
                '\r' -> sb.append("\\r")
                '\t' -> sb.append("\\t")
                else -> {
                    if (ch.code < 0x20) {
                        sb.append("\\u")
                        val hex = ch.code.toString(16).padStart(4, '0')
                        sb.append(hex)
                    } else {
                        sb.append(ch)
                    }
                }
            }
        }
        sb.append('"')
    }

    // ── Typed JSON AST & Validation Helpers ───────────────────────────────

    private sealed interface JsonValue {
        data object Null : JsonValue
        data class Bool(val value: Boolean) : JsonValue
        data class Num(val raw: String) : JsonValue
        data class Str(val value: String) : JsonValue
        data class Arr(val items: List<JsonValue>) : JsonValue
        data class Obj(val fields: Map<String, JsonValue>) : JsonValue
    }

    private fun JsonValue.asObject(context: String): Map<String, JsonValue> =
        (this as? JsonValue.Obj)?.fields
            ?: throw InvalidBackupFormatException("Expected object for $context")

    private fun JsonValue.asString(context: String): String =
        (this as? JsonValue.Str)?.value
            ?: throw InvalidBackupFormatException("Expected text for $context")

    private fun Map<String, JsonValue>.requireObject(key: String): Map<String, JsonValue> =
        (this[key] as? JsonValue.Obj)?.fields
            ?: throw InvalidBackupFormatException("Missing or invalid object '$key'")

    private fun Map<String, JsonValue>.requireArray(key: String): List<JsonValue> =
        (this[key] as? JsonValue.Arr)?.items
            ?: throw InvalidBackupFormatException("Missing or invalid array '$key'")

    private fun Map<String, JsonValue>.optionalArray(key: String): List<JsonValue> {
        val raw = this[key] ?: return emptyList()
        if (raw is JsonValue.Null) return emptyList()
        return (raw as? JsonValue.Arr)?.items
            ?: throw InvalidBackupFormatException("Invalid array '$key'")
    }

    private fun Map<String, JsonValue>.requireString(key: String): String =
        (this[key] as? JsonValue.Str)?.value
            ?: throw InvalidBackupFormatException("Missing or invalid string '$key'")

    private fun Map<String, JsonValue>.requireNonBlankString(key: String): String =
        requireString(key).also {
            if (it.isBlank()) throw InvalidBackupFormatException("Field '$key' must not be blank")
        }

    private fun Map<String, JsonValue>.optionalStringOrNull(key: String): String? {
        val raw = this[key] ?: return null
        if (raw is JsonValue.Null) return null
        return (raw as? JsonValue.Str)?.value
            ?: throw InvalidBackupFormatException("Field '$key' must be text or null")
    }

    private fun Map<String, JsonValue>.requireBoolean(key: String): Boolean =
        (this[key] as? JsonValue.Bool)?.value
            ?: throw InvalidBackupFormatException("Missing or invalid boolean '$key'")

    private fun Map<String, JsonValue>.requireLong(key: String): Long {
        val raw = (this[key] as? JsonValue.Num)?.raw
            ?: throw InvalidBackupFormatException("Missing or invalid integer '$key'")
        return raw.toLongOrNull()
            ?: throw InvalidBackupFormatException("Field '$key' is not an exact 64-bit integer: $raw")
    }

    private fun Map<String, JsonValue>.requirePositiveLong(key: String): Long =
        requireLong(key).also {
            if (it <= 0L) throw InvalidBackupFormatException("Field '$key' must be positive")
        }

    private fun Map<String, JsonValue>.requireNonNegativeLong(key: String): Long =
        requireLong(key).also {
            if (it < 0L) throw InvalidBackupFormatException("Field '$key' must not be negative")
        }

    private fun Map<String, JsonValue>.optionalLongOrNull(key: String): Long? {
        val raw = this[key] ?: return null
        if (raw is JsonValue.Null) return null
        val num = (raw as? JsonValue.Num)?.raw
            ?: throw InvalidBackupFormatException("Field '$key' must be an integer or null")
        return num.toLongOrNull()
            ?: throw InvalidBackupFormatException("Field '$key' is not an exact 64-bit integer: $num")
    }

    private fun Map<String, JsonValue>.requireInt(key: String): Int {
        val longVal = requireLong(key)
        if (longVal < Int.MIN_VALUE || longVal > Int.MAX_VALUE) {
            throw InvalidBackupFormatException("Field '$key' overflows 32-bit integer: $longVal")
        }
        return longVal.toInt()
    }

    // ── Recursive Descent RFC-8259 Parser ─────────────────────────────────

    private class JsonParser(private val text: String) {
        private var pos = 0

        fun parseRoot(): JsonValue {
            skipWhitespace()
            if (pos >= text.length) {
                throw InvalidBackupFormatException("Backup file is empty")
            }
            val value = parseValue(depth = 0)
            skipWhitespace()
            if (pos != text.length) {
                throw InvalidBackupFormatException("Unexpected trailing characters in backup file")
            }
            return value
        }

        private fun parseValue(depth: Int): JsonValue {
            if (depth > MAX_JSON_DEPTH) {
                throw InvalidBackupFormatException("Backup JSON nesting exceeds limit")
            }
            skipWhitespace()
            if (pos >= text.length) {
                throw InvalidBackupFormatException("Unexpected end of JSON")
            }
            return when (val ch = text[pos]) {
                '{' -> parseObject(depth + 1)
                '[' -> parseArray(depth + 1)
                '"' -> JsonValue.Str(parseString())
                't' -> parseLiteral("true", JsonValue.Bool(true))
                'f' -> parseLiteral("false", JsonValue.Bool(false))
                'n' -> parseLiteral("null", JsonValue.Null)
                '-', in '0'..'9' -> JsonValue.Num(parseNumberLexeme())
                else -> throw InvalidBackupFormatException("Unexpected token '$ch' at index $pos")
            }
        }

        private fun parseObject(depth: Int): JsonValue.Obj {
            pos++ // '{'
            skipWhitespace()
            val map = LinkedHashMap<String, JsonValue>()
            if (peek('}')) {
                pos++
                return JsonValue.Obj(map)
            }
            while (true) {
                skipWhitespace()
                if (!peek('"')) {
                    throw InvalidBackupFormatException("Expected object key string at index $pos")
                }
                val key = parseString()
                skipWhitespace()
                expect(':')
                val value = parseValue(depth)
                map[key] = value
                skipWhitespace()
                when {
                    peek(',') -> pos++
                    peek('}') -> {
                        pos++
                        return JsonValue.Obj(map)
                    }
                    else -> throw InvalidBackupFormatException("Expected ',' or '}' at index $pos")
                }
            }
        }

        private fun parseArray(depth: Int): JsonValue.Arr {
            pos++ // '['
            skipWhitespace()
            val list = ArrayList<JsonValue>()
            if (peek(']')) {
                pos++
                return JsonValue.Arr(list)
            }
            while (true) {
                list.add(parseValue(depth))
                skipWhitespace()
                when {
                    peek(',') -> pos++
                    peek(']') -> {
                        pos++
                        return JsonValue.Arr(list)
                    }
                    else -> throw InvalidBackupFormatException("Expected ',' or ']' at index $pos")
                }
            }
        }

        private fun parseString(): String {
            expect('"')
            val sb = StringBuilder()
            while (pos < text.length) {
                val ch = text[pos++]
                when {
                    ch == '"' -> return sb.toString()
                    ch == '\\' -> {
                        if (pos >= text.length) {
                            throw InvalidBackupFormatException("Unterminated string escape")
                        }
                        when (val esc = text[pos++]) {
                            '"' -> sb.append('"')
                            '\\' -> sb.append('\\')
                            '/' -> sb.append('/')
                            'b' -> sb.append('\b')
                            'f' -> sb.append('\u000C')
                            'n' -> sb.append('\n')
                            'r' -> sb.append('\r')
                            't' -> sb.append('\t')
                            'u' -> {
                                if (pos + 4 > text.length) {
                                    throw InvalidBackupFormatException("Incomplete unicode escape")
                                }
                                val hex = text.substring(pos, pos + 4)
                                val codeUnit = hex.toIntOrNull(16)
                                    ?: throw InvalidBackupFormatException("Invalid unicode escape \\u$hex")
                                pos += 4
                                sb.append(codeUnit.toChar())
                            }
                            else -> throw InvalidBackupFormatException("Invalid escape sequence \\$esc")
                        }
                    }
                    ch.code < 0x20 -> throw InvalidBackupFormatException("Unescaped control character in string")
                    else -> sb.append(ch)
                }
            }
            throw InvalidBackupFormatException("Unterminated JSON string")
        }

        private fun parseLiteral(expected: String, result: JsonValue): JsonValue {
            if (!text.regionMatches(pos, expected, 0, expected.length)) {
                throw InvalidBackupFormatException("Invalid JSON literal at index $pos")
            }
            pos += expected.length
            return result
        }

        private fun parseNumberLexeme(): String {
            val start = pos
            if (peek('-')) pos++
            if (pos >= text.length) {
                throw InvalidBackupFormatException("Incomplete number at index $start")
            }
            if (text[pos] == '0') {
                pos++
            } else if (text[pos] in '1'..'9') {
                while (pos < text.length && text[pos] in '0'..'9') pos++
            } else {
                throw InvalidBackupFormatException("Invalid number at index $start")
            }
            if (pos < text.length && text[pos] == '.') {
                pos++
                if (pos >= text.length || text[pos] !in '0'..'9') {
                    throw InvalidBackupFormatException("Invalid fractional number at index $start")
                }
                while (pos < text.length && text[pos] in '0'..'9') pos++
            }
            if (pos < text.length && (text[pos] == 'e' || text[pos] == 'E')) {
                pos++
                if (pos < text.length && (text[pos] == '+' || text[pos] == '-')) pos++
                if (pos >= text.length || text[pos] !in '0'..'9') {
                    throw InvalidBackupFormatException("Invalid exponent at index $start")
                }
                while (pos < text.length && text[pos] in '0'..'9') pos++
            }
            return text.substring(start, pos)
        }

        private fun skipWhitespace() {
            while (pos < text.length) {
                when (text[pos]) {
                    ' ', '\t', '\r', '\n' -> pos++
                    else -> return
                }
            }
        }

        private fun peek(expected: Char): Boolean = pos < text.length && text[pos] == expected

        private fun expect(expected: Char) {
            if (pos >= text.length || text[pos] != expected) {
                throw InvalidBackupFormatException("Expected '$expected' at index $pos")
            }
            pos++
        }
    }
}
