package com.example.data.model

import android.graphics.Bitmap
import org.json.JSONArray
import org.json.JSONObject

enum class MemorySpeaker {
    USER,
    JARVIS
}

enum class JarvisActionType {
    NONE,
    CALL_CONTACT,
    SEND_MESSAGE,
    READ_MESSAGES,
    OPEN_APP,
    SCREEN_VISION,
    HOLOGRAM,
    MEMORY_PIN,
    DEVICE_CONTROL,
    WEB_ANSWER,
    BUILD_PROJECT
}

enum class FactCategory {
    PREFERENCE,
    CONTACT,
    INSTRUCTION,
    SCREEN_INSIGHT,
    GENERAL
}

data class MemoryTurn(
    val id: String = "",
    val userId: String = "local",
    val speaker: String = MemorySpeaker.USER.name,
    val text: String = "",
    val contextApp: String? = null,
    val actionType: String? = null,
    val createdAtMs: Long = System.currentTimeMillis()
)

data class MemoryFact(
    val id: String = "",
    val userId: String = "local",
    val fact: String = "",
    val category: String = FactCategory.GENERAL.name,
    val sourceText: String? = null,
    val createdAtMs: Long = System.currentTimeMillis(),
    val updatedAtMs: Long = System.currentTimeMillis()
)

enum class HologramShape {
    BOX,
    CYLINDER,
    SPHERE,
    CONE,
    TORUS,
    CAPSULE,
    PRISM;

    companion object {
        fun fromRaw(raw: String?): HologramShape =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: BOX
    }
}

enum class HologramMaterial(val label: String) {
    TITANIUM("Titanium Alloy"),
    CARBON_FIBER("Carbon Fiber"),
    GLASS("Optic Glass"),
    COPPER("Copper Coil"),
    POLYMER("Matte Polymer"),
    NEON_CORE("Arc Energy Core");

    companion object {
        fun fromRaw(raw: String?): HologramMaterial =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: TITANIUM
    }
}

data class HologramPart(
    val id: String = "",
    val name: String = "",
    val role: String = "",
    val shape: HologramShape = HologramShape.BOX,
    val material: HologramMaterial = HologramMaterial.TITANIUM,
    val colorHex: String = "#00E5FF",
    val px: Float = 0f,
    val py: Float = 0f,
    val pz: Float = 0f,
    val sx: Float = 0.5f,
    val sy: Float = 0.5f,
    val sz: Float = 0.5f,
    val rx: Float = 0f,
    val ry: Float = 0f,
    val rz: Float = 0f,
    val replacedFrom: String? = null,
    val replacementOptions: List<String> = emptyList()
) {
    fun toJsonObject(): JSONObject {
        return JSONObject().apply {
            put("id", id)
            put("name", name)
            put("role", role)
            put("shape", shape.name)
            put("material", material.name)
            put("colorHex", colorHex)
            put("px", px.toDouble())
            put("py", py.toDouble())
            put("pz", pz.toDouble())
            put("sx", sx.toDouble())
            put("sy", sy.toDouble())
            put("sz", sz.toDouble())
            put("rx", rx.toDouble())
            put("ry", ry.toDouble())
            put("rz", rz.toDouble())
            put("replacementOptions", JSONArray(replacementOptions.take(6)))
            if (!replacedFrom.isNullOrBlank()) {
                put("replacedFrom", replacedFrom)
            }
        }
    }

    companion object {
        fun fromJsonObject(obj: JSONObject): HologramPart {
            val optsArray = obj.optJSONArray("replacementOptions")
            val options = buildList {
                if (optsArray != null) {
                    for (i in 0 until optsArray.length()) {
                        val s = optsArray.optString(i).trim()
                        if (s.isNotEmpty()) add(s)
                    }
                }
            }
            return HologramPart(
                id = obj.optString("id", ""),
                name = obj.optString("name", "Component"),
                role = obj.optString("role", ""),
                shape = HologramShape.fromRaw(obj.optString("shape")),
                material = HologramMaterial.fromRaw(obj.optString("material")),
                colorHex = obj.optString("colorHex", "#00E5FF"),
                px = obj.optDouble("px", 0.0).toFloat(),
                py = obj.optDouble("py", 0.0).toFloat(),
                pz = obj.optDouble("pz", 0.0).toFloat(),
                sx = obj.optDouble("sx", 0.5).toFloat().coerceIn(0.12f, 2.5f),
                sy = obj.optDouble("sy", 0.5).toFloat().coerceIn(0.12f, 2.5f),
                sz = obj.optDouble("sz", 0.5).toFloat().coerceIn(0.12f, 2.5f),
                rx = obj.optDouble("rx", 0.0).toFloat(),
                ry = obj.optDouble("ry", 0.0).toFloat(),
                rz = obj.optDouble("rz", 0.0).toFloat(),
                replacedFrom = obj.optString("replacedFrom").takeIf { it.isNotBlank() },
                replacementOptions = options
            )
        }
    }
}

data class HologramBuild(
    val id: String = "",
    val userId: String = "local",
    val productName: String = "",
    val category: String = "",
    val summary: String = "",
    val parts: List<HologramPart> = emptyList(),
    val modificationCount: Long = 0L,
    val createdAtMs: Long = System.currentTimeMillis(),
    val updatedAtMs: Long = System.currentTimeMillis()
)

