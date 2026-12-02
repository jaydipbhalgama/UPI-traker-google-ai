package com.example.upitracker.domain.merchant

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MerchantNormalizerTest {

    @Test
    fun suggestClusters_groupsGatewayAndCorporateSuffixVariantsCleanly() {
        val merchants = listOf(
            "ZOMATO",
            "Zomato Limited",
            "ZOMATO MEDIA PVT",
            "Swiggy",
            "swiggy@icici",
            "Amazon Pay India",
            "Amazon",
            "9876543210@ybl",
            "Chai Point"
        )

        val suggestions = MerchantNormalizer.suggestClusters(merchants)

        val zomato = suggestions.first { "ZOMATO" in it.variants }
        assertEquals(listOf("ZOMATO", "Zomato Limited", "ZOMATO MEDIA PVT").sortedBy { it.lowercase() }, zomato.variants)
        assertEquals("Zomato", zomato.suggestedName)

        val swiggy = suggestions.first { "Swiggy" in it.variants }
        assertEquals(setOf("Swiggy", "swiggy@icici"), swiggy.variants.toSet())
        assertEquals("Swiggy", swiggy.suggestedName)

        val amazon = suggestions.first { "Amazon" in it.variants }
        assertEquals(setOf("Amazon", "Amazon Pay India"), amazon.variants.toSet())
        assertEquals("Amazon", amazon.suggestedName)

        // Singletons & numeric-only VPAs are not clustered
        assertTrue(suggestions.none { "Chai Point" in it.variants })
        assertTrue(suggestions.none { "9876543210@ybl" in it.variants })
    }

    @Test
    fun resolveMerchant_returnsCanonicalNameWhenAliasMatches() {
        val aliasMap = mapOf(
            "zomato media pvt" to "Zomato",
            "swiggy@icici" to "Swiggy"
        )

        assertEquals("Zomato", MerchantNormalizer.resolveMerchant("  ZOMATO MEDIA PVT ", aliasMap))
        assertEquals("Swiggy", MerchantNormalizer.resolveMerchant("swiggy@icici", aliasMap))
        assertEquals("Chai Point", MerchantNormalizer.resolveMerchant("Chai Point", aliasMap))
    }
}
