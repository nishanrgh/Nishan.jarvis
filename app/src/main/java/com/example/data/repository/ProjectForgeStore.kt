package com.example.data.repository

import android.content.Context
import android.util.Log
import com.example.data.model.BuiltProject
import com.example.data.model.BuiltProjectKind
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

private const val TAG = "ProjectForgeStore"

class ProjectForgeStore(context: Context, private val userId: String) {

    private val storeFile = File(context.filesDir, "jarvis_forge_${userId.hashCode()}.json")

    suspend fun loadProjects(): List<BuiltProject> = withContext(Dispatchers.IO) {
        if (!storeFile.exists()) return@withContext emptyList()
        try {
            val raw = storeFile.readText()
            if (raw.isBlank()) return@withContext emptyList()
            val arr = JSONArray(raw)
            (0 until arr.length()).mapNotNull { idx ->
                val obj = arr.optJSONObject(idx) ?: return@mapNotNull null
                val html = obj.optString("htmlCode", "")
                if (html.isBlank()) return@mapNotNull null
                BuiltProject(
                    id = obj.optString("id", "proj_$idx"),
                    title = obj.optString("title", "Jarvis Creation"),
                    kind = BuiltProjectKind.fromRaw(obj.optString("kind")),
                    description = obj.optString("description", ""),
                    htmlCode = html,
                    instructions = obj.optString("instructions", ""),
                    createdAtMs = obj.optLong("createdAtMs", System.currentTimeMillis())
                )
            }.sortedByDescending { it.createdAtMs }
        } catch (e: Exception) {
            Log.e(TAG, "Failed reading forge projects", e)
            emptyList()
        }
    }

    suspend fun saveProject(project: BuiltProject): List<BuiltProject> = withContext(Dispatchers.IO) {
        val current = loadProjects().toMutableList()
        current.removeAll { it.id == project.id }
        current.add(0, project)
        val trimmed = current.take(20)
        writeProjects(trimmed)
        trimmed
    }

    suspend fun deleteProject(projectId: String): List<BuiltProject> = withContext(Dispatchers.IO) {
        val updated = loadProjects().filterNot { it.id == projectId }
        writeProjects(updated)
        updated
    }

    private fun writeProjects(list: List<BuiltProject>) {
        try {
            val arr = JSONArray()
            list.forEach { proj ->
                val obj = JSONObject().apply {
                    put("id", proj.id)
                    put("title", proj.title)
                    put("kind", proj.kind.name)
                    put("description", proj.description)
                    put("htmlCode", proj.htmlCode)
                    put("instructions", proj.instructions)
                    put("createdAtMs", proj.createdAtMs)
                }
                arr.put(obj)
            }
            storeFile.writeText(arr.toString())
        } catch (e: Exception) {
            Log.e(TAG, "Failed writing forge projects", e)
        }
    }
}
