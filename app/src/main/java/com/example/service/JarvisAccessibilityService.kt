package com.example.service

import android.accessibilityservice.AccessibilityService
import android.graphics.Bitmap
import android.os.Build
import android.util.Log
import android.view.Display
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import java.lang.ref.WeakReference

private const val TAG = "JarvisAccessibility"

class JarvisAccessibilityService : AccessibilityService() {

    override fun onServiceConnected() {
        super.onServiceConnected()
        instanceRef = WeakReference(this)
        JarvisRuntimeBus.setAccessibilityConnected(true)
        Log.d(TAG, "JarvisAccessibilityService connected.")
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val rootNode = try {
            rootInActiveWindow
        } catch (_: Exception) {
            null
        } ?: return

        val pkg = rootNode.packageName?.toString().orEmpty()
        if (pkg.isBlank() || pkg == packageName) {
            return
        }

        val appLabel = resolveFriendlyAppLabel(pkg)
        val lines = mutableListOf<String>()
        collectVisibleTexts(rootNode, lines, maxLines = 28)
        JarvisRuntimeBus.updateForegroundAppContext(
            packageName = pkg,
            appLabel = appLabel,
            visibleTexts = lines.distinct()
        )
    }

    override fun onInterrupt() {
        Log.w(TAG, "JarvisAccessibilityService interrupted.")
    }

    override fun onDestroy() {
        super.onDestroy()
        instanceRef = null
        JarvisRuntimeBus.setAccessibilityConnected(false)
    }

    fun performDeviceNavigation(command: String): Boolean {
        val action = when (command.uppercase()) {
            "BACK" -> GLOBAL_ACTION_BACK
            "HOME" -> GLOBAL_ACTION_HOME
            "RECENTS" -> GLOBAL_ACTION_RECENTS
            "NOTIFICATIONS" -> GLOBAL_ACTION_NOTIFICATIONS
            "QUICK_SETTINGS" -> GLOBAL_ACTION_QUICK_SETTINGS
            else -> return false
        }
        return performGlobalAction(action)
    }

    fun captureScreenIfSupported(onResult: (Bitmap?) -> Unit) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            onResult(null)
            return
        }
        try {
            takeScreenshot(
                Display.DEFAULT_DISPLAY,
                mainExecutor,
                object : TakeScreenshotCallback {
                    override fun onSuccess(screenshot: ScreenshotResult) {
                        try {
                            val hardwareBitmap = Bitmap.wrapHardwareBuffer(
                                screenshot.hardwareBuffer,
                                screenshot.colorSpace
                            )
                            val softwareCopy = hardwareBitmap?.copy(Bitmap.Config.ARGB_8888, false)
                            hardwareBitmap?.recycle()
                            screenshot.hardwareBuffer.close()
                            onResult(softwareCopy)
                        } catch (e: Exception) {
                            Log.e(TAG, "Failed wrapping accessibility screenshot", e)
                            onResult(null)
                        }
                    }

                    override fun onFailure(errorCode: Int) {
                        Log.w(TAG, "Accessibility takeScreenshot failed with code $errorCode")
                        onResult(null)
                    }
                }
            )
        } catch (e: Exception) {
            Log.e(TAG, "takeScreenshot exception", e)
            onResult(null)
        }
    }

    private fun collectVisibleTexts(
        node: AccessibilityNodeInfo?,
        out: MutableList<String>,
        maxLines: Int
    ) {
        if (node == null || out.size >= maxLines) return
        if (node.isPassword) return

        val text = node.text?.toString()?.trim()
        val desc = node.contentDescription?.toString()?.trim()
        if (!text.isNullOrEmpty() && text.length > 1) {
            out.add(text.take(160))
        } else if (!desc.isNullOrEmpty() && desc.length > 1) {
            out.add(desc.take(160))
        }

        for (i in 0 until node.childCount) {
            if (out.size >= maxLines) break
            collectVisibleTexts(node.getChild(i), out, maxLines)
        }
    }

    private fun resolveFriendlyAppLabel(pkg: String): String {
        return when {
            pkg.contains("youtube", ignoreCase = true) -> "YouTube"
            pkg.contains("instagram", ignoreCase = true) -> "Instagram"
            pkg.contains("whatsapp", ignoreCase = true) -> "WhatsApp"
            pkg.contains("chrome", ignoreCase = true) -> "Chrome"
            else -> try {
                val appInfo = packageManager.getApplicationInfo(pkg, 0)
                packageManager.getApplicationLabel(appInfo).toString()
            } catch (_: Exception) {
                pkg.substringAfterLast('.')
            }
        }
    }

    companion object {
        @Volatile
        private var instanceRef: WeakReference<JarvisAccessibilityService>? = null

        fun getInstance(): JarvisAccessibilityService? = instanceRef?.get()
    }
}
