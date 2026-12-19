package com.traveler.core.database.entity

import androidx.room.Entity
import androidx.room.PrimaryKey

/** Durable decision for a rebuild/undo whose files live outside SQLite. */
@Entity(tableName = "memory_commits")
data class MemoryCommit(@PrimaryKey val journey: String, val token: String)

@Entity(tableName = "journey_changes", indices=[androidx.room.Index("tripId")])
data class JourneyChange(
    @androidx.room.PrimaryKey(autoGenerate=true) val sequence: Long = 0,
    val tripId: String,
    val event: String,
    val atMillis: Long = System.currentTimeMillis()
)
