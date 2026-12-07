package com.example.data.voice

import android.content.Context
import android.util.Log
import com.example.data.model.DeviceContact
import com.example.data.model.VoiceLanguageMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

private const val TAG = "VoiceCmdStore"

data class SavedVoiceCommand(
    val id: String,
    val triggerPhrase: String,
    val actionDescription: String,
    val mappedInstruction: String,
    val isBuiltIn: Boolean = false,
    val createdAtMs: Long = System.currentTimeMillis()
)

enum class JarvisFeatureKind {
    VOICE_ANSWER_MODE,
    FLOATING_ORB_BG,
    SCREEN_OFF_VOICE,
    WAKE_WORD,
    VOICE_MUTE,
    CALL_ANNOUNCER,
    ALL_FEATURES
}

enum class JarvisFeatureNav {
    HOLOGRAM_STUDIO,
    FORGE_STUDIO,
    SCREEN_VISION,
    MEMORY_VAULT,
    CONTROL_HUB,
    MESSAGING,
    CORE_CHAT
}

sealed interface VoiceShortcutMatch {
    data object WakeWordOnly : VoiceShortcutMatch
    data class SwitchLanguage(val mode: VoiceLanguageMode) : VoiceShortcutMatch
    data class FeatureToggle(val feature: JarvisFeatureKind, val enable: Boolean) : VoiceShortcutMatch
    data class OpenHubFeature(val nav: JarvisFeatureNav) : VoiceShortcutMatch
    data object FunnySuggestionsRequest : VoiceShortcutMatch
    data object WatchMyScreen : VoiceShortcutMatch
    data class CallContact(val contactQuery: String) : VoiceShortcutMatch
    data object AskWhoToCall : VoiceShortcutMatch
    data class SendMessage(val recipientQuery: String, val body: String) : VoiceShortcutMatch
    data class SendLastReplyTo(val recipientQuery: String) : VoiceShortcutMatch
    data object ConfirmPendingMessage : VoiceShortcutMatch
    data object CancelPendingMessage : VoiceShortcutMatch
    data object ReadMessages : VoiceShortcutMatch
    data object AnswerIncomingCall : VoiceShortcutMatch
    data object DeclineIncomingCall : VoiceShortcutMatch
    data object WhoIsCalling : VoiceShortcutMatch
    data class SaveContact(val name: String, val phoneNumber: String) : VoiceShortcutMatch
    data class SaveCustomCommand(val triggerPhrase: String, val mappedInstruction: String) : VoiceShortcutMatch
    data class CustomCommand(val triggerPhrase: String, val mappedInstruction: String) : VoiceShortcutMatch
}

class SavedVoiceCommandStore(context: Context) {

    private val appContext = context.applicationContext
    private val commandsFile = File(appContext.filesDir, "jarvis_saved_voice_commands.json")
    private val contactsFile = File(appContext.filesDir, "jarvis_saved_voice_contacts.json")

