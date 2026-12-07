package com.example.data.device

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.ContactsContract
import android.provider.Settings
import android.telecom.TelecomManager
import android.text.TextUtils
import android.util.Log
import androidx.core.content.ContextCompat
import com.example.data.model.DeviceContact
import com.example.data.model.PermissionStatusState
import com.example.service.JarvisAccessibilityService
import com.example.service.JarvisRuntimeBus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private const val TAG = "DeviceControl"

enum class CallControlResult {
    SUCCESS,
    PERMISSION_REQUIRED,
    UNSUPPORTED_ANDROID_VERSION,
    FAILED
}

class DeviceControlManager(private val context: Context) {

    fun checkPermissions(): PermissionStatusState {
        val mic = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        val contacts = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.READ_CONTACTS
        ) == PackageManager.PERMISSION_GRANTED
        val callPhone = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.CALL_PHONE
        ) == PackageManager.PERMISSION_GRANTED
        val phoneState = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.READ_PHONE_STATE
        ) == PackageManager.PERMISSION_GRANTED
        val callLog = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.READ_CALL_LOG
        ) == PackageManager.PERMISSION_GRANTED
        val answerCalls = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.ANSWER_PHONE_CALLS
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
        val notifications = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
        val overlay = Settings.canDrawOverlays(context)
        val accessibility = isAccessibilityServiceEnabled()
        val projection = JarvisRuntimeBus.isMediaProjectionActive.value

        return PermissionStatusState(
            micGranted = mic,
            contactsGranted = contacts,
            callPhoneGranted = callPhone,
            phoneStateGranted = phoneState,
            callLogGranted = callLog,
            answerCallsGranted = answerCalls,
            notificationsGranted = notifications,
            overlayGranted = overlay,
            accessibilityEnabled = accessibility,
            screenCaptureReady = projection || accessibility
        )
    }

    private fun isAccessibilityServiceEnabled(): Boolean {
        if (JarvisRuntimeBus.isAccessibilityConnected.value) return true
        val expectedComponent = "${context.packageName}/${JarvisAccessibilityService::class.java.name}"
        val enabledServices = Settings.Secure.getString(
            context.contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
        ) ?: return false
        val splitter = TextUtils.SimpleStringSplitter(':')
        splitter.setString(enabledServices)
        while (splitter.hasNext()) {
            if (splitter.next().equals(expectedComponent, ignoreCase = true)) {
                return true
            }
        }
        return false
    }

    suspend fun loadContacts(limit: Int = 150): List<DeviceContact> = withContext(Dispatchers.IO) {
        if (ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.READ_CONTACTS
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            return@withContext emptyList()
        }

        val contacts = mutableListOf<DeviceContact>()
        val seenKeys = mutableSetOf<String>()
        val projection = arrayOf(
            ContactsContract.CommonDataKinds.Phone._ID,
            ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
            ContactsContract.CommonDataKinds.Phone.NUMBER,
            ContactsContract.CommonDataKinds.Phone.TYPE
        )
        try {
            context.contentResolver.query(
                ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                projection,
                null,
                null,
                "${ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME} ASC"
            )?.use { cursor ->
                val idIdx = cursor.getColumnIndexOrThrow(ContactsContract.CommonDataKinds.Phone._ID)
                val nameIdx = cursor.getColumnIndexOrThrow(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME)
                val numIdx = cursor.getColumnIndexOrThrow(ContactsContract.CommonDataKinds.Phone.NUMBER)
                val typeIdx = cursor.getColumnIndexOrThrow(ContactsContract.CommonDataKinds.Phone.TYPE)

                while (cursor.moveToNext() && contacts.size < limit) {
                    val name = cursor.getString(nameIdx)?.trim().orEmpty()
                    val num = cursor.getString(numIdx)?.trim().orEmpty()
                    if (name.isEmpty() || num.isEmpty()) continue
                    val dedupKey = "${name.lowercase()}_${num.filter { it.isDigit() }}"
                    if (!seenKeys.add(dedupKey)) continue

                    val label = ContactsContract.CommonDataKinds.Phone.getTypeLabel(
                        context.resources,
                        cursor.getInt(typeIdx),
                        ""
                    ).toString().ifBlank { "Mobile" }

                    contacts.add(
                        DeviceContact(
                            id = cursor.getString(idIdx),
                            name = name,
                            phoneNumber = num,
                            label = label
                        )
                    )
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed reading device contacts", e)
        }
        contacts
    }

    fun findMatchingContacts(query: String, contacts: List<DeviceContact>): List<DeviceContact> {
        val clean = query
            .replace(Regex("[^\\p{L}\\p{N}\\s]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
            .lowercase()
        if (clean.isEmpty()) return emptyList()
        val exact = contacts.filter {
            it.name.replace(Regex("[^\\p{L}\\p{N}\\s]"), " ").replace(Regex("\\s+"), " ").trim()
                .equals(clean, ignoreCase = true)
        }
        if (exact.isNotEmpty()) return exact
        val prefix = contacts.filter { it.name.lowercase().startsWith(clean) }
        if (prefix.isNotEmpty()) return prefix
        val queryTokens = clean.split(" ").filter { it.length >= 2 }
        val tokenMatches = if (queryTokens.isNotEmpty()) {
            contacts.filter { contact ->
                val cLower = contact.name.lowercase()
                queryTokens.all { tok -> cLower.contains(tok) }
            }
        } else emptyList()
        if (tokenMatches.isNotEmpty()) return tokenMatches
        return contacts.filter {
            it.name.lowercase().contains(clean) || clean.contains(it.name.lowercase())
        }
    }

    fun extractSpokenContactQuery(spokenText: String): String {
        return spokenText
            .lowercase()
            .replace(Regex("[^\\p{L}\\p{N}\\s]"), " ")
            .replace(
                Regex("^(?:(?:hey|hi|ok|okay|yo|hello|hey there|listen|हे|अरे|सुनो)\\s+)?(?:jarvis|जार्विस)\\s+"),
                ""
            )
            .replace(Regex("\\s+"), " ")
            .trim()
    }

    fun findDirectContactNameMatch(
        spokenText: String,
        contacts: List<DeviceContact>
    ): List<DeviceContact> {
        if (contacts.isEmpty()) return emptyList()
        val candidate = extractSpokenContactQuery(spokenText)
        if (candidate.length < 2 || candidate.split(" ").size > 4) return emptyList()

        val reservedWords = setOf(
            "hi", "hello", "hey", "yo", "yes", "yeah", "no", "nope", "ok", "okay", "thanks", "thank you",
            "stop", "cancel", "exit", "back", "home", "settings", "notifications", "recents",
            "youtube", "instagram", "whatsapp", "chrome", "camera", "gmail", "maps", "spotify",
            "news", "weather", "time", "date", "joke", "funny", "roast", "story", "code", "hologram",
            "hindi", "english", "auto", "screen", "namaste", "kaise ho", "kya haal", "kya haal hai"
        )
        if (candidate in reservedWords) return emptyList()
        val commandPrefixes = listOf(
            "what ", "who ", "when ", "where ", "why ", "how ", "which ", "explain ", "tell me",
            "open ", "launch ", "start ", "build ", "create ", "make ", "send ", "message ", "read ",
            "remember ", "save ", "talk ", "speak ", "switch ", "show ", "search ", "find ", "kya ", "kaise "
        )
        if (commandPrefixes.any { candidate.startsWith(it) }) return emptyList()

        val exactFull = contacts.filter { contact ->
            contact.name.lowercase()
                .replace(Regex("[^\\p{L}\\p{N}\\s]"), " ")
                .replace(Regex("\\s+"), " ")
                .trim() == candidate
        }
        if (exactFull.isNotEmpty()) return exactFull

        if (candidate.length >= 3 && !candidate.contains(" ")) {
            val tokenMatches = contacts.filter { contact ->
                val tokens = contact.name.lowercase()
                    .replace(Regex("[^\\p{L}\\p{N}\\s]"), " ")
                    .split(Regex("\\s+"))
                    .filter { it.length >= 3 }
                candidate in tokens
            }
            if (tokenMatches.isNotEmpty()) return tokenMatches
        }

        return emptyList()
    }

    fun resolveCallerName(
        phoneNumber: String?,
        voiceSavedContacts: List<DeviceContact>
    ): String? {
        val raw = phoneNumber?.trim().orEmpty()
        if (raw.isEmpty()) return null
        val targetDigits = raw.filter { it.isDigit() }
        val targetSuffix = if (targetDigits.length > 10) targetDigits.takeLast(10) else targetDigits

        if (targetSuffix.length >= 4) {
            voiceSavedContacts.firstOrNull { saved ->
                val savedDigits = saved.phoneNumber.filter { it.isDigit() }
                val savedSuffix = if (savedDigits.length > 10) savedDigits.takeLast(10) else savedDigits
                savedSuffix.isNotEmpty() && (savedSuffix == targetSuffix || savedDigits == targetDigits)
            }?.let { return it.name }
        }

        if (ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.READ_CONTACTS
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            return null
        }

        return try {
            val lookupUri = Uri.withAppendedPath(
                ContactsContract.PhoneLookup.CONTENT_FILTER_URI,
                Uri.encode(raw)
            )
            context.contentResolver.query(
                lookupUri,
                arrayOf(ContactsContract.PhoneLookup.DISPLAY_NAME),
                null,
                null,
                null
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    cursor.getString(0)?.trim()?.takeIf { it.isNotEmpty() }
                } else null
            }
        } catch (e: Exception) {
            Log.w(TAG, "PhoneLookup failed for incoming number", e)
            null
        }
    }

    @SuppressLint("MissingPermission")
    fun answerIncomingCall(): CallControlResult {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
            return CallControlResult.UNSUPPORTED_ANDROID_VERSION
        }
        val hasPerm = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ANSWER_PHONE_CALLS
        ) == PackageManager.PERMISSION_GRANTED
        if (!hasPerm) return CallControlResult.PERMISSION_REQUIRED

        return try {
            val telecom = context.getSystemService(TelecomManager::class.java)
                ?: return CallControlResult.FAILED
            @Suppress("DEPRECATION")
            telecom.acceptRingingCall()
            CallControlResult.SUCCESS
        } catch (e: Exception) {
            Log.e(TAG, "Failed answering incoming call", e)
            CallControlResult.FAILED
        }
    }

    @SuppressLint("MissingPermission")
    fun declineIncomingCall(): CallControlResult {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) {
            return CallControlResult.UNSUPPORTED_ANDROID_VERSION
        }
        val hasPerm = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ANSWER_PHONE_CALLS
        ) == PackageManager.PERMISSION_GRANTED
        if (!hasPerm) return CallControlResult.PERMISSION_REQUIRED

        return try {
            val telecom = context.getSystemService(TelecomManager::class.java)
                ?: return CallControlResult.FAILED
            @Suppress("DEPRECATION")
            if (telecom.endCall()) CallControlResult.SUCCESS else CallControlResult.FAILED
        } catch (e: Exception) {
            Log.e(TAG, "Failed declining incoming call", e)
            CallControlResult.FAILED
        }
    }

    fun placePhoneCall(phoneNumber: String): Boolean {
        val cleanNumber = phoneNumber.trim()
        if (cleanNumber.isEmpty()) return false
        val hasCallPerm = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.CALL_PHONE
        ) == PackageManager.PERMISSION_GRANTED

        val action = if (hasCallPerm) Intent.ACTION_CALL else Intent.ACTION_DIAL
        return try {
            val intent = Intent(action, Uri.parse("tel:${Uri.encode(cleanNumber)}")).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK
            }
            context.startActivity(intent)
            true
        } catch (e: Exception) {
            Log.e(TAG, "Unable to initiate call", e)
            false
        }
    }

    fun openSmsComposer(phoneNumber: String, messageBody: String): Boolean {
        val cleanNumber = phoneNumber.trim()
        val uri = if (cleanNumber.isNotEmpty()) {
            Uri.parse("smsto:${Uri.encode(cleanNumber)}")
        } else {
            Uri.parse("smsto:")
        }
        return try {
            val intent = Intent(Intent.ACTION_SENDTO, uri).apply {
                putExtra("sms_body", messageBody.trim())
                flags = Intent.FLAG_ACTIVITY_NEW_TASK
            }
            context.startActivity(intent)
            true
        } catch (e: Exception) {
            Log.e(TAG, "Unable to open SMS composer", e)
            false
        }
    }

    fun launchAppByName(appName: String): Boolean {
        val target = appName.trim().lowercase()
        val knownPackages = mapOf(
            "youtube" to "com.google.android.youtube",
            "instagram" to "com.instagram.android",
            "whatsapp" to "com.whatsapp",
            "chrome" to "com.android.chrome"
        )

        if (target == "settings" || target == "device settings") {
            return try {
                context.startActivity(
                    Intent(Settings.ACTION_SETTINGS).apply { flags = Intent.FLAG_ACTIVITY_NEW_TASK }
                )
                true
            } catch (_: Exception) {
                false
            }
        }

        val knownPkg = knownPackages.entries.firstOrNull { target.contains(it.key) }?.value
        if (knownPkg != null) {
            val launch = context.packageManager.getLaunchIntentForPackage(knownPkg)
            if (launch != null) {
                launch.flags = Intent.FLAG_ACTIVITY_NEW_TASK
                context.startActivity(launch)
                return true
            }
        }

        val launcherIntent = Intent(Intent.ACTION_MAIN).apply {
            addCategory(Intent.CATEGORY_LAUNCHER)
        }
        val apps = context.packageManager.queryIntentActivities(launcherIntent, 0)
        val matched = apps.firstOrNull { resolveInfo ->
            val label = resolveInfo.loadLabel(context.packageManager).toString().lowercase()
            label == target || label.contains(target) || target.contains(label)
        }
        if (matched != null) {
            val launch = context.packageManager.getLaunchIntentForPackage(matched.activityInfo.packageName)
            if (launch != null) {
                launch.flags = Intent.FLAG_ACTIVITY_NEW_TASK
                context.startActivity(launch)
                return true
            }
        }
        return false
    }

    fun executeDeviceCommand(command: String): Boolean {
        val upper = command.trim().uppercase()
        if (upper == "SETTINGS") {
            return launchAppByName("settings")
        }
        val acc = JarvisAccessibilityService.getInstance() ?: return false
        return acc.performDeviceNavigation(upper)
    }

    fun openOverlayPermissionSettings() {
        val intent = Intent(
            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
            Uri.parse("package:${context.packageName}")
        ).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK
        }
        context.startActivity(intent)
    }

    fun openAccessibilitySettings() {
        val intent = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK
        }
        context.startActivity(intent)
    }
}
