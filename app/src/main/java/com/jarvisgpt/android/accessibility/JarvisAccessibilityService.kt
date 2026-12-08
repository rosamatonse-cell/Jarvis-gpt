package com.jarvisgpt.android.accessibility

import android.accessibilityservice.AccessibilityService
import android.view.accessibility.AccessibilityEvent

/**
 * User-enabled accessibility bridge. Actions will be exposed through a narrow,
 * confirmation-aware command interface; no arbitrary hidden control.
 */
class JarvisAccessibilityService : AccessibilityService() {
    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // Screen inspection will be implemented only for user-requested tasks.
    }

    override fun onInterrupt() {
        // Stop any pending interaction when Android interrupts the service.
    }
}