    val builtInCommands: List<SavedVoiceCommand> = listOf(
        SavedVoiceCommand(
            id = "builtin_my_screen",
            triggerPhrase = "Jarvis my screen",
            actionDescription = "Watches the video/app on your screen, reacts & gives suggestions",
            mappedInstruction = "WATCH_SCREEN",
            isBuiltIn = true
        ),
        SavedVoiceCommand(
            id = "builtin_call_contact",
            triggerPhrase = "Jarvis call <name> / <name>",
            actionDescription = "Tell Jarvis any contact name to call them hands-free",
            mappedInstruction = "CALL_CONTACT",
            isBuiltIn = true
        ),
        SavedVoiceCommand(
            id = "builtin_pick_call",
            triggerPhrase = "Jarvis pick my call",
            actionDescription = "Answers an incoming ringing call when you permit",
            mappedInstruction = "ANSWER_CALL",
            isBuiltIn = true
        ),
        SavedVoiceCommand(
            id = "builtin_who_calling",
            triggerPhrase = "Jarvis who is calling",
            actionDescription = "Tells you the caller name or number when ringing",
            mappedInstruction = "WHO_IS_CALLING",
            isBuiltIn = true
        ),
        SavedVoiceCommand(
            id = "builtin_send_message",
            triggerPhrase = "Jarvis message <name> <text>",
            actionDescription = "Drafts a message to a contact and confirms before sending",
            mappedInstruction = "SEND_MESSAGE",
            isBuiltIn = true
        ),
        SavedVoiceCommand(
            id = "builtin_read_messages",
            triggerPhrase = "Jarvis read messages",
            actionDescription = "Reads visible messages on your active chat screen aloud",
            mappedInstruction = "READ_MESSAGES",
            isBuiltIn = true
        ),
        SavedVoiceCommand(
            id = "builtin_switch_language",
            triggerPhrase = "Jarvis talk in Hindi / English",
            actionDescription = "Switches all spoken replies and responses strictly to Hindi or English",
            mappedInstruction = "SWITCH_LANGUAGE",
            isBuiltIn = true
        ),
        SavedVoiceCommand(
            id = "builtin_voice_answer_mode",
            triggerPhrase = "Start voice mode / ChatGPT mode",
            actionDescription = "Starts continuous ChatGPT-style live voice Q&A with funny suggestions",
            mappedInstruction = "VOICE_ANSWER_MODE",
            isBuiltIn = true
        ),
        SavedVoiceCommand(
            id = "builtin_all_features",
            triggerPhrase = "Start all features / Start orb",
            actionDescription = "Turns on floating orb, wake word, screen-off listening, and voice mode by voice or message",
            mappedInstruction = "START_ALL_FEATURES",
            isBuiltIn = true
        ),
        SavedVoiceCommand(
            id = "builtin_funny_suggestions",
            triggerPhrase = "Give me funny suggestions",
            actionDescription = "Drops witty jokes and funny next ideas right here or over any app",
            mappedInstruction = "FUNNY_SUGGESTIONS",
            isBuiltIn = true
        )
    )

    suspend fun loadAllCommands(): List<SavedVoiceCommand> = withContext(Dispatchers.IO) {
        builtInCommands + loadCustomCommandsSync()
    }

    fun loadCustomCommandsSync(): List<SavedVoiceCommand> {
        if (!commandsFile.exists()) return emptyList()
        return try {
            val raw = commandsFile.readText()
            if (raw.isBlank()) return emptyList()
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val trigger = obj.optString("triggerPhrase").trim()
                    val mapped = obj.optString("mappedInstruction").trim()
                    if (trigger.isNotEmpty() && mapped.isNotEmpty()) {
                        add(
                            SavedVoiceCommand(
                                id = obj.optString("id", UUID.randomUUID().toString()),
                                triggerPhrase = trigger,
                                actionDescription = obj.optString("actionDescription", mapped),
                                mappedInstruction = mapped,
                                isBuiltIn = false,
                                createdAtMs = obj.optLong("createdAtMs", System.currentTimeMillis())
                            )
                        )
                    }
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed loading saved voice commands", e)
            emptyList()
        }
    }

    suspend fun saveCustomCommand(triggerPhrase: String, mappedInstruction: String): List<SavedVoiceCommand> =
        withContext(Dispatchers.IO) {
            val cleanTrigger = triggerPhrase.trim()
            val cleanMapped = mappedInstruction.trim()
            if (cleanTrigger.isEmpty() || cleanMapped.isEmpty()) return@withContext loadAllCommands()

            val current = loadCustomCommandsSync()
                .filterNot { it.triggerPhrase.equals(cleanTrigger, ignoreCase = true) }
                .toMutableList()
            current.add(
                0,
                SavedVoiceCommand(
                    id = UUID.randomUUID().toString(),
                    triggerPhrase = cleanTrigger,
                    actionDescription = "Runs: $cleanMapped",
                    mappedInstruction = cleanMapped,
                    isBuiltIn = false,
                    createdAtMs = System.currentTimeMillis()
                )
            )
            persistCustomCommands(current.take(30))
            builtInCommands + current.take(30)
        }

    suspend fun deleteCustomCommand(id: String): List<SavedVoiceCommand> = withContext(Dispatchers.IO) {
        val updated = loadCustomCommandsSync().filterNot { it.id == id }
        persistCustomCommands(updated)
        builtInCommands + updated
    }

