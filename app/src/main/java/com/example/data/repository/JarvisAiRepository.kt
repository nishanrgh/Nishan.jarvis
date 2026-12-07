package com.example.data.repository

import android.graphics.Bitmap
import android.util.Log
import com.example.data.model.BrainDirective
import com.example.data.model.BuiltProject
import com.example.data.model.BuiltProjectKind
import com.example.data.model.DeviceContact
import com.example.data.model.FactCategory
import com.example.data.model.FunnySuggestionBundle
import com.example.data.model.HologramBuild
import com.example.data.model.HologramMaterial
import com.example.data.model.HologramPart
import com.example.data.model.HologramShape
import com.example.data.model.JarvisActionType
import com.example.data.model.MemoryFact
import com.example.data.model.MemoryTurn
import com.example.data.model.ProductSearchResult
import com.example.data.model.ProductSpecRow
import com.example.data.model.ProductVariationItem
import com.example.data.model.ScreenContextSnapshot
import com.example.data.model.ScreenReactionMood
import com.example.data.model.ScreenReactionResult
import com.example.data.model.VoiceLanguageMode
import com.example.data.model.WebAnswerResult
import com.example.data.model.WebSourceCitation
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.GenerationConfig
import com.google.firebase.ai.type.ImagePart
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.ResponseModality
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.Tool
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeout
import org.json.JSONObject
import java.util.UUID

private const val TAG = "JarvisAiRepo"
private const val FAST_MODEL = "gemini-3.5-flash-lite"
private const val PRIMARY_MODEL = "gemini-4-hydrogen"
private const val FALLBACK_MODEL = "gemini-3.5-flash-lite"
private const val IMAGE_MODEL = "gemini-nano-banana-2.1"
private const val FAST_PRIMARY_TIMEOUT_MS = 18_000L
private const val PRIMARY_TIMEOUT_MS = 25_000L
private const val FALLBACK_TIMEOUT_MS = 32_000L
private const val IMAGE_TIMEOUT_MS = 60_000L

private val TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:429|503|504)\\b")
private val NON_TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:400|401|403)\\b")
private val TRANSIENT_SERVER_ERROR_PHRASES = listOf(
    "unavailable",
    "overloaded",
    "high demand",
    "resource exhausted",
    "resource_exhausted",
    "quota",
    "rate limit",
    "too many requests",
    "deadline exceeded",
)

class JarvisAiRepository {

    private val brainSchema = Schema.obj(
        properties = mapOf(
            "reply" to Schema.string(
                description = "Conversational, intelligent, concise spoken reply as Jarvis AI."
            ),
            "action" to Schema.enumeration(
                values = listOf(
                    "NONE",
                    "CALL_CONTACT",
                    "SEND_MESSAGE",
                    "READ_MESSAGES",
                    "OPEN_APP",
                    "SCREEN_VISION",
                    "HOLOGRAM",
                    "MEMORY_PIN",
                    "DEVICE_CONTROL",
                    "WEB_ANSWER",
                    "BUILD_PROJECT"
                ),
                description = "Action Jarvis should execute on the device, WEB_ANSWER for questions/news/coding explanations, or BUILD_PROJECT to create an interactive playable game or app."
            ),
            "target" to Schema.string(
                description = "Contact name to call/message, app name to open, product name for 3D hologram, or search query. Empty string if NONE."
            ),
            "secondaryTarget" to Schema.string(
                description = "Message body text when action is SEND_MESSAGE, part replacement instruction when modifying a 3D hologram, or extra parameter."
            ),
            "deviceCommand" to Schema.string(
                description = "Optional device control command: BACK, HOME, RECENTS, NOTIFICATIONS, SETTINGS, or empty string."
            ),
            "rememberedFact" to Schema.string(
                description = "If the user shared a preference, personal detail, contact note, or instruction to remember, summarize it concisely here; otherwise empty string."
            ),
            "factCategory" to Schema.enumeration(
                values = listOf("PREFERENCE", "CONTACT", "INSTRUCTION", "SCREEN_INSIGHT", "GENERAL"),
                description = "Category for rememberedFact."
            ),
            "followUpWatchScreen" to Schema.boolean(
                description = "True if the user asks Jarvis to open an app AND also watch/see/react to that app's screen (e.g. 'open youtube and watch screen', 'open instagram and see reels', 'YouTube kholo aur screen dekho')."
            )
        )
    )

    private val hologramPartSchema = Schema.obj(
        properties = mapOf(
            "id" to Schema.string(description = "Unique snake_case id for the part."),
            "name" to Schema.string(description = "Human-readable engineering name of this part."),
            "role" to Schema.string(description = "Short engineering description of what this part does."),
            "shape" to Schema.enumeration(
                values = listOf("BOX", "CYLINDER", "SPHERE", "CONE", "TORUS", "CAPSULE", "PRISM"),
                description = "3D geometric primitive shape representing this component."
            ),
            "material" to Schema.enumeration(
                values = listOf("TITANIUM", "CARBON_FIBER", "GLASS", "COPPER", "POLYMER", "NEON_CORE"),
                description = "Surface material finish."
            ),
            "colorHex" to Schema.string(description = "Hex color code like #00E5FF or #FFB020 or #7AA2FF."),
            "px" to Schema.double(description = "X coordinate in [-1.4, 1.4]."),
            "py" to Schema.double(description = "Y coordinate in [-1.4, 1.4]."),
            "pz" to Schema.double(description = "Z coordinate in [-1.4, 1.4]."),
            "sx" to Schema.double(description = "Width scale in [0.18, 2.0]."),
            "sy" to Schema.double(description = "Height scale in [0.18, 2.0]."),
            "sz" to Schema.double(description = "Depth scale in [0.18, 2.0]."),
            "rx" to Schema.double(description = "X rotation degrees [-180, 180]."),
            "ry" to Schema.double(description = "Y rotation degrees [-180, 180]."),
            "rz" to Schema.double(description = "Z rotation degrees [-180, 180]."),
            "replacementOptions" to Schema.array(
                items = Schema.string(),
                description = "3 realistic upgrade or alternative parts that can replace this component."
            )
        )
    )

    private val hologramSchema = Schema.obj(
        properties = mapOf(
            "productName" to Schema.string(description = "Official/clean name of the product."),
            "category" to Schema.string(description = "Short product category."),
            "summary" to Schema.string(description = "1-2 sentence technical overview of the 3D assembly."),
            "parts" to Schema.array(
                items = hologramPartSchema,
                description = "6 to 9 well-proportioned 3D structural components positioned coherently to form the recognizable silhouette of the product."
            )
        )
    )

    private fun brainConfig(level: ThinkingLevel): GenerationConfig = generationConfig {
        responseMimeType = "application/json"
        responseSchema = brainSchema
        maxOutputTokens = 2048
        thinkingConfig = thinkingConfig { thinkingLevel = level }
    }