data class DeviceContact(
    val id: String,
    val name: String,
    val phoneNumber: String,
    val label: String = "Mobile"
)

data class BrainDirective(
    val reply: String,
    val action: JarvisActionType,
    val target: String,
    val secondaryTarget: String,
    val deviceCommand: String,
    val rememberedFact: String?,
    val factCategory: FactCategory,
    val followUpWatchScreen: Boolean = false
)

data class ScreenContextSnapshot(
    val packageName: String = "",
    val appLabel: String = "Jarvis Core",
    val visibleTexts: List<String> = emptyList(),
    val capturedBitmap: Bitmap? = null,
    val timestampMs: Long = 0L,
    val source: String = "Standby"
)

enum class ScreenReactionMood {
    FUNNY,
    EXCITING,
    INFORMATIVE,
    MUSIC,
    GAMING,
    CHAT,
    GENERAL;

    companion object {
        fun fromRaw(raw: String?): ScreenReactionMood =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: GENERAL
    }
}

data class ScreenReactionResult(
    val mood: ScreenReactionMood = ScreenReactionMood.GENERAL,
    val isFunny: Boolean = false,
    val laughLine: String = "",
    val reaction: String = "",
    val suggestions: List<String> = emptyList(),
    val appLabel: String = "Active Screen",
    val timestampMs: Long = System.currentTimeMillis()
)

data class WebSourceCitation(
    val title: String,
    val uri: String,
    val domain: String
)

data class WebAnswerResult(
    val text: String,
    val searchQueries: List<String> = emptyList(),
    val sources: List<WebSourceCitation> = emptyList(),
    val funnySuggestions: List<String> = emptyList()
)

data class FunnySuggestionBundle(
    val laughOpener: String,
    val suggestions: List<String>
)

enum class VoiceLanguageMode(
    val shortLabel: String,
    val displayLabel: String,
    val recognizerLocaleTag: String
) {
    AUTO("EN+हिं", "Auto (English & हिंदी)", ""),
    ENGLISH("EN", "English", "en-US"),
    HINDI("हिंदी", "हिंदी (Hindi)", "hi-IN");

    companion object {
        fun fromRaw(raw: String?): VoiceLanguageMode =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: AUTO
    }
}

enum class BuiltProjectKind(val label: String) {
    GAME("Game"),
    APP("App");

    companion object {
        fun fromRaw(raw: String?): BuiltProjectKind =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: GAME
    }
}

data class BuiltProject(
    val id: String,
    val title: String,
    val kind: BuiltProjectKind,
    val description: String,
    val htmlCode: String,
    val instructions: String = "",
    val createdAtMs: Long = System.currentTimeMillis()
)

data class IncomingCallState(
    val isRinging: Boolean = false,
    val phoneNumber: String = "",
    val callerName: String = "",
    val announced: Boolean = false,
    val startedAtMs: Long = 0L
)

data class PermissionStatusState(
    val micGranted: Boolean = false,
    val contactsGranted: Boolean = false,
    val callPhoneGranted: Boolean = false,
    val phoneStateGranted: Boolean = false,
    val callLogGranted: Boolean = false,
    val answerCallsGranted: Boolean = false,
    val notificationsGranted: Boolean = false,
    val overlayGranted: Boolean = false,
    val accessibilityEnabled: Boolean = false,
    val screenCaptureReady: Boolean = false
)

data class MessageDraft(
    val id: String = "",
    val recipientName: String = "",
    val phoneNumber: String = "",
    val body: String = "",
    val awaitingContactMatch: Boolean = false
)

enum class OrbGestureAction(val label: String, val description: String) {
    OPEN_ASSISTANT("Open Assistant", "Brings up Jarvis HUD"),
    WAKE_VOICE("Voice Q&A (ChatGPT)", "Answers questions by voice right in any app"),
    WATCH_SCREEN("Watch & Laugh", "Scans active screen and reacts"),
    FUNNY_SUGGESTIONS("Funny Ideas", "Gives funny suggestions & answers in any app"),
    OPEN_MESSAGING("Dictate Message", "Opens voice message draft"),
    TOGGLE_MUTE("Mute / Unmute", "Toggles Jarvis spoken audio");

    companion object {
        fun fromRaw(raw: String?, fallback: OrbGestureAction): OrbGestureAction =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: fallback
    }
}

data class OrbGesturePreferences(
    val tapAction: OrbGestureAction = OrbGestureAction.OPEN_ASSISTANT,
    val doubleTapAction: OrbGestureAction = OrbGestureAction.WAKE_VOICE,
    val swipeAction: OrbGestureAction = OrbGestureAction.WATCH_SCREEN
)

enum class OrbVisualMode {
    IDLE,
    LISTENING,
    THINKING,
    SPEAKING,
    MUTED,
    INCOMING_CALL
}

data class ProductSpecRow(
    val label: String,
    val value: String
)

data class ProductVariationItem(
    val id: String,
    val modelName: String,
    val brand: String,
    val variantTag: String,
    val summary: String,
    val specs: List<ProductSpecRow> = emptyList()
)

data class ProductSearchResult(
    val query: String,
    val summary: String,
    val variations: List<ProductVariationItem> = emptyList(),
    val sources: List<WebSourceCitation> = emptyList()
)

sealed interface UiState<out T> {
    data object Loading : UiState<Nothing>
    data class Success<T>(val data: T) : UiState<T>
    data class Error(val message: String) : UiState<Nothing>
}
