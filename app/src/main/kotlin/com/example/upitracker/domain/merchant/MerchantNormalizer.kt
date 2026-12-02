package com.example.upitracker.domain.merchant

import com.example.upitracker.data.category.AutoCategorizer
import java.util.Locale

data class MerchantClusterSuggestion(
    val suggestedName: String,
    val variants: List<String>
)

/**
 * Pure Kotlin merchant normalization and alias suggestion engine.
 *
 * Groups fragmented payment gateway / VPA merchant strings (e.g.
 * "ZOMATO", "Zomato Limited", "ZOMATO MEDIA PVT") into suggested canonical
 * display names while leaving unrelated merchants separate.
 */
object MerchantNormalizer {

    private val SUFFIX_TOKENS = setOf(
        "pvt", "ltd", "limited", "private", "india", "ind",
        "payments", "payment", "pay", "upi",
        "technologies", "technology", "tech",
        "services", "service", "solutions", "solution",
        "online", "enterprises", "enterprise", "commerce",
        "retail", "media", "communications", "communication",
        "foods", "food", "inc", "llc", "llp", "co", "corp",
        "corporation", "store", "stores", "mart", "app"
    )

    private val NON_ALNUM_REGEX = Regex("""[^a-z0-9]+""")
    private val VPA_REGEX = Regex("""^[a-z0-9._\-]+@[a-z0-9._\-]+$""")
    private val PURE_DIGITS_REGEX = Regex("""^\d+$""")

    /**
     * Resolves [rawMerchant] against [aliasMap] keyed by [AutoCategorizer.merchantKey].
     */
    fun resolveMerchant(rawMerchant: String, aliasMap: Map<String, String>): String {
        val trimmed = rawMerchant.trim()
        if (trimmed.isEmpty()) return rawMerchant
        val key = AutoCategorizer.merchantKey(trimmed)
        return aliasMap[key]?.takeIf { it.isNotBlank() } ?: trimmed
    }

    /**
     * Produces a normalized grouping stem used strictly for clustering suggestions.
     */
    fun normalizeCoreKey(rawMerchant: String): String {
        val trimmed = rawMerchant.trim().lowercase(Locale.ROOT)
        if (trimmed.isBlank() || trimmed == "unknown") return ""

        val base = if (VPA_REGEX.matches(trimmed)) {
            val localPart = trimmed.substringBefore('@')
            if (PURE_DIGITS_REGEX.matches(localPart)) {
                return ""
            }
            localPart
        } else {
            trimmed
        }

        val rawTokens = base
            .split(NON_ALNUM_REGEX)
            .filter { it.isNotBlank() && !PURE_DIGITS_REGEX.matches(it) }

        if (rawTokens.isEmpty()) return ""

        val filtered = rawTokens.toMutableList()
        while (filtered.size > 1 && filtered.last() in SUFFIX_TOKENS) {
            filtered.removeAt(filtered.lastIndex)
        }
        // Drop standalone domain TLDs like "com" or "in" when preceded by brand name
        while (filtered.size > 1 && (filtered.last() == "com" || filtered.last() == "in")) {
            filtered.removeAt(filtered.lastIndex)
        }

        val core = filtered.joinToString(" ").trim()
        return if (core.length < 2 || PURE_DIGITS_REGEX.matches(core)) "" else core
    }

    /**
     * Picks the cleanest canonical display name for a group of [variants].
     */
    fun suggestCanonicalName(variants: List<String>): String {
        val cleaned = variants.map { it.trim() }.filter { it.isNotBlank() }
        if (cleaned.isEmpty()) return ""

        val nonVpa = cleaned.filterNot { '@' in it }
        val pool = if (nonVpa.isNotEmpty()) nonVpa else cleaned

        val preferred = pool.minWithOrNull(
            compareBy<String>(
                { hasCorporateSuffix(it) },
                { isAllUppercase(it) },
                { it.length },
                { it.lowercase(Locale.ROOT) }
            )
        ) ?: pool.first()

        return if (isAllUppercase(preferred) || preferred == preferred.lowercase(Locale.ROOT)) {
            toTitleCase(preferred)
        } else {
            preferred
        }
    }

    /**
     * Finds groups of 2+ distinct merchant strings that likely belong to the same merchant.
     */
    fun suggestClusters(distinctMerchants: List<String>): List<MerchantClusterSuggestion> {
        val uniqueNames = distinctMerchants
            .map { it.trim() }
            .filter { it.isNotBlank() && !it.equals("unknown", ignoreCase = true) }
            .distinctBy { AutoCategorizer.merchantKey(it) }

        return uniqueNames
            .groupBy { normalizeCoreKey(it) }
            .filter { (core, variants) -> core.isNotBlank() && variants.size >= 2 }
            .map { (_, variants) ->
                val sortedVariants = variants.sortedBy { it.lowercase(Locale.ROOT) }
                MerchantClusterSuggestion(
                    suggestedName = suggestCanonicalName(sortedVariants),
                    variants = sortedVariants
                )
            }
            .sortedWith(
                compareByDescending<MerchantClusterSuggestion> { it.variants.size }
                    .thenBy { it.suggestedName.lowercase(Locale.ROOT) }
            )
    }

    private fun hasCorporateSuffix(name: String): Boolean {
        val tokens = name.lowercase(Locale.ROOT).split(NON_ALNUM_REGEX).filter { it.isNotBlank() }
        return tokens.any { it in SUFFIX_TOKENS }
    }

    private fun isAllUppercase(name: String): Boolean {
        val letters = name.filter { it.isLetter() }
        return letters.isNotEmpty() && letters.all { it.isUpperCase() }
    }

    private fun toTitleCase(input: String): String {
        return input
            .trim()
            .split(Regex("""\s+"""))
            .filter { it.isNotBlank() }
            .joinToString(" ") { word ->
                word.lowercase(Locale.ROOT).replaceFirstChar { ch ->
                    if (ch.isLowerCase()) ch.titlecase(Locale.ROOT) else ch.toString()
                }
            }
    }
}
