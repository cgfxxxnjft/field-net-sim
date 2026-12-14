package com.fieldnetsim.app.overlay

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.Context
import android.graphics.Path
import android.provider.Settings
import android.view.accessibility.AccessibilityEvent
import java.util.concurrent.atomic.AtomicReference

/**
 * Optional zero-root Click-Through Combo helper.
 * When enabled by the user, dispatches a fast synthetic tap at (x, y) right behind
 * the FieldNet Sim floating button so a single tap activates BOTH the underlying
 * app button (e.g. Submit / Upload / Go Live) AND the network test.
 */
class FieldNetAccessibilityService : AccessibilityService() {

    override fun onServiceConnected() {
        super.onServiceConnected()
        instanceRef.set(this)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // Intentionally unused: this service does not inspect or read screen content.
    }

    override fun onInterrupt() {
        // Nothing to interrupt.
    }

    override fun onUnbind(intent: android.content.Intent?): Boolean {
        instanceRef.compareAndSet(this, null)
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        instanceRef.compareAndSet(this, null)
        super.onDestroy()
    }

    fun dispatchQuickTap(
        x: Float,
        y: Float,
        durationMs: Long = 8L,
        onComplete: (Boolean) -> Unit
    ): Boolean {
        val safeX = x.coerceAtLeast(1f)
        val safeY = y.coerceAtLeast(1f)
        val path = Path().apply { moveTo(safeX, safeY) }
        val stroke = GestureDescription.StrokeDescription(path, 0L, durationMs.coerceIn(1L, 50L))
        val gesture = GestureDescription.Builder().addStroke(stroke).build()

        return dispatchGesture(
            gesture,
            object : GestureResultCallback() {
                override fun onCompleted(gestureDescription: GestureDescription?) {
                    onComplete(true)
                }

                override fun onCancelled(gestureDescription: GestureDescription?) {
                    onComplete(false)
                }
            },
            null
        )
    }

    companion object {
        private val instanceRef = AtomicReference<FieldNetAccessibilityService?>(null)

        fun getInstance(): FieldNetAccessibilityService? = instanceRef.get()

        fun isEnabled(context: Context): Boolean {
            if (instanceRef.get() != null) return true
            val enabled = Settings.Secure.getString(
                context.contentResolver,
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
            ) ?: return false
            val fullName = "${context.packageName}/${FieldNetAccessibilityService::class.java.name}"
            val shortName = "${context.packageName}/.overlay.FieldNetAccessibilityService"
            return enabled.contains(fullName) || enabled.contains(shortName)
        }
    }
}