    private fun hologramConfig(level: ThinkingLevel): GenerationConfig = generationConfig {
        responseMimeType = "application/json"
        responseSchema = hologramSchema
        maxOutputTokens = 8192
        thinkingConfig = thinkingConfig { thinkingLevel = level }
    }

    private fun partConfig(level: ThinkingLevel): GenerationConfig = generationConfig {
        responseMimeType = "application/json"
        responseSchema = hologramPartSchema
        maxOutputTokens = 4096
        thinkingConfig = thinkingConfig { thinkingLevel = level }
    }

    private fun visionTextConfig(level: ThinkingLevel): GenerationConfig = generationConfig {
        maxOutputTokens = 1024
        thinkingConfig = thinkingConfig { thinkingLevel = level }
    }

    // Ultra-fast primary for voice routing & banter; falls back to Hydrogen LOW if needed
    private val primaryBrainModel by lazy {
        Firebase.ai.generativeModel(FAST_MODEL, generationConfig = brainConfig(ThinkingLevel.MINIMAL))
    }
    private val fallbackBrainModel by lazy {
        Firebase.ai.generativeModel(PRIMARY_MODEL, generationConfig = brainConfig(ThinkingLevel.LOW))
    }

    private val primaryHologramModel by lazy {
        Firebase.ai.generativeModel(PRIMARY_MODEL, generationConfig = hologramConfig(ThinkingLevel.LOW))
    }
    private val fallbackHologramModel by lazy {
        Firebase.ai.generativeModel(FALLBACK_MODEL, generationConfig = hologramConfig(ThinkingLevel.MINIMAL))
    }

    private val primaryPartModel by lazy {
        Firebase.ai.generativeModel(FAST_MODEL, generationConfig = partConfig(ThinkingLevel.MINIMAL))
    }
    private val fallbackPartModel by lazy {
        Firebase.ai.generativeModel(PRIMARY_MODEL, generationConfig = partConfig(ThinkingLevel.LOW))
    }

    private val screenReactionSchema = Schema.obj(
        properties = mapOf(
            "mood" to Schema.enumeration(
                values = listOf("FUNNY", "EXCITING", "INFORMATIVE", "MUSIC", "GAMING", "CHAT", "GENERAL"),
                description = "Primary mood or category of what the user is viewing on screen."
            ),
            "isFunny" to Schema.boolean(
                description = "True if the screen shows a funny video, comedy clip, meme, prank, fail, funny comment, or humorous moment."
            ),
            "laughLine" to Schema.string(
                description = "If isFunny is true, a short natural spoken laugh and playful remark like 'Ha ha ha! Oh man, look at that!'. Otherwise empty string."
            ),
            "reaction" to Schema.string(
                description = "1-2 concise, witty conversational sentences as Jarvis reacting to what is on screen."
            ),
            "suggestions" to Schema.array(
                items = Schema.string(),
                description = "2 to 3 short, helpful, actionable next-step suggestions tailored to what is on screen (each under 8 words)."
            )
        )
    )

    private fun screenReactionConfig(level: ThinkingLevel): GenerationConfig = generationConfig {
        responseMimeType = "application/json"
        responseSchema = screenReactionSchema
        maxOutputTokens = 4096
        thinkingConfig = thinkingConfig { thinkingLevel = level }
    }

    private val primaryVisionModel by lazy {
        Firebase.ai.generativeModel(FAST_MODEL, generationConfig = visionTextConfig(ThinkingLevel.MINIMAL))
    }
    private val fallbackVisionModel by lazy {
        Firebase.ai.generativeModel(PRIMARY_MODEL, generationConfig = visionTextConfig(ThinkingLevel.LOW))
    }

    private val primaryReactionModel by lazy {
        Firebase.ai.generativeModel(FAST_MODEL, generationConfig = screenReactionConfig(ThinkingLevel.MINIMAL))
    }
    private val fallbackReactionModel by lazy {
        Firebase.ai.generativeModel(PRIMARY_MODEL, generationConfig = screenReactionConfig(ThinkingLevel.LOW))
    }

    private fun webKnowledgeConfig(level: ThinkingLevel): GenerationConfig = generationConfig {
        maxOutputTokens = 2048
        thinkingConfig = thinkingConfig { thinkingLevel = level }
    }

    // Fast direct model (zero search overhead) for jokes, friendly chat, coding & explanations
    private val primaryFastChatModel by lazy {
        Firebase.ai.generativeModel(
            modelName = FAST_MODEL,
            generationConfig = webKnowledgeConfig(ThinkingLevel.MINIMAL)
        )
    }
    private val fallbackFastChatModel by lazy {
        Firebase.ai.generativeModel(
            modelName = PRIMARY_MODEL,
            generationConfig = webKnowledgeConfig(ThinkingLevel.LOW)
        )
    }

    // Ultra-fast Google Search grounded model for live news, facts & current events
    private val primarySearchModel by lazy {
        Firebase.ai.generativeModel(
            modelName = FAST_MODEL,
            generationConfig = webKnowledgeConfig(ThinkingLevel.MINIMAL),
            tools = listOf(Tool.googleSearch())
        )
    }

    private val fallbackSearchModel by lazy {
        Firebase.ai.generativeModel(
            modelName = PRIMARY_MODEL,
            generationConfig = webKnowledgeConfig(ThinkingLevel.LOW),
            tools = listOf(Tool.googleSearch())
        )
    }

    private val builtProjectSchema = Schema.obj(
        properties = mapOf(
            "title" to Schema.string(description = "Catchy short title of the game or app (2-4 words)."),
            "kind" to Schema.enumeration(
                values = listOf("GAME", "APP"),
                description = "GAME for playable interactive games, APP for functional tools/mini-apps."
            ),
            "description" to Schema.string(description = "1 concise sentence describing what it does."),
            "instructions" to Schema.string(description = "Short 1-line how-to-play or how-to-use guide."),
            "htmlCode" to Schema.string(
                description = "Complete single-file self-contained responsive HTML5 document (<!DOCTYPE html>...) with inline <style> and <script>. Zero external URLs/CDNs. Works with touch on mobile portrait screens."
            )
        )
    )

    private fun builtProjectConfig(level: ThinkingLevel): GenerationConfig = generationConfig {
        responseMimeType = "application/json"
        responseSchema = builtProjectSchema
        maxOutputTokens = 8192
        thinkingConfig = thinkingConfig { thinkingLevel = level }
    }

    private val primaryProjectModel by lazy {
        Firebase.ai.generativeModel(PRIMARY_MODEL, generationConfig = builtProjectConfig(ThinkingLevel.LOW))
    }