    private fun persistCustomCommands(list: List<SavedVoiceCommand>) {
        try {
            val arr = JSONArray()
            list.forEach { cmd ->
                arr.put(
                    JSONObject().apply {
                        put("id", cmd.id)
                        put("triggerPhrase", cmd.triggerPhrase)
                        put("actionDescription", cmd.actionDescription)
                        put("mappedInstruction", cmd.mappedInstruction)
                        put("createdAtMs", cmd.createdAtMs)
                    }
                )
            }
            commandsFile.writeText(arr.toString())
        } catch (e: Exception) {
            Log.e(TAG, "Failed saving voice commands", e)
        }
    }

    suspend fun loadVoiceSavedContacts(): List<DeviceContact> = withContext(Dispatchers.IO) {
        loadVoiceSavedContactsSync()
    }

    fun loadVoiceSavedContactsSync(): List<DeviceContact> {
        if (!contactsFile.exists()) return emptyList()
        return try {
            val raw = contactsFile.readText()
            if (raw.isBlank()) return emptyList()
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val name = obj.optString("name").trim()
                    val num = obj.optString("phoneNumber").trim()
                    if (name.isNotEmpty() && num.isNotEmpty()) {
                        add(
                            DeviceContact(
                                id = obj.optString("id", UUID.randomUUID().toString()),
                                name = name,
                                phoneNumber = num,
                                label = "Voice Saved"
                            )
                        )
                    }
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed loading voice-saved contacts", e)
            emptyList()
        }
    }

    suspend fun saveVoiceContact(name: String, phoneNumber: String): List<DeviceContact> =
        withContext(Dispatchers.IO) {
            val cleanName = name.trim()
            val cleanNumber = phoneNumber.trim()
            if (cleanName.isEmpty() || cleanNumber.isEmpty()) return@withContext loadVoiceSavedContactsSync()

            val current = loadVoiceSavedContactsSync()
                .filterNot { it.name.equals(cleanName, ignoreCase = true) }
                .toMutableList()
            current.add(
                0,
                DeviceContact(
                    id = UUID.randomUUID().toString(),
                    name = cleanName,
                    phoneNumber = cleanNumber,
                    label = "Voice Saved"
                )
            )
            try {
                val arr = JSONArray()
                current.forEach { c ->
                    arr.put(
                        JSONObject().apply {
                            put("id", c.id)
                            put("name", c.name)
                            put("phoneNumber", c.phoneNumber)
                        }
                    )
                }
                contactsFile.writeText(arr.toString())
            } catch (e: Exception) {
                Log.e(TAG, "Failed persisting voice contact", e)
            }
            current
        }

