package com.example.upitracker.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.example.upitracker.data.local.entity.MerchantAlias
import kotlinx.coroutines.flow.Flow

@Dao
interface MerchantAliasDao {

    @Query("SELECT * FROM merchant_aliases ORDER BY canonicalName ASC, aliasKey ASC")
    fun getAllFlow(): Flow<List<MerchantAlias>>

    @Query("SELECT * FROM merchant_aliases ORDER BY canonicalName ASC, aliasKey ASC")
    suspend fun getAll(): List<MerchantAlias>

    @Query("SELECT canonicalName FROM merchant_aliases WHERE aliasKey = :aliasKey LIMIT 1")
    suspend fun findCanonicalName(aliasKey: String): String?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(alias: MerchantAlias)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(aliases: List<MerchantAlias>)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertMissing(aliases: List<MerchantAlias>): List<Long>

    @Query("DELETE FROM merchant_aliases WHERE aliasKey = :aliasKey")
    suspend fun deleteByAliasKey(aliasKey: String)

    @Query("DELETE FROM merchant_aliases WHERE LOWER(TRIM(canonicalName)) = :canonicalKey")
    suspend fun deleteByCanonicalKey(canonicalKey: String)

    @Query("DELETE FROM merchant_aliases")
    suspend fun deleteAll()
}
