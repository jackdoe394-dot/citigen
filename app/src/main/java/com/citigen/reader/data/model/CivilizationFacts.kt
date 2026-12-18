package com.citigen.reader.data.model

import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * Offline copy of the native History / Mythology / Artifacts panels for one
 * civilization. Artifacts stay serialized as JSON because the list is small
 * and is always replaced as a whole.
 */
@Entity(tableName = "civilization_facts")
data class CivilizationFacts(
    @PrimaryKey val civilizationId: String,
    val historySummary: String = "",
    val mythologyAndReligion: String = "",
    val artifactsJson: String = "[]",
    val cachedAt: Long = System.currentTimeMillis(),
)
