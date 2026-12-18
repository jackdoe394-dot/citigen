package com.citigen.reader.data.db

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import com.citigen.reader.data.model.CivilizationFacts

@Dao
interface CivilizationFactsDao {
    @Query("SELECT * FROM civilization_facts WHERE civilizationId = :civilizationId LIMIT 1")
    suspend fun getById(civilizationId: String): CivilizationFacts?

    @Upsert
    suspend fun upsert(facts: CivilizationFacts)

    @Query("DELETE FROM civilization_facts WHERE civilizationId = :civilizationId")
    suspend fun deleteById(civilizationId: String)
}
