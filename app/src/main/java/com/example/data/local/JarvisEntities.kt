package com.example.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "memory_turns")
data class MemoryTurnEntity(
    @PrimaryKey val id: String,
    val userId: String,
    val speaker: String,
    val text: String,
    val contextApp: String?,
    val actionType: String?,
    val createdAtMs: Long
)

@Entity(tableName = "memory_facts")
data class MemoryFactEntity(
    @PrimaryKey val id: String,
    val userId: String,
    val fact: String,
    val category: String,
    val sourceText: String?,
    val createdAtMs: Long,
    val updatedAtMs: Long
)

@Entity(tableName = "hologram_builds")
data class HologramBuildEntity(
    @PrimaryKey val id: String,
    val userId: String,
    val productName: String,
    val category: String,
    val summary: String,
    val partsJson: String,
    val modificationCount: Long,
    val createdAtMs: Long,
    val updatedAtMs: Long
)