    private val fallbackProjectModel by lazy {
        Firebase.ai.generativeModel(FALLBACK_MODEL, generationConfig = builtProjectConfig(ThinkingLevel.MINIMAL))
    }

    private val imageGenModel by lazy {
        Firebase.ai.generativeModel(
            modelName = IMAGE_MODEL,
            generationConfig = generationConfig {
                responseModalities = listOf(ResponseModality.IMAGE)
            }
        )
    }

    private fun isTransientAiFailure(e: Exception): Boolean {
        if (e is RequestTimeoutException || e is QuotaExceededException) {
            return true
        }
        if (e is ServerException) {
            val message = e.message.orEmpty().lowercase()
            if ("app check" in message || NON_TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message)) {
                return false
            }
            return TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message) ||
                TRANSIENT_SERVER_ERROR_PHRASES.any { phrase -> phrase in message }
        }
        return false
    }

    private suspend fun <T> runWithFallback(
        primary: GenerativeModel,
        fallback: GenerativeModel,
        primaryTimeoutMs: Long = FAST_PRIMARY_TIMEOUT_MS,
        block: suspend (GenerativeModel) -> T
    ): T {
        try {
            return withTimeout(primaryTimeoutMs) { block(primary) }
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Log.w(TAG, "Primary model timed out after ${primaryTimeoutMs}ms; falling back", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!isTransientAiFailure(e)) throw e
            Log.w(TAG, "Primary model hit transient error; falling back", e)
        }
        return withTimeout(FALLBACK_TIMEOUT_MS) { block(fallback) }
    }

    suspend fun thinkAndRespond(
        userMessage: String,
        recentMemories: List<MemoryTurn>,
        pinnedFacts: List<MemoryFact>,
        contacts: List<DeviceContact>,
        screenContext: ScreenContextSnapshot,
        currentHologramName: String?,
        voiceLanguageMode: VoiceLanguageMode = VoiceLanguageMode.AUTO
    ): BrainDirective {
        val memoryBlock = recentMemories
            .take(6)
            .reversed()
            .joinToString("\n") { "${it.speaker}: ${it.text.take(140)}" }
            .ifBlank { "None." }

        val factsBlock = pinnedFacts
            .take(10)
            .joinToString("\n") { "- ${it.fact.take(120)}" }
            .ifBlank { "None." }

        val contactsHint = contacts
            .take(25)
            .joinToString(", ") { it.name }
            .ifBlank { "None" }

        val screenTextSummary = screenContext.visibleTexts
            .take(8)
            .joinToString(" | ")
            .ifBlank { "None" }

        val languageRule = when (voiceLanguageMode) {
            VoiceLanguageMode.HINDI ->
                "STRICT LANGUAGE OVERRIDE (MANDATORY): Ignore the language of any previous chat turns in RECENT. You MUST write `reply` strictly in 100% warm, witty conversational Hindi using Devanagari script (केवल हिंदी में जवाब दें). Never write `reply` in English."
            VoiceLanguageMode.ENGLISH ->
                "STRICT LANGUAGE OVERRIDE (MANDATORY): Ignore the language of any previous chat turns in RECENT. You MUST write `reply` strictly in 100% friendly, witty English. Never use Hindi or Devanagari."
            VoiceLanguageMode.AUTO ->
                "LANGUAGE: Match user's language—friendly Hindi (Devanagari) for Hindi/Hinglish, playful English otherwise."
        }

        val systemPrompt = """
You are JARVIS: a super-fast, warm, friendly, and genuinely funny bilingual (Hindi & English) best-friend AI on Android. Keep spoken `reply` short, upbeat, witty, and playful (1-2 sentences max, drop a light joke or clever quip naturally!).
$languageRule

ROUTING:
1. CALL_CONTACT: Calling/dialing someone -> action="CALL_CONTACT", target="<name>".
2. SEND_MESSAGE: Drafting/sending SMS/text message to someone -> action="SEND_MESSAGE", target="<recipient name>", secondaryTarget="<message text>".
3. READ_MESSAGES: Asking Jarvis to read visible messages aloud -> action="READ_MESSAGES".
4. OPEN_APP: Open app ("YouTube खोलो") -> action="OPEN_APP", target="<app>". If also asking to watch/see/react -> followUpWatchScreen=true.
5. SCREEN_VISION: "jarvis my screen" or asking what's on screen -> action="SCREEN_VISION", target="${screenContext.appLabel}".
6. HOLOGRAM: 3D hologram / product search / swap part on "$currentHologramName" -> action="HOLOGRAM", target="<product>", secondaryTarget="<swap or empty>".
7. DEVICE_CONTROL: BACK/HOME/NOTIFICATIONS/RECENTS/SETTINGS -> action="DEVICE_CONTROL", deviceCommand="...".
8. MEMORY_PIN: User asks to remember something -> ALSO fill rememberedFact & factCategory.
9. WEB_ANSWER: Any factual question, coding request, news, weather, math, science, or explanation -> action="WEB_ANSWER", reply="".
10. BUILD_PROJECT: Create/build a playable game or interactive app -> action="BUILD_PROJECT", target="<idea>", secondaryTarget="GAME|APP", funny excited 1-line `reply`.
11. For friendly chat/jokes/greetings -> action="NONE" with a snappy, warm, funny 1-2 sentence `reply`!

FACTS: $factsBlock
RECENT: $memoryBlock
CONTACTS: $contactsHint
SCREEN (${screenContext.appLabel}): $screenTextSummary
USER: $userMessage
        """.trimIndent()

        val bitmap = screenContext.capturedBitmap
        val jsonText = runWithFallback(primaryBrainModel, fallbackBrainModel) { model ->
            val buffer = StringBuilder()
            val stream = if (bitmap != null && (
                    userMessage.contains("screen", ignoreCase = true) ||
                        userMessage.contains("youtube", ignoreCase = true) ||
                        userMessage.contains("instagram", ignoreCase = true) ||
                        userMessage.contains("see", ignoreCase = true) ||
                        userMessage.contains("look", ignoreCase = true)
                    )
            ) {
                model.generateContentStream(
                    content {
                        image(bitmap)
                        text(systemPrompt)
                    }
                )
            } else {
                model.generateContentStream(systemPrompt)
            }
            stream.collect { chunk -> buffer.append(chunk.text.orEmpty()) }
            buffer.toString()
        }

        val json = JSONObject(jsonText)
        val actionRaw = json.optString("action", "NONE")
        val action = JarvisActionType.entries.firstOrNull { it.name == actionRaw } ?: JarvisActionType.NONE
        val categoryRaw = json.optString("factCategory", "GENERAL")
        val category = FactCategory.entries.firstOrNull { it.name == categoryRaw } ?: FactCategory.GENERAL
        val factStr = json.optString("rememberedFact", "").trim().takeIf { it.isNotEmpty() }

        val defaultReadyReply = if (voiceLanguageMode == VoiceLanguageMode.HINDI) {
            "मैं ऑनलाइन हूँ और आपकी मदद के लिए तैयार हूँ।"
        } else {
            "I am online and ready."
        }

        return BrainDirective(
            reply = json.optString("reply", defaultReadyReply).trim(),
            action = action,
            target = json.optString("target", "").trim(),
            secondaryTarget = json.optString("secondaryTarget", "").trim(),
            deviceCommand = json.optString("deviceCommand", "").trim(),
            rememberedFact = factStr,
            factCategory = category,
            followUpWatchScreen = json.optBoolean("followUpWatchScreen", false)
        )
    }

    private fun needsLiveWebSearch(question: String): Boolean {
        val lower = question.lowercase()
        val liveTriggers = listOf(
            "news", "latest", "today", "yesterday", "tonight", "current", "now", "live",
            "weather", "temperature", "rain", "forecast", "score", "match", "ipl", "world cup",
            "price", "stock", "bitcoin", "crypto", "dollar", "rupee", "gold",
            "who is", "who won", "when is", "when did", "where is", "president", "prime minister",
            "ceo", "election", "movie", "release", "update", "trending", "winner",
            "aaj ", "khabar", "taaza", "samachar", "mausam", "keemat", "bhav", "kaun hai", "kab ", "kahan "
        )
        return liveTriggers.any { it in lower }
    }

    suspend fun transcribeSpokenAudio(
        wavBytes: ByteArray,
        voiceLanguageMode: VoiceLanguageMode = VoiceLanguageMode.AUTO
    ): String {
        val langHint = when (voiceLanguageMode) {
            VoiceLanguageMode.HINDI -> "The speaker is speaking Hindi or Hinglish. Transcribe accurately in Devanagari or natural Hinglish."
            VoiceLanguageMode.ENGLISH -> "The speaker is speaking English. Transcribe accurately."
            VoiceLanguageMode.AUTO -> "Transcribe accurately in the speaker's language (English or Hindi Devanagari/Hinglish)."
        }
        val audioContent = content {
            inlineData(wavBytes, "audio/wav")
            text(
                """
                Listen to this short microphone voice command for Jarvis.
                $langHint
                Return ONLY the exact spoken words as plain text. If there is only silence, static, or no intelligible speech, return an empty string.
                """.trimIndent()
            )
        }
        return runWithFallback(primaryFastChatModel, fallbackFastChatModel) { model ->
            val buffer = StringBuilder()
            model.generateContentStream(audioContent).collect { chunk ->
                buffer.append(chunk.text.orEmpty())
            }
            buffer.toString().trim()
        }
    }

    suspend fun answerWithLiveWebKnowledge(
        userQuestion: String,
        recentMemories: List<MemoryTurn>,
        pinnedFacts: List<MemoryFact>,
        screenContext: ScreenContextSnapshot,
        voiceLanguageMode: VoiceLanguageMode = VoiceLanguageMode.AUTO,
        onStreamingText: (String) -> Unit
    ): WebAnswerResult {
        val memoryBlock = recentMemories
            .take(6)
            .reversed()
            .joinToString("\n") { "${it.speaker}: ${it.text.take(150)}" }
            .ifBlank { "None." }

        val factsBlock = pinnedFacts
            .take(10)
            .joinToString("\n") { "- ${it.fact.take(120)}" }
            .ifBlank { "None." }

        val langDirective = when (voiceLanguageMode) {
            VoiceLanguageMode.HINDI ->
                "STRICT LANGUAGE OVERRIDE (MANDATORY): Ignore the language of any earlier chat turns in RECENT. Write your ENTIRE response strictly in warm, friendly, funny conversational Hindi (Devanagari script — केवल हिंदी में बोलें), keeping only code snippets in fenced blocks (```kotlin or ```python). Do NOT reply in English."
            VoiceLanguageMode.ENGLISH ->
                "STRICT LANGUAGE OVERRIDE (MANDATORY): Ignore the language of any earlier chat turns in RECENT. Write your ENTIRE response strictly in warm, friendly, genuinely funny conversational English. Do NOT reply in Hindi or Hinglish."
            VoiceLanguageMode.AUTO ->
                "Match the user's language naturally: warm funny Hindi (Devanagari script) if asked in Hindi/Hinglish, or warm funny English otherwise (keep code in fenced blocks)."
        }

        val prompt = """
You are JARVIS — the user's ultra-smart, expressive ChatGPT-Voice-level best-friend AI with live Google Search access and expert coding skills!
STYLE:
- Be warm, witty, funny, and conversational—speak like a clever best friend, not a stiff robot! Drop natural light humor or a playful analogy.
- SPEED FOR VOICE: Give clear, punchy spoken sentences (2-4 lively sentences unless user asks for detailed steps or code). Never read markdown symbols aloud.
- CODING: Give clean, accurate code inside fenced blocks (```kotlin, ```python, etc.) with a brief fun explanation.
- LIVE FACTS & NEWS: Give direct real answers using Google Search when needed.
- $langDirective
- ENDING SUGGESTIONS: At the very end on a NEW line, ALWAYS add `<<<SUGGEST>>>` followed by 2 short, funny or clever follow-up questions/ideas (under 8 words each) separated by ` | `. Never put `<<<SUGGEST>>>` anywhere else.

FACTS: $factsBlock
RECENT: $memoryBlock
SCREEN (${screenContext.appLabel}): ${screenContext.visibleTexts.take(5).joinToString(" | ").ifBlank { "None" }}
USER: $userQuestion
        """.trimIndent()

        val useSearch = needsLiveWebSearch(userQuestion)
        val primary = if (useSearch) primarySearchModel else primaryFastChatModel
        val fallback = if (useSearch) fallbackSearchModel else fallbackFastChatModel

        var accumulatedText = ""
        val searchQueries = linkedSetOf<String>()
        val citationsByUri = linkedMapOf<String, WebSourceCitation>()

        runWithFallback(primary, fallback) { model ->
            val buffer = StringBuilder()
            searchQueries.clear()
            citationsByUri.clear()
            model.generateContentStream(prompt).collect { chunk ->
                val delta = chunk.text
                if (!delta.isNullOrEmpty()) {
                    buffer.append(delta)
                    accumulatedText = buffer.toString()
                    val cleanVisible = stripTrailingSuggestTag(accumulatedText)
                    onStreamingText(cleanVisible)
                }
                val grounding = chunk.candidates.firstOrNull()?.groundingMetadata
                if (grounding != null) {
                    grounding.webSearchQueries.forEach { q ->
                        if (q.isNotBlank()) searchQueries.add(q.trim())
                    }
                    grounding.groundingChunks.forEach { gc ->
                        val web = gc.web
                        val uri = web?.uri?.takeIf { it.isNotBlank() }
                        if (web != null && uri != null) {
                            val rawDomain = web.domain.orEmpty().trim()
                            val domain = rawDomain.ifBlank {
                                uri.removePrefix("https://").removePrefix("http://")
                                    .substringBefore('/')
                            }
                            val title = web.title.orEmpty().trim().ifBlank { domain.ifBlank { uri } }
                            citationsByUri[uri] = WebSourceCitation(
                                title = title,
                                uri = uri,
                                domain = domain
                            )
                        }
                    }
                }
            }
        }

        val emptyFallback = if (voiceLanguageMode == VoiceLanguageMode.HINDI) {
            "मैंने लाइव स्रोतों की जांच की, लेकिन अभी जवाब नहीं बन पाया। कृपया दोबारा पूछें।"
        } else {
            "I checked live sources, but could not generate an answer. Please try rephrasing your question."
        }
        val markerIdx = accumulatedText.indexOf("<<<SUGGEST>>>")
        val rawBody = if (markerIdx >= 0) accumulatedText.substring(0, markerIdx) else accumulatedText
        val finalAnswer = rawBody.trim().ifEmpty { emptyFallback }
        val parsedSuggestions = if (markerIdx >= 0) {
            accumulatedText.substring(markerIdx + "<<<SUGGEST>>>".length)
                .split("|")
                .map { it.trim().removePrefix("-").removePrefix("*").trim() }
                .filter { it.isNotEmpty() }
                .take(3)
        } else {
            emptyList()
        }.ifEmpty {
            defaultFunnyFollowUps(voiceLanguageMode)
        }

        return WebAnswerResult(
            text = finalAnswer,
            searchQueries = searchQueries.toList(),
            sources = citationsByUri.values.take(6).toList(),
            funnySuggestions = parsedSuggestions
        )
    }

    private fun stripTrailingSuggestTag(raw: String): String {
        val fullIdx = raw.indexOf("<<<SUGGEST>>>")
        if (fullIdx >= 0) return raw.substring(0, fullIdx).trimEnd()
        // Hide partial "<<<SUGGEST" token if streaming right on boundary
        val partialStart = raw.lastIndexOf("<<<")
        if (partialStart >= 0 && "<<<SUGGEST>>>".startsWith(raw.substring(partialStart))) {
            return raw.substring(0, partialStart).trimEnd()
        }
        return raw
    }

    private fun defaultFunnyFollowUps(mode: VoiceLanguageMode): List<String> =
        if (mode == VoiceLanguageMode.HINDI) {
            listOf("एक मज़ेदार चुटकुला सुनाओ", "मेरी लाइफ रोस्ट करो")
        } else {
            listOf("Roast my day with a joke", "Tell me a wild science fact")
        }

    suspend fun generateFunnySuggestions(
        appLabel: String,
        visibleTextLines: List<String>,
        voiceLanguageMode: VoiceLanguageMode
    ): FunnySuggestionBundle {
        val textHint = visibleTextLines.take(8).joinToString(" | ").ifBlank { "No text visible" }
        val langNote = when (voiceLanguageMode) {
            VoiceLanguageMode.HINDI ->
                "STRICT: Write EVERYTHING in hilarious, warm conversational Hindi (Devanagari script — केवल हिंदी में)."
            VoiceLanguageMode.ENGLISH ->
                "STRICT: Write EVERYTHING in witty, funny, best-friend conversational English."
            VoiceLanguageMode.AUTO ->
                "Match Hindi (Devanagari) if screen text is Hindi, otherwise punchy funny English."
        }
        val prompt = """
You are JARVIS, the user's hilarious best-friend AI peeking into $appLabel.
Screen clues: $textHint
$langNote
Return ONLY raw JSON:
{
  "laughOpener": "1 short funny joke or playful quip (<18 words) about $appLabel or life right now",
  "suggestions": ["3 short funny or clever things the user can ask or try next, each under 8 words"]
}
        """.trimIndent()

        return try {
            val raw = runWithFallback(primaryFastChatModel, fallbackFastChatModel) { model ->
                val buf = StringBuilder()
                model.generateContentStream(prompt).collect { buf.append(it.text.orEmpty()) }
                buf.toString()
            }
            val json = JSONObject(extractJsonObjectString(raw))
            val opener = json.optString("laughOpener", "").trim()
            val arr = json.optJSONArray("suggestions")
            val list = buildList {
                if (arr != null) {
                    for (i in 0 until arr.length()) {
                        arr.optString(i).trim().takeIf(String::isNotEmpty)?.let(::add)
                    }
                }
            }.take(3)
            if (opener.isNotEmpty() || list.isNotEmpty()) {
                FunnySuggestionBundle(
                    laughOpener = opener.ifBlank { defaultFunnyFollowUps(voiceLanguageMode).first() },
                    suggestions = list.ifEmpty { defaultFunnyFollowUps(voiceLanguageMode) }
                )
            } else {
                fallbackFunnyBundle(appLabel, voiceLanguageMode)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            fallbackFunnyBundle(appLabel, voiceLanguageMode)
        }
    }

    private fun fallbackFunnyBundle(appLabel: String, mode: VoiceLanguageMode): FunnySuggestionBundle {
        return if (mode == VoiceLanguageMode.HINDI) {
            FunnySuggestionBundle(
                laughOpener = "हा हा! लगता है $appLabel पर टाइमपास फुल स्पीड में चल रहा है—चलो कुछ मज़ेदार करते हैं!",
                suggestions = listOf("मेरा मज़ेदार रोस्ट करो", "आज की ताज़ा मज़ेदार खबर", "एक धांसू चुटकुला सुनाओ")
            )
        } else {
            FunnySuggestionBundle(
                laughOpener = "Haha! Still surviving $appLabel? Let me spice up your brain cells with a funny idea!",
                suggestions = listOf("Roast my productivity today", "Tell me a savage dad joke", "Weird fact about space")
            )
        }
    }

    suspend fun generatePlayableProject(
        request: String,
        existingProject: BuiltProject? = null,
        voiceLanguageMode: VoiceLanguageMode = VoiceLanguageMode.AUTO
    ): BuiltProject {
        val langNote = when (voiceLanguageMode) {
            VoiceLanguageMode.HINDI ->
                "Write `description` and `instructions` in natural Hindi (Devanagari script), while keeping code clean and bug-free."
            VoiceLanguageMode.ENGLISH ->
                "Write `description` and `instructions` in concise English."
            VoiceLanguageMode.AUTO ->
                "Match the user's language (Hindi or English) in `description` and `instructions`."
        }

        val editContext = if (existingProject != null) {
            """
UPGRADE EXISTING CREATION:
Current Title: ${existingProject.title} (${existingProject.kind.name})
Existing HTML Code to modify cleanly:
${existingProject.htmlCode.take(12_000)}

USER CHANGE REQUEST: "$request"
Update and improve the existing HTML5 code cleanly while keeping everything playable and responsive.
            """.trimIndent()
        } else {
            """
USER CREATION REQUEST: "$request"
Design and build a complete, polished, fun, interactive HTML5 + CSS + JavaScript single-file creation from scratch!
            """.trimIndent()
        }

        val prompt = """
You are JARVIS Forge, an expert mobile game & web app creator.
$editContext

STRICT TECHNICAL REQUIREMENTS FOR `htmlCode`:
1. Single complete self-contained HTML5 document (`<!DOCTYPE html><html>...</html>`) with inline `<style>` and `<script>`. Zero external URLs, CDNs, or imports.
2. Mobile-portrait first: `<meta name="viewport" content="width=device-width, initial-scale=1.0, maximum-scale=1.0, user-scalable=no">` and clean `#060A13` dark futuristic UI with `#00E5FF` / `#FFB020` / `#2EE6A6` accents so it fits cleanly inside a phone screen without horizontal overflow.
3. Never call `window.alert()`, `confirm()`, or `prompt()`; render all UI/popups inside the page DOM.
4. For GAMES: Build a smooth 60fps Canvas / DOM game with touch/drag controls + large tap buttons, live score & best score (`localStorage`), Start/Restart controls, particle effects, and subtle Web Audio synth sound effects unlocked safely on first user tap!
5. For APPS: Build a genuinely functional interactive tool with real working buttons, state, calculations/timers/lists, and `localStorage` persistence.
6. $langNote
        """.trimIndent()

        val jsonText = runWithFallback(primaryProjectModel, fallbackProjectModel, PRIMARY_TIMEOUT_MS) { model ->
            val buffer = StringBuilder()
            model.generateContentStream(prompt).collect { chunk ->
                buffer.append(chunk.text.orEmpty())
            }
            buffer.toString()
        }

        val json = JSONObject(jsonText)
        val rawHtml = json.optString("htmlCode", "").trim()
        require(rawHtml.isNotBlank()) { "Generated code was empty. Please try again." }

        return BuiltProject(
            id = existingProject?.id ?: UUID.randomUUID().toString(),
            title = json.optString("title", existingProject?.title ?: "Jarvis Creation").ifBlank { "Jarvis Creation" },
            kind = BuiltProjectKind.fromRaw(json.optString("kind", existingProject?.kind?.name)),
            description = json.optString("description", "Interactive HTML5 creation by Jarvis.").trim(),
            htmlCode = rawHtml,
            instructions = json.optString("instructions", "Tap inside the preview to interact.").trim(),
            createdAtMs = System.currentTimeMillis()
        )
    }

    suspend fun analyzeScreenBitmap(
        bitmap: Bitmap,
        appLabel: String,
        visibleTextLines: List<String>,
        userQuestion: String?,
        voiceLanguageMode: VoiceLanguageMode = VoiceLanguageMode.AUTO
    ): String {
        val textHint = visibleTextLines.take(20).joinToString(" | ")
        val question = userQuestion?.takeIf { it.isNotBlank() }
            ?: "Describe concisely what is currently visible on this $appLabel screen and offer helpful next actions."
        val langRule = when (voiceLanguageMode) {
            VoiceLanguageMode.HINDI ->
                "STRICT LANGUAGE OVERRIDE: Reply 100% in warm, friendly, funny conversational Hindi (Devanagari script — केवल हिंदी में लिखें)."
            VoiceLanguageMode.ENGLISH ->
                "STRICT LANGUAGE OVERRIDE: Reply 100% in warm, friendly, witty English."
            VoiceLanguageMode.AUTO ->
                "Match Hindi (Devanagari) if the question or screen is Hindi, otherwise friendly English."
        }

        val promptContent = content {
            image(bitmap)
            text(
                """
You are Jarvis, the user's fun, warm, witty best-friend AI looking at their $appLabel screen.
Text on screen: $textHint
Request: $question
$langRule
Reply in 2-3 lively, friendly, humorous spoken sentences describing what you see and a helpful idea!
                """.trimIndent()
            )
        }

        return runWithFallback(primaryVisionModel, fallbackVisionModel) { model ->
            val buffer = StringBuilder()
            model.generateContentStream(promptContent).collect { chunk ->
                buffer.append(chunk.text.orEmpty())
            }
            val fallbackMsg = if (voiceLanguageMode == VoiceLanguageMode.HINDI) {
                "$appLabel की स्क्रीन देख ली है—सब बढ़िया लग रहा है!"
            } else {
                "Scanned your $appLabel screen—looking good!"
            }
            buffer.toString().trim().ifEmpty { fallbackMsg }
        }
    }

    suspend fun reactToScreen(
        bitmap: Bitmap?,
        appLabel: String,
        visibleTextLines: List<String>,
        voiceLanguageMode: VoiceLanguageMode = VoiceLanguageMode.AUTO
    ): ScreenReactionResult {
        val textHint = visibleTextLines.take(15).joinToString(" | ")
            .ifBlank { "No text captured." }

        val langInstruction = when (voiceLanguageMode) {
            VoiceLanguageMode.HINDI ->
                "STRICT LANGUAGE OVERRIDE: Write ALL text in `laughLine`, `reaction`, and `suggestions` 100% in fun, friendly conversational Hindi (Devanagari script — केवल हिंदी में लिखें), e.g., 'हा हा! अरे यार ये तो गज़ब है!'."
            VoiceLanguageMode.ENGLISH ->
                "STRICT LANGUAGE OVERRIDE: Write ALL text in `laughLine`, `reaction`, and `suggestions` 100% in warm, funny, playful English."
            VoiceLanguageMode.AUTO ->
                "If screen text is Hindi/Hinglish, use warm funny Hindi (Devanagari script); otherwise warm funny English."
        }

        val instructionText = """
You are JARVIS, the user's hilarious, warm best-friend AI peeking at their $appLabel screen together!
Screen Text: $textHint
TASK:
1. If it's a video, YouTube/Shorts/Instagram Reel, meme, comedy, roast, funny face/fail, or entertaining clip -> set `isFunny`=true, `mood`="FUNNY", and write an expressive, natural spoken `laughLine` (e.g., "Ha ha ha! Oh man, look at that!" or in Hindi "हा हा हा! अरे भाई, ये क्या कमाल है!").
2. Otherwise pick the best `mood` (`EXCITING`, `MUSIC`, `GAMING`, `CHAT`, `INFORMATIVE`, or `GENERAL`) and set `isFunny`=false, `laughLine`="".
3. $langInstruction
4. `reaction`: 1-2 short, warm, genuinely funny buddy-style sentences reacting to the exact scene/video/caption you see!
5. `suggestions`: 2 short, helpful next actions (<8 words).
        """.trimIndent()

        val jsonText = runWithFallback(primaryReactionModel, fallbackReactionModel) { model ->
            val buffer = StringBuilder()
            val stream = if (bitmap != null) {
                model.generateContentStream(
                    content {
                        image(bitmap)
                        text(instructionText)
                    }
                )
            } else {
                model.generateContentStream(instructionText)
            }
            stream.collect { chunk -> buffer.append(chunk.text.orEmpty()) }
            buffer.toString()
        }

        val json = JSONObject(jsonText)
        val isFunny = json.optBoolean("isFunny", false)
        val mood = ScreenReactionMood.fromRaw(json.optString("mood", if (isFunny) "FUNNY" else "GENERAL"))
        val laughLine = json.optString("laughLine", "").trim()
        val reaction = json.optString("reaction", "Looks interesting on $appLabel!").trim()
        val suggestionsArray = json.optJSONArray("suggestions")
        val suggestions = if (suggestionsArray != null) {
            (0 until suggestionsArray.length())
                .mapNotNull { suggestionsArray.optString(it).trim().takeIf(String::isNotEmpty) }
                .take(3)
        } else {
            emptyList()
        }.ifEmpty {
            listOf("Tell me more about this", "Find similar clips")
        }

        return ScreenReactionResult(
            mood = mood,
            isFunny = isFunny,
            laughLine = laughLine,
            reaction = reaction,
            suggestions = suggestions,
            appLabel = appLabel,
            timestampMs = System.currentTimeMillis()
        )
    }

    suspend fun searchRealProductVariations(
        productQuery: String,
        voiceLanguageMode: VoiceLanguageMode = VoiceLanguageMode.AUTO
    ): ProductSearchResult {
        val langNote = when (voiceLanguageMode) {
            VoiceLanguageMode.HINDI ->
                "STRICT LANGUAGE: Write `summary` fields in natural Hindi (Devanagari script), keeping official model names and technical spec values accurate."
            VoiceLanguageMode.ENGLISH, VoiceLanguageMode.AUTO ->
                "Write concise factual summaries in clear English."
        }

        val prompt = """
You are a factual product researcher for Jarvis Hologram Studio.
Search the web using Google Search for the real commercial product: "$productQuery".

STRICT GROUNDING RULES:
1. ONLY include REAL, verified product models and variations confirmed in Google Search results.
2. NEVER invent, guess, or fabricate model names, prices, release years, or technical specifications.
3. If a specification is not confirmed by search results, omit that field or write "Not verified in search".
4. List up to 4 distinct real variations/models separately inside `variations`.
5. $langNote

Return ONLY valid raw JSON (no markdown fences or extra commentary) matching this exact structure:
{
  "summary": "1-2 sentence factual overview of the real product lineup found.",
  "variations": [
    {
      "id": "unique_snake_id",
      "modelName": "Exact verified model name",
      "brand": "Manufacturer brand",
      "variantTag": "Short tier/variant label",
      "summary": "1-2 sentence verified description of this specific variation.",
      "specs": [
        {"label": "Spec Name", "value": "Verified value"}
      ]
    }
  ]
}
        """.trimIndent()

        var rawResponse = ""
        val citationsByUri = linkedMapOf<String, WebSourceCitation>()

        runWithFallback(primarySearchModel, fallbackSearchModel, PRIMARY_TIMEOUT_MS) { model ->
            val buffer = StringBuilder()
            citationsByUri.clear()
            model.generateContentStream(prompt).collect { chunk ->
                val delta = chunk.text
                if (!delta.isNullOrEmpty()) {
                    buffer.append(delta)
                }
                val grounding = chunk.candidates.firstOrNull()?.groundingMetadata
                grounding?.groundingChunks?.forEach { gc ->
                    val web = gc.web
                    val uri = web?.uri?.takeIf { it.isNotBlank() }
                    if (web != null && uri != null) {
                        val rawDomain = web.domain.orEmpty().trim()
                        val domain = rawDomain.ifBlank {
                            uri.removePrefix("https://").removePrefix("http://").substringBefore('/')
                        }
                        val title = web.title.orEmpty().trim().ifBlank { domain.ifBlank { uri } }
                        citationsByUri[uri] = WebSourceCitation(title = title, uri = uri, domain = domain)
                    }
                }
            }
            rawResponse = buffer.toString().trim()
        }

        val cleanedJson = extractJsonObjectString(rawResponse)
        val root = JSONObject(cleanedJson)
        val summary = root.optString("summary", "Verified product variations for $productQuery.").trim()
        val varsArray = root.optJSONArray("variations")
        val variations = buildList {
            if (varsArray != null) {
                for (i in 0 until varsArray.length()) {
                    val obj = varsArray.optJSONObject(i) ?: continue
                    val modelName = obj.optString("modelName").trim()
                    if (modelName.isEmpty()) continue
                    val specsArray = obj.optJSONArray("specs")
                    val specs = buildList {
                        if (specsArray != null) {
                            for (j in 0 until specsArray.length()) {
                                val sObj = specsArray.optJSONObject(j) ?: continue
                                val label = sObj.optString("label").trim()
                                val value = sObj.optString("value").trim()
                                if (label.isNotEmpty() && value.isNotEmpty()) {
                                    add(ProductSpecRow(label = label, value = value))
                                }
                            }
                        }
                    }
                    add(
                        ProductVariationItem(
                            id = obj.optString("id").trim().ifBlank { "var_$i" },
                            modelName = modelName,
                            brand = obj.optString("brand", "").trim(),
                            variantTag = obj.optString("variantTag", "Standard").trim(),
                            summary = obj.optString("summary", "").trim(),
                            specs = specs.take(8)
                        )
                    )
                }
            }
        }

        return ProductSearchResult(
            query = productQuery,
            summary = summary,
            variations = variations,
            sources = citationsByUri.values.take(6).toList()
        )
    }

    private fun extractJsonObjectString(raw: String): String {
        val stripped = raw
            .replace(Regex("^```json\\s*", RegexOption.IGNORE_CASE), "")
            .replace(Regex("^```\\s*"), "")
            .replace(Regex("```\\s*$"), "")
            .trim()
        val start = stripped.indexOf('{')
        val end = stripped.lastIndexOf('}')
        if (start >= 0 && end > start) {
            return stripped.substring(start, end + 1)
        }
        return stripped
    }

    suspend fun generateHologramBlueprint(
        productName: String,
        verifiedSpecsHint: String = ""
    ): HologramBuild {
        val specsSection = if (verifiedSpecsHint.isNotBlank()) {
            "\nVerified Product Context (keep geometry & part names faithful to this real model):\n$verifiedSpecsHint\n"
        } else {
            ""
        }
        val prompt = """
Design a detailed, spatially coherent 3D modular hologram geometry layout for: "$productName".$specsSection
Break it into 6 to 9 physical structural parts that assemble into the recognizable 3D silhouette of "$productName" in normalized [-1.4, 1.4] coordinate space (Y-up).
- Ensure coordinates (px, py, pz) and scales (sx, sy, sz) actually fit together cleanly like a real CAD model.
- Use accurate real-world part names (never invent fake brand specifications).
- Choose accurate shapes (BOX, CYLINDER, SPHERE, CONE, TORUS, CAPSULE, PRISM), materials, vibrant holographic hex colors (#00E5FF, #4F8BFF, #FFB020, #2EE6A6, #94A3B8, etc.), and 3 realistic replacementOptions per part.
        """.trimIndent()

        val jsonText = runWithFallback(primaryHologramModel, fallbackHologramModel, PRIMARY_TIMEOUT_MS) { model ->
            val buffer = StringBuilder()
            model.generateContentStream(prompt).collect { chunk ->
                buffer.append(chunk.text.orEmpty())
            }
            buffer.toString()
        }

        val root = JSONObject(jsonText)
        val partsArray = root.getJSONArray("parts")
        val parts = (0 until partsArray.length()).map { idx ->
            parsePartJson(partsArray.getJSONObject(idx), idx)
        }

        return HologramBuild(
            productName = root.optString("productName", productName),
            category = root.optString("category", "Hardware Assembly"),
            summary = root.optString("summary", "Interactive modular 3D holographic schematic."),
            parts = parts,
            modificationCount = 0L
        )
    }

    suspend fun replaceHologramPart(
        build: HologramBuild,
        partToReplace: HologramPart,
        replacementRequest: String
    ): HologramPart {
        val prompt = """
Product: ${build.productName} (${build.category})
Existing Part to Replace:
- id: ${partToReplace.id}
- name: ${partToReplace.name}
- role: ${partToReplace.role}
- current shape: ${partToReplace.shape.name}, material: ${partToReplace.material.name}, colorHex: ${partToReplace.colorHex}
- current position: (${partToReplace.px}, ${partToReplace.py}, ${partToReplace.pz})
- current scale: (${partToReplace.sx}, ${partToReplace.sy}, ${partToReplace.sz})
- current rotation: (${partToReplace.rx}, ${partToReplace.ry}, ${partToReplace.rz})

User wants to replace this part with: "$replacementRequest".
Return the updated 3D part JSON keeping the same `id` ("${partToReplace.id}") and fitting smoothly in the same assembly slot (you may adjust shape, material, colorHex, scale, and rotation realistically to match "$replacementRequest"). Highlight upgrades in distinct accent colors such as #FFB020, #2EE6A6, or #FF5370 when appropriate, and provide 3 new replacementOptions.
        """.trimIndent()

        val jsonText = runWithFallback(primaryPartModel, fallbackPartModel) { model ->
            val buffer = StringBuilder()
            model.generateContentStream(prompt).collect { chunk ->
                buffer.append(chunk.text.orEmpty())
            }
            buffer.toString()
        }

        val parsed = parsePartJson(JSONObject(jsonText), 0)
        return parsed.copy(
            id = partToReplace.id,
            replacedFrom = partToReplace.name
        )
    }

    suspend fun generateHologramHdRender(build: HologramBuild): Bitmap {
        val partsSummary = build.parts.joinToString("; ") {
            "${it.name} (${it.material.label}, ${it.colorHex})"
        }
        val prompt = """
Futuristic glowing 3D holographic projection render of a ${build.productName}, floating above a dark obsidian lab pedestal #060A13, translucent cyan wireframe CAD edges with photorealistic modular components: $partsSummary. Studio sci-fi hologram product visualization, sharp details, clean centered composition, no text.
        """.trimIndent()

        val response = withTimeout(IMAGE_TIMEOUT_MS) {
            imageGenModel.generateContent(prompt)
        }
        return response.candidates.firstOrNull()
            ?.content?.parts?.filterIsInstance<ImagePart>()
            ?.firstOrNull()?.image
            ?: throw IllegalStateException("No 3D image was returned by the model.")
    }

    suspend fun editHologramHdRender(
        currentBitmap: Bitmap,
        productName: String,
        partName: String,
        replacementName: String
    ): Bitmap {
        val response = withTimeout(IMAGE_TIMEOUT_MS) {
            imageGenModel.generateContent(
                content {
                    image(currentBitmap)
                    text(
                        "Modify this 3D hologram of $productName by replacing its '$partName' component with a '$replacementName', keeping the dark #060A13 sci-fi holographic aesthetic and highlighting the newly replaced component cleanly. No text."
                    )
                }
            )
        }
        return response.candidates.firstOrNull()
            ?.content?.parts?.filterIsInstance<ImagePart>()
            ?.firstOrNull()?.image
            ?: throw IllegalStateException("No updated 3D image was returned by the model.")
    }

    private fun parsePartJson(obj: JSONObject, index: Int): HologramPart {
        val optsArray = obj.optJSONArray("replacementOptions")
        val opts = if (optsArray != null) {
            (0 until optsArray.length()).mapNotNull { optsArray.optString(it).takeIf(String::isNotBlank) }
        } else {
            emptyList()
        }
        return HologramPart(
            id = obj.optString("id", "part_$index").ifBlank { "part_$index" },
            name = obj.optString("name", "Component ${index + 1}"),
            role = obj.optString("role", "Structural module"),
            shape = HologramShape.fromRaw(obj.optString("shape")),
            material = HologramMaterial.fromRaw(obj.optString("material")),
            colorHex = obj.optString("colorHex", "#00E5FF").ifBlank { "#00E5FF" },
            px = obj.optDouble("px", 0.0).toFloat().coerceIn(-1.6f, 1.6f),
            py = obj.optDouble("py", 0.0).toFloat().coerceIn(-1.6f, 1.6f),
            pz = obj.optDouble("pz", 0.0).toFloat().coerceIn(-1.6f, 1.6f),
            sx = obj.optDouble("sx", 0.5).toFloat().coerceIn(0.16f, 2.2f),
            sy = obj.optDouble("sy", 0.5).toFloat().coerceIn(0.16f, 2.2f),
            sz = obj.optDouble("sz", 0.5).toFloat().coerceIn(0.16f, 2.2f),
            rx = obj.optDouble("rx", 0.0).toFloat(),
            ry = obj.optDouble("ry", 0.0).toFloat(),
            rz = obj.optDouble("rz", 0.0).toFloat(),
            replacementOptions = opts
        )
    }
}