    fun matchVoiceShortcut(
        spokenText: String,
        isCallRinging: Boolean = false,
        hasPendingMessageDraft: Boolean = false
    ): VoiceShortcutMatch? {
        val raw = spokenText.trim()
        if (raw.isEmpty()) return null

        val normalized = raw
            .lowercase()
            .replace(Regex("[^\\p{L}\\p{N}\\s]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()

        // 0. Pure wake word ("Jarvis", "Hey Jarvis", "जार्विस", "हे जार्विस")
        val pureWakePhrases = setOf(
            "jarvis", "hey jarvis", "hi jarvis", "ok jarvis", "okay jarvis", "yo jarvis",
            "hello jarvis", "hey there jarvis", "listen jarvis",
            "जार्विस", "हे जार्विस", "अरे जार्विस", "सुनो जार्विस"
        )
        if (normalized in pureWakePhrases) {
            return VoiceShortcutMatch.WakeWordOnly
        }

        // Strip optional wake/greeting prefix ("Hey Jarvis ...", "Ok Jarvis ...", "Jarvis ...", "हे जार्विस ...")
        val strippedCommand = normalized
            .replace(
                Regex("^(?:(?:hey|hi|ok|okay|yo|hello|hey there|listen|हे|अरे|सुनो)\\s+)?(?:jarvis|जार्विस)\\s+"),
                ""
            )
            .trim()
            .ifEmpty { normalized }

        // 0.5 Switch Language ("Jarvis talk in Hindi", "Jarvis talk in English", "हिंदी में बात करो")
        val hindiSwitchRegex = Regex(
            "^(?:please\\s+)?(?:(?:talk|speak|reply|answer|chat|converse|respond|switch|change|set)(?:\\s+(?:to|in|with|me))?\\s+(?:in\\s+|to\\s+)?hindi(?:\\s+(?:only|language|mode))?|hindi\\s+(?:mode|only)|(?:hindi|हिंदी)\\s+(?:mein|me|में)\\s+(?:baat|bol|bolo|jawab|बात|बोलो).*|hindi\\s+(?:chalu|on)\\s*karo)$"
        )
        val englishSwitchRegex = Regex(
            "^(?:please\\s+)?(?:(?:talk|speak|reply|answer|chat|converse|respond|switch|change|set)(?:\\s+(?:to|in|with|me))?\\s+(?:in\\s+|to\\s+)?english(?:\\s+(?:only|language|mode))?|english\\s+(?:mode|only)|(?:english|इंग्लिश|अंग्रेजी)\\s+(?:mein|me|में)\\s+(?:baat|bol|bolo|jawab|बात|बोलो).*|english\\s+(?:chalu|on)\\s*karo)$"
        )
        val autoLangSwitchRegex = Regex(
            "^(?:please\\s+)?(?:(?:talk|speak|switch)\\s+(?:in\\s+|to\\s+)?(?:both|auto|bilingual)|(?:auto|bilingual)\\s+(?:language\\s+)?mode)$"
        )
        when {
            hindiSwitchRegex.matches(strippedCommand) -> return VoiceShortcutMatch.SwitchLanguage(VoiceLanguageMode.HINDI)
            englishSwitchRegex.matches(strippedCommand) -> return VoiceShortcutMatch.SwitchLanguage(VoiceLanguageMode.ENGLISH)
            autoLangSwitchRegex.matches(strippedCommand) -> return VoiceShortcutMatch.SwitchLanguage(VoiceLanguageMode.AUTO)
        }

        // 0.6 Voice & Message Feature Toggles ("start voice mode", "start all features", "start floating orb", etc.)
        matchFeatureOrNavCommand(strippedCommand)?.let { return it }

        // 1. Save custom command by voice
        val saveCmdRegex = Regex(
            "^(?:save\\s+(?:this\\s+)?command|save\\s+voice\\s+command|when\\s+i\\s+say)\\s+(.+?)\\s+(?:means|to|do|then)\\s+(.+)$",
            RegexOption.IGNORE_CASE
        )
        saveCmdRegex.find(strippedCommand)?.let { match ->
            val trigger = match.groupValues[1].trim()
            val mapped = match.groupValues[2].trim()
            if (trigger.isNotEmpty() && mapped.isNotEmpty()) {
                return VoiceShortcutMatch.SaveCustomCommand(trigger, mapped)
            }
        }

        // 2. Save contact by voice (e.g. "hey jarvis save contact Mom 9876543210")
        val saveContactRegex = Regex(
            "^(?:(?:hey|hi|ok|okay|yo|hello)\\s+)?(?:jarvis\\s+)?save\\s+contact(?:\\s+name)?\\s+([\\p{L}\\p{N} ._-]+?)\\s+(\\+?[\\d\\s\\-()]{5,})$",
            RegexOption.IGNORE_CASE
        )
        saveContactRegex.find(raw.replace(",", " "))?.let { match ->
            val name = match.groupValues[1].trim()
            val num = match.groupValues[2].trim()
            if (name.isNotEmpty() && num.isNotEmpty()) {
                return VoiceShortcutMatch.SaveContact(name, num)
            }
        }

        // 3. Built-in saved command #3 & #4: Answer / Decline / Who is calling
        val answerCallTriggers = setOf(
            "pick my call",
            "pick call",
            "pick up",
            "pick up the call",
            "answer my call",
            "answer call",
            "answer the call",
            "receive call",
            "receive the call",
            "call uthao",
            "phone uthao",
            "कॉल उठाओ",
            "फोन उठाओ"
        )
        if (strippedCommand in answerCallTriggers ||
            (isCallRinging && strippedCommand in setOf("yes", "yeah", "ok", "okay", "pick", "pick it up", "answer", "haan", "haa", "हाँ", "उठाओ", "हाँ उठाओ"))
        ) {
            return VoiceShortcutMatch.AnswerIncomingCall
        }

        val declineCallTriggers = setOf(
            "decline call",
            "decline the call",
            "reject call",
            "reject the call",
            "cut the call",
            "end the call",
            "call mat uthao",
            "mat uthao",
            "कॉल काटो",
            "मत उठाओ"
        )
        if (strippedCommand in declineCallTriggers ||
            (isCallRinging && strippedCommand in setOf("no", "nope", "decline", "reject", "ignore", "nahi", "नहीं"))
        ) {
            return VoiceShortcutMatch.DeclineIncomingCall
        }

        val whoCallingTriggers = setOf(
            "who is calling",
            "who is calling me",
            "whos calling",
            "who s calling",
            "tell me who is calling",
            "kaun call kar raha hai",
            "kiska call hai",
            "kiska phone hai",
            "कौन कॉल कर रहा है",
            "किसका कॉल है",
            "किसका फोन है"
        )
        if (strippedCommand in whoCallingTriggers) {
            return VoiceShortcutMatch.WhoIsCalling
        }

        // 4. Built-in saved command #1: "jarvis my screen"
        val screenTriggers = setOf(
            "my screen",
            "watch my screen",
            "see my screen",
            "send my screen",
            "watch screen",
            "see screen",
            "screen",
            "meri screen",
            "video dekho",
            "मेरी स्क्रीन"
        )
        if (strippedCommand in screenTriggers || strippedCommand.startsWith("my screen ")) {
            return VoiceShortcutMatch.WatchMyScreen
        }

        // 5. Messaging: confirm/cancel pending draft, read messages, "send this to <name>", or draft new SMS
        if (hasPendingMessageDraft) {
            val confirmPhrases = setOf(
                "yes", "yeah", "yep", "yup", "ok", "okay", "sure", "yes sir", "yes please",
                "yes of course", "please send", "go ahead", "do it", "send", "send it",
                "send this", "send him", "send her", "send now", "confirm", "confirm send",
                "yes send", "yes send it", "yes send this", "yes send him", "yes send her",
                "yes sir send it", "yes send it to him", "yes send it to her",
                "haan", "han", "haan ji", "haan sir", "bhejo", "bhej do", "kar do",
                "haan bhejo", "haan bhej do", "हाँ", "हाँ जी", "हाँ भेजो", "हाँ भेज दो",
                "भेजो", "भेज दो", "ठीक है"
            )
            val cancelPhrases = setOf(
                "no", "nope", "nah", "no sir", "no thanks", "cancel", "cancel it",
                "don't send", "dont send", "do not send", "nevermind", "never mind",
                "stop", "nahi", "na", "mat bhejo", "nahi bhejo", "chhodo",
                "नहीं", "मत भेजो", "नहीं भेजना", "छोड़ो", "रद्द करो"
            )
            if (strippedCommand in confirmPhrases ||
                Regex("^(?:yes|haan|हाँ)\\s+(?:sir\\s+)?(?:please\\s+)?(?:send|bhej).*").matches(strippedCommand)
            ) {
                return VoiceShortcutMatch.ConfirmPendingMessage
            }
            if (strippedCommand in cancelPhrases) {
                return VoiceShortcutMatch.CancelPendingMessage
            }
        }

        if (strippedCommand in setOf(
                "read messages", "read my messages",
                "message padho", "messages padho",
                "मैसेज पढ़ो"
            )
        ) {
            return VoiceShortcutMatch.ReadMessages
        }

        val sendThisToRegex = Regex(
            "^(?:send|share|forward)\\s+(?:this|it|that|this message|last reply|last answer)\\s+(?:to|with)\\s+([\\p{L}\\p{N}._-]+(?:\\s+[\\p{L}\\p{N}._-]+){0,2})$",
            RegexOption.IGNORE_CASE
        )
        sendThisToRegex.find(strippedCommand)?.let { match ->
            val recipient = match.groupValues[1].trim()
            if (recipient.isNotEmpty()) {
                return VoiceShortcutMatch.SendLastReplyTo(recipient)
            }
        }

        val hindiSendThisToRegex = Regex(
            "^(.+?)\\s+(?:ko|को)\\s+(?:ye|yeh|यह|ये)\\s+(?:message\\s+)?(?:bhejo|bhej do|भेजो|भेज दो)$",
            RegexOption.IGNORE_CASE
        )
        hindiSendThisToRegex.find(strippedCommand)?.let { match ->
            val recipient = match.groupValues[1].trim()
            if (recipient.isNotEmpty()) {
                return VoiceShortcutMatch.SendLastReplyTo(recipient)
            }
        }

        val sendMsgSayingRegex = Regex(
            "^(?:send\\s+(?:a\\s+)?(?:message|sms|text)|message|text)\\s+(?:to\\s+)?([\\p{L}\\p{N}._-]+(?:\\s+[\\p{L}\\p{N}._-]+){0,2})\\s+(?:saying|that|message|ki)\\s+(.+)$",
            RegexOption.IGNORE_CASE
        )
        sendMsgSayingRegex.find(strippedCommand)?.let { match ->
            val recipient = match.groupValues[1].trim()
            val body = match.groupValues[2].trim()
            if (recipient.isNotEmpty() && body.isNotEmpty()) {
                return VoiceShortcutMatch.SendMessage(recipient, body)
            }
        }

        val quickMsgRegex = Regex(
            "^(?:message|sms|text)\\s+(?:to\\s+)?([\\p{L}\\p{N}._-]+)\\s+(.+)$",
            RegexOption.IGNORE_CASE
        )
        quickMsgRegex.find(strippedCommand)?.let { match ->
            val recipient = match.groupValues[1].trim()
            val body = match.groupValues[2].trim()
            if (recipient.isNotEmpty() && body.isNotEmpty() && recipient !in setOf("read", "open", "padho")) {
                return VoiceShortcutMatch.SendMessage(recipient, body)
            }
        }

        val sendMsgOnlyRecipientRegex = Regex(
            "^(?:send\\s+(?:a\\s+)?(?:message|sms|text)\\s+to)\\s+([\\p{L}\\p{N}._-]+(?:\\s+[\\p{L}\\p{N}._-]+){0,2})$",
            RegexOption.IGNORE_CASE
        )
        sendMsgOnlyRecipientRegex.find(strippedCommand)?.let { match ->
            val recipient = match.groupValues[1].trim()
            if (recipient.isNotEmpty()) {
                return VoiceShortcutMatch.SendMessage(recipient, "")
            }
        }

        val hindiMsgRegex = Regex(
            "^(.+?)\\s+(?:ko|को)\\s+(?:message|sms|मैसेज)\\s+(?:bhejo|likho|करो|भेजो|लिखो)\\s*(.*)$",
            RegexOption.IGNORE_CASE
        )
        hindiMsgRegex.find(strippedCommand)?.let { match ->
            val recipient = match.groupValues[1].trim()
            val body = match.groupValues[2].trim()
            if (recipient.isNotEmpty()) {
                return VoiceShortcutMatch.SendMessage(recipient, body)
            }
        }

        // 6. Built-in saved command #2: "jarvis call <name>" (handles commas like "jarvis call ,name,")
        if (strippedCommand in setOf(
                "call", "phone", "dial", "call someone", "call contact", "make a call",
                "कॉल करो", "फोन करो", "कॉल लगाओ", "फोन लगाओ"
            )
        ) {
            return VoiceShortcutMatch.AskWhoToCall
        }

        val callEnglishRegex = Regex(
            "^(?:make\\s+a\\s+call\\s+(?:to\\s+)?|place\\s+a\\s+call\\s+(?:to\\s+)?|(?:call|phone|dial|ring)(?:\\s+to)?)\\s+(.+)$",
            RegexOption.IGNORE_CASE
        )
        callEnglishRegex.find(strippedCommand)?.let { match ->
            val targetName = match.groupValues[1]
                .replace(Regex("^(?:(?:my\\s+)?contact(?:\\s+name)?|named?)\\s+"), "")
                .trim()
            if (targetName in setOf("contact", "someone", "anyone", "a contact")) {
                return VoiceShortcutMatch.AskWhoToCall
            }
            if (targetName.isNotEmpty()) {
                return VoiceShortcutMatch.CallContact(targetName)
            }
        }

        val callHindiRegex = Regex(
            "^(.+?)\\s+(?:ko|को)\\s+(?:call|phone|कॉल|फोन)\\s*(?:karo|lagao|करो|लगाओ)?$",
            RegexOption.IGNORE_CASE
        )
        callHindiRegex.find(strippedCommand)?.let { match ->
            val targetName = match.groupValues[1].trim()
            if (targetName.isNotEmpty()) {
                return VoiceShortcutMatch.CallContact(targetName)
            }
        }

        // 7. User-saved custom voice commands
        val customList = loadCustomCommandsSync()
        val matchedCustom = customList.firstOrNull { cmd ->
            val trigNorm = cmd.triggerPhrase
                .lowercase()
                .replace(Regex("[^\\p{L}\\p{N}\\s]"), " ")
                .replace(Regex("\\s+"), " ")
                .trim()
            normalized == trigNorm || normalized.startsWith("$trigNorm ") ||
                strippedCommand == trigNorm || strippedCommand.startsWith("$trigNorm ")
        }
        if (matchedCustom != null) {
            return VoiceShortcutMatch.CustomCommand(
                triggerPhrase = matchedCustom.triggerPhrase,
                mappedInstruction = matchedCustom.mappedInstruction
            )
        }

        return null
    }

    private fun matchFeatureOrNavCommand(strippedCommand: String): VoiceShortcutMatch? {
        val cmd = strippedCommand.trim()
        if (cmd.isEmpty()) return null

        val isStartVerb = Regex("^(?:please\\s+)?(?:start|turn on|enable|activate|launch|open|on|chalu karo|shuru karo|on karo)\\b").containsMatchIn(cmd) ||
            Regex("\\b(?:chalu karo|shuru karo|on karo|start karo)$").containsMatchIn(cmd)
        val isStopVerb = Regex("^(?:please\\s+)?(?:stop|turn off|disable|deactivate|pause|close|exit|end|off|band karo)\\b").containsMatchIn(cmd) ||
            Regex("\\b(?:band karo|off karo|rok do)$").containsMatchIn(cmd)

        // All features at once
        if (cmd in setOf(
                "start all features", "turn on all features", "enable all features", "all features on",
                "activate all features", "start everything", "sab chalu karo", "sab start karo",
                "सारे फीचर चालू करो", "सब चालू करो"
            )
        ) {
            return VoiceShortcutMatch.FeatureToggle(JarvisFeatureKind.ALL_FEATURES, true)
        }
        if (cmd in setOf(
                "stop all features", "turn off all features", "disable all features",
                "all features off", "sab band karo", "सारे फीचर बंद करो", "सब बंद करो"
            )
        ) {
            return VoiceShortcutMatch.FeatureToggle(JarvisFeatureKind.ALL_FEATURES, false)
        }

        // Funny suggestions
        if (cmd in setOf(
                "funny suggestions", "give me funny suggestions", "give funny suggestions",
                "something funny", "funny ideas", "suggest something funny", "make me laugh",
                "entertain me", "bore ho raha hoon", "bore ho raha hu", "hasao",
                "कुछ मज़ेदार बताओ", "मज़ेदार सुझाव दो", "कोई मज़ेदार बात बताओ"
            ) || (cmd.contains("funny") && cmd.contains("suggest"))
        ) {
            return VoiceShortcutMatch.FunnySuggestionsRequest
        }

        // ChatGPT-style continuous Voice Answer Mode
        val voiceModeTokens = listOf(
            "voice mode", "chatgpt", "chat gpt", "voice answer", "voice chat",
            "live voice", "continuous voice", "talk with me", "conversation mode",
            "वॉइस मोड", "चैटजीपीटी"
        )
        if (voiceModeTokens.any { it in cmd }) {
            val wantOff = isStopVerb || cmd.contains("off") || cmd.contains("exit") || cmd.contains("stop")
            return VoiceShortcutMatch.FeatureToggle(JarvisFeatureKind.VOICE_ANSWER_MODE, !wantOff)
        }

        // Mute / Unmute
        if (cmd in setOf(
                "mute", "mute voice", "mute jarvis", "silent mode", "be quiet", "mute audio",
                "आवाज बंद करो", "म्यूट करो"
            )
        ) {
            return VoiceShortcutMatch.FeatureToggle(JarvisFeatureKind.VOICE_MUTE, true)
        }
        if (cmd in setOf(
                "unmute", "unmute voice", "unmute jarvis", "voice on", "speak again", "turn on voice",
                "आवाज चालू करो", "अनम्यूट करो"
            )
        ) {
            return VoiceShortcutMatch.FeatureToggle(JarvisFeatureKind.VOICE_MUTE, false)
        }

        // Screen-off voice
        if (cmd.contains("screen off") || cmd.contains("off screen")) {
            val wantOff = isStopVerb || cmd.endsWith(" off")
            return VoiceShortcutMatch.FeatureToggle(JarvisFeatureKind.SCREEN_OFF_VOICE, !wantOff)
        }

        // Wake word
        if (cmd.contains("wake word") || cmd.contains("wakeword")) {
            val wantOff = isStopVerb || cmd.endsWith(" off")
            return VoiceShortcutMatch.FeatureToggle(JarvisFeatureKind.WAKE_WORD, !wantOff)
        }

        // Incoming call announcer
        if (cmd.contains("caller id") || cmd.contains("call announcer") || cmd.contains("announce call")) {
            val wantOff = isStopVerb || cmd.endsWith(" off")
            return VoiceShortcutMatch.FeatureToggle(JarvisFeatureKind.CALL_ANNOUNCER, !wantOff)
        }

        // Floating orb / background service
        if (cmd.contains("floating orb") || cmd == "orb on" || cmd == "orb off" ||
            cmd.contains("side gesture") || cmd.contains("background mode") ||
            cmd.contains("background service") || cmd.contains("gesture mode") ||
            ((isStartVerb || isStopVerb) && (cmd.contains("orb") || cmd.contains("background") || cmd.contains("gesture")))
        ) {
            val wantOff = isStopVerb || cmd.endsWith(" off")
            return VoiceShortcutMatch.FeatureToggle(JarvisFeatureKind.FLOATING_ORB_BG, !wantOff)
        }

        // Hub navigation & Studio starters (only when not carrying a specific build/hologram prompt)
        when {
            cmd in setOf("start hologram", "open hologram", "hologram studio", "start 3d hologram", "3d hologram", "open 3d holo", "होलोग्राम चालू करो") ->
                return VoiceShortcutMatch.OpenHubFeature(JarvisFeatureNav.HOLOGRAM_STUDIO)
            cmd in setOf("start forge", "open forge", "forge studio", "game forge", "app forge", "build game", "create app", "फोर्ज खोलो") ->
                return VoiceShortcutMatch.OpenHubFeature(JarvisFeatureNav.FORGE_STUDIO)
            cmd in setOf("open screen vision", "screen vision", "vision tab", "start screen vision") ->
                return VoiceShortcutMatch.OpenHubFeature(JarvisFeatureNav.SCREEN_VISION)
            cmd in setOf("open memory", "memory vault", "show memory", "show memories", "my memory") ->
                return VoiceShortcutMatch.OpenHubFeature(JarvisFeatureNav.MEMORY_VAULT)
            cmd in setOf("open control", "control hub", "open permissions", "jarvis settings") ->
                return VoiceShortcutMatch.OpenHubFeature(JarvisFeatureNav.CONTROL_HUB)
            cmd in setOf("send message", "open messaging", "open message", "compose message", "write message", "start messaging", "मैसेज भेजो") ->
                return VoiceShortcutMatch.OpenHubFeature(JarvisFeatureNav.MESSAGING)
            cmd in setOf("open chat", "main screen", "jarvis home", "core hub") ->
                return VoiceShortcutMatch.OpenHubFeature(JarvisFeatureNav.CORE_CHAT)
        }

        return null
    }
}
