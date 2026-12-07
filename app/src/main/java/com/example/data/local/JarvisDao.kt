package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface JarvisDao {
    @Query("SELECT * FROM memory_turns ORDER BY createdAtMs DESC LIMIT 200")
    fun observeMemories(): Flow<List<MemoryTurnEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertMemory(entity: MemoryTurnEntity)

    @Query("DELETE FROM memory_turns WHERE id = :id")
    suspend fun deleteMemoryById(id: String)

    @Query("SELECT * FROM memory_facts ORDER BY updatedAtMs DESC")
    fun observeFacts(): Flow<List<MemoryFactEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertFact(entity: MemoryFactEntity)

    @Query("DELETE FROM memory_facts WHERE id = :id")
    suspend fun deleteFactById(id: String)

    @Query("SELECT * FROM hologram_builds ORDER BY updatedAtMs DESC")
    fun observeHolograms(): Flow<List<HologramBuildEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertHologram(entity: HologramBuildEntity)

    @Query("DELETE FROM hologram_builds WHERE id = :id")
    suspend fun deleteHologramById(id: String)
}
