package com.zirakusa.gatewayhub.assistant

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.accessibility.AccessibilityEvent

/**
 * «Apaga la pantalla» and «captura de pantalla»: Android only lets an accessibility service do them (Android 9+). This
 * one reads nothing on screen and listens to no events; it only performs those two global actions, and only when Lucía
 * asks after the person's own order. The person turns it on in Ajustes › Accesibilidad › Arka.
 */
class SystemActions : AccessibilityService() {
    override fun onServiceConnected() { running = this }
    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit
    override fun onInterrupt() = Unit
    override fun onUnbind(intent: Intent?): Boolean { if (running === this) running = null; return super.onUnbind(intent) }
    override fun onDestroy() { if (running === this) running = null; super.onDestroy() }

    companion object {
        @Volatile private var running: SystemActions? = null
        private val main = Handler(Looper.getMainLooper())

        /** Lucía's answer shows first; the screenshot waits for her screen to go behind. */
        const val LOCK_DELAY_MS = 700L
        const val SHOT_DELAY_MS = 900L

        /** False when Android is too old; throws [Hands.NeedAccessibility] while the service is off. */
        fun lock(): Boolean = perform(if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) AccessibilityService.GLOBAL_ACTION_LOCK_SCREEN else 0, LOCK_DELAY_MS)
        fun screenshot(): Boolean = perform(if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) AccessibilityService.GLOBAL_ACTION_TAKE_SCREENSHOT else 0, SHOT_DELAY_MS)

        private fun perform(action: Int, delay: Long): Boolean {
            if (action == 0) return false
            if (running == null) throw Hands.NeedAccessibility()
            main.postDelayed({ running?.performGlobalAction(action) }, delay)
            return true
        }

        /** Android's accessibility list, where the person turns Arka on. */
        fun openSettings(context: Context) = runCatching {
            context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }.isSuccess
    }
}
