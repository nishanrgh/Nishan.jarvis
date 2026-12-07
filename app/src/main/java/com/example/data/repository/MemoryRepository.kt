package com.example.data.repository

import android.content.Context
import android.util.Log
import com.example.data.local.HologramBuildEntity
import com.example.data.local.JarvisDao
import com.example.data.local.JarvisDatabase
import com.example.data.local.MemoryFactEntity
import com.example.data.local.MemoryTurnEntity
import com.example.data.model.FactCategory
import com.example.data.model.HologramBuild
import com.example.data.model.HologramPart
import com.example.data.model.JarvisActionType
import com.example.data.model.MemoryFact
import com.example.data.model.MemorySpeaker
import com.example.data.model.MemoryTurn
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import java.util.UUID

private const val TAG = "MemoryRepo"

class MemoryRepository(
    private val dao: JarvisDao
) {
    constructor(context: Context) : this(
        JarvisDatabase.getInstance(context).jarvisDao()
    )

    fun observeMemories(@Suppress("UNUSED_PARAMETER") userId: String = "local"): Flow<List<MemoryTurn>> {
        return dao.observeMemories().map { entities ->
            entities.map { entity ->
                MemoryTurn(
                    id = entity.id,
                    userId = entity.userId,
                    speaker = entity.speaker,
                    text = entity.text,
                    contextApp = entity.contextApp,
                    actionType = entity.actionType,
                    createdAtMs = entity.createdAtMs
                )
            }
        }
    }

    fun observeFacts(@Suppress("UNUSED_PARAMETER") userId: String = "local"): Flow<List<MemoryFact>> {
        return dao.observeFacts().map { entities ->
            entities.map { entity ->
                MemoryFact(
                    id = entity.id,
                    userId = entity.userId,
                    fact = entity.fact,
                    category = entity.category,
                    sourceText = entity.sourceText,
                    createdAtMs = entity.createdAtMs,
                    updatedAtMs = entity.updatedAtMs
                )
            }
        }
    }

    fun observeHolograms(@Suppress("UNUSED_PARAMETER") userId: String = "local"): Flow<List<HologramBuild>> {
        return dao.observeHolograms().map { entities ->
            entities.map { entity ->
                HologramBuild(
                    id = entity.id,
                    userId = entity.userId,
                    productName = entity.productName,
                    category = entity.category,
                    summary = entity.summary,
                    parts = decodeParts(entity.partsJson),
                    modificationCount = entity.modificationCount,
                    createdAtMs = entity.createdAtMs,
                    updatedAtMs = entity.updatedAtMs
                )
            }
        }
    }

    suspend fun logMemoryTurn(
        userId: String = "local",
        speaker: MemorySpeaker,
        text: String,
        contextApp: String? = null,
        actionType: JarvisActionType = JarvisActionType.NONE
    ): Result<Unit> {
        return try {
            val trimmed = text.trim().take(4000)
            require(trimmed.isNotEmpty()) { "Memory text cannot be empty." }
            val entity = MemoryTurnEntity(
                id = UUID.randomUUID().toString(),
                userId = userId,
                speaker = speaker.name,
                text = trimmed,
                contextApp = contextApp?.trim()?.take(100)?.takeIf { it.isNotEmpty() },
                actionType = actionType.name,
                createdAtMs = System.currentTimeMillis()
            )
            dao.insertMemory(entity)
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Failed to log memory turn", e)
            Result.failure(e)
        }
    }

    suspend fun saveFact(
        userId: String = "local",
        fact: String,
        category: FactCategory,
        sourceText: String? = null
    ): Result<Unit> {
        return try {
            val cleanFact = fact.trim().take(500)
            require(cleanFact.isNotEmpty()) { "Fact cannot be empty." }
            val now = System.currentTimeMillis()
            val entity = MemoryFactEntity(
                id = UUID.randomUUID().toString(),
                userId = userId,
                fact = cleanFact,
                category = category.name,
                sourceText = sourceText?.trim()?.take(500)?.takeIf { it.isNotEmpty() },
                createdAtMs = now,
                updatedAtMs = now
            )
            dao.insertFact(entity)
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Failed to save fact", e)
            Result.failure(e)
        }
    }

    suspend fun deleteMemory(
        @Suppress("UNUSED_PARAMETER") userId: String = "local",
        memoryId: String
    ): Result<Unit> {
        return try {
            require(memoryId.isNotBlank())
            dao.deleteMemoryById(memoryId)
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Failed to delete memory", e)
            Result.failure(e)
        }
    }

    suspend fun deleteFact(
        @Suppress("UNUSED_PARAMETER") userId: String = "local",
        factId: String
    ): Result<Unit> {
        return try {
            require(factId.isNotBlank())
            dao.deleteFactById(factId)
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Failed to delete fact", e)
            Result.failure(e)
        }
    }

    suspend fun saveHologram(userId: String = "local", build: HologramBuild): Result<String> {
        return try {
            require(build.parts.isNotEmpty()) { "Hologram must contain at least one part." }
            val docId = build.id.takeIf { it.isNotBlank() } ?: UUID.randomUUID().toString()
            val now = System.currentTimeMillis()
            val partsArray = JSONArray().apply {
                build.parts.take(24).forEach { part ->
                    put(part.toJsonObject())
                }
            }
            val entity = HologramBuildEntity(
                id = docId,
                userId = userId,
                productName = build.productName.trim().take(120).ifEmpty { "Product" },
                category = build.category.trim().take(60).ifEmpty { "Hardware" },
                summary = build.summary.trim().take(1000).ifEmpty { "3D Assembly" },
                partsJson = partsArray.toString(),
                modificationCount = build.modificationCount,
                createdAtMs = if (build.id.isNotBlank()) build.createdAtMs else now,
                updatedAtMs = now
            )
            dao.upsertHologram(entity)
            Result.success(docId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Failed to save hologram", e)
            Result.failure(e)
        }
    }

    suspend fun deleteHologram(
        @Suppress("UNUSED_PARAMETER") userId: String = "local",
        hologramId: String
    ): Result<Unit> {
        return try {
            require(hologramId.isNotBlank())
            dao.deleteHologramById(hologramId)
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Failed to delete hologram", e)
            Result.failure(e)
        }
    }

    private fun decodeParts(rawJson: String): List<HologramPart> {
        return try {
            val arr = JSONArray(rawJson)
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    add(HologramPart.fromJsonObject(obj))
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Failed to parse hologram parts JSON", e)
            emptyList()
        }
    }
}
