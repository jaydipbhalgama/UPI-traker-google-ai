package com.example.upitracker.data.local.entity

import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * Maps a normalized raw merchant key (e.g. "zomato limited", "zomato media pvt")
 * to a unified canonical display name (e.g. "Zomato").
 */
@Entity(tableName = "merchant_aliases")
data class MerchantAlias(
    @PrimaryKey
    val aliasKey: String,
    val canonicalName: String,
    val updatedAt: Long
)
