package com.example.nabdcoder.secrets

import android.content.Context

/** Process-wide guard used at the encrypted-secret boundary, not only by the UI. */
object BiometricSessionLock {
    @Volatile
    private var enabled = false

    @Volatile
    private var unlocked = true

    fun update(isEnabled: Boolean, isUnlocked: Boolean) {
        enabled = isEnabled
        unlocked = isUnlocked || !isEnabled
    }

    fun requireAccess() {
        if (enabled && !unlocked) throw SecretAccessLockedException()
    }
}

class SecretAccessLockedException : IllegalStateException("يلزم فتح قفل الأسرار بالبصمة أولاً.")

object BiometricLockPreferences {
    private const val PREFERENCES_NAME = "nabd_security_settings_v1"
    private const val KEY_BIOMETRIC_LOCK_ENABLED = "biometric_lock_enabled"

    fun isEnabled(context: Context): Boolean = context.applicationContext
        .getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)
        .getBoolean(KEY_BIOMETRIC_LOCK_ENABLED, false)

    fun setEnabled(context: Context, enabled: Boolean) {
        check(
            context.applicationContext
                .getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)
                .edit()
                .putBoolean(KEY_BIOMETRIC_LOCK_ENABLED, enabled)
                .commit(),
        )
    }
}
