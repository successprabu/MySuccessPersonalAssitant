package com.mysuccessai.voice

import android.accessibilityservice.AccessibilityService
import android.app.KeyguardManager
import android.content.Intent
import android.os.PowerManager
import android.view.accessibility.AccessibilityEvent

class VoiceNavigation : AccessibilityService() {
    companion object {
        var active: VoiceNavigation? = null
            private set
    }
    override fun onServiceConnected() { active = this }
    override fun onDestroy() {
        if (active === this) active = null
        super.onDestroy()
    }
    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}
    override fun onInterrupt() {}

    fun global(op:Op):Boolean {
        if (WakeService.current==null || getSystemService(KeyguardManager::class.java).isDeviceLocked ||
            !getSystemService(PowerManager::class.java).isInteractive) return false
        return when(op) {
            Op.HOME -> performGlobalAction(GLOBAL_ACTION_HOME)
            Op.BACK -> performGlobalAction(GLOBAL_ACTION_BACK)
            Op.RECENTS -> performGlobalAction(GLOBAL_ACTION_RECENTS)
            else -> false
        }
    }
    fun navigate(home: Boolean): Boolean {
        if (WakeService.current == null || getSystemService(KeyguardManager::class.java).isDeviceLocked ||
            !getSystemService(PowerManager::class.java).isInteractive) return false
        return runCatching {
            if (home) performGlobalAction(GLOBAL_ACTION_HOME)
            else {
                startActivity(Intent(this, MainActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP))
                true
            }
        }.getOrDefault(false)
    }
}
