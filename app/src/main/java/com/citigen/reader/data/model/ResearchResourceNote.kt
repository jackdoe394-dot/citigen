package com.citigen.reader.data.model

import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * Offline bookmark and research note for one directory resource. Keyed by the
 * resource id so it survives restarts and catalog regeneration.
 */
@Entity(tableName = "research_resource_notes")
data class ResearchResourceNote(
    @PrimaryKey val resourceId: String,
    val favorite: Boolean = false,
    val note: String = "",
    val updatedAt: Long = System.currentTimeMillis(),
)
