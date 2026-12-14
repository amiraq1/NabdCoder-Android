package com.example.nabdcoder

import android.hardware.biometrics.BiometricManager
import android.hardware.biometrics.BiometricPrompt
import android.os.Bundle
import android.os.CancellationSignal
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.example.nabdcoder.log.OperationHistory
import com.example.nabdcoder.log.SharedPreferencesOperationHistoryStorage
import com.example.nabdcoder.navigation.NabdCoderApp
import com.example.nabdcoder.providers.ProviderManager
import com.example.nabdcoder.secrets.BiometricLockPreferences
import com.example.nabdcoder.secrets.BiometricSessionLock

class MainActivity : ComponentActivity() {
    private var secretAccessUnlocked by mutableStateOf(true)
    private var biometricMessage by mutableStateOf<String?>(null)
    private var promptInProgress = false
    private var promptAttemptedThisForeground = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        secretAccessUnlocked = !BiometricLockPreferences.isEnabled(this)
        BiometricSessionLock.update(
            isEnabled = !secretAccessUnlocked,
            isUnlocked = secretAccessUnlocked,
        )
        enableEdgeToEdge()
        setContent {
            NabdCoderApp(
                isSecretUnlocked = secretAccessUnlocked,
                secretLockMessage = biometricMessage,
                onUnlockRequested = ::requestUnlock,
                onEnableBiometric = ::enableBiometricLock,
                onDisableBiometric = ::disableBiometricLock,
                onDeleteAllData = ::deleteAllUserData,
            )
        }
    }

    override fun onPostResume() {
        super.onPostResume()
        if (!secretAccessUnlocked && BiometricLockPreferences.isEnabled(this) && !promptAttemptedThisForeground) {
            requestUnlock()
        }
    }

    override fun onStop() {
        if (BiometricLockPreferences.isEnabled(this)) {
            secretAccessUnlocked = false
            promptAttemptedThisForeground = false
            biometricMessage = null
            BiometricSessionLock.update(isEnabled = true, isUnlocked = false)
        }
        super.onStop()
    }

    private fun requestUnlock() {
        if (secretAccessUnlocked || promptInProgress) return
        promptAttemptedThisForeground = true
        authenticate(
            onSuccess = {
                secretAccessUnlocked = true
                biometricMessage = null
                BiometricSessionLock.update(isEnabled = BiometricLockPreferences.isEnabled(this), isUnlocked = true)
            },
            onFailure = { biometricMessage = it },
        )
    }

    private fun enableBiometricLock(onResult: (String?) -> Unit) {
        if (promptInProgress) return
        authenticate(
            onSuccess = {
                try {
                    BiometricLockPreferences.setEnabled(this, true)
                    secretAccessUnlocked = true
                    biometricMessage = null
                    BiometricSessionLock.update(isEnabled = true, isUnlocked = true)
                    onResult(null)
                } catch (_: Exception) {
                    onResult(getString(R.string.biometric_save_error))
                }
            },
            onFailure = onResult,
        )
    }

    private fun disableBiometricLock(onResult: (String?) -> Unit) {
        try {
            BiometricLockPreferences.setEnabled(this, false)
            secretAccessUnlocked = true
            biometricMessage = null
            BiometricSessionLock.update(isEnabled = false, isUnlocked = true)
            onResult(null)
        } catch (_: Exception) {
            onResult(getString(R.string.biometric_save_error))
        }
    }

    private fun authenticate(onSuccess: () -> Unit, onFailure: (String) -> Unit) {
        val authenticators = BiometricManager.Authenticators.BIOMETRIC_STRONG or
            BiometricManager.Authenticators.DEVICE_CREDENTIAL
        val manager = getSystemService(BiometricManager::class.java)
        val availability = manager?.canAuthenticate(authenticators)
            ?: BiometricManager.BIOMETRIC_ERROR_NO_HARDWARE
        if (availability != BiometricManager.BIOMETRIC_SUCCESS) {
            onFailure(biometricAvailabilityMessage(availability))
            return
        }
        promptInProgress = true
        biometricMessage = null
        val prompt = BiometricPrompt.Builder(this)
            .setTitle(getString(R.string.biometric_prompt_title))
            .setSubtitle(getString(R.string.biometric_prompt_subtitle))
            .setDescription(getString(R.string.biometric_prompt_description))
            .setAllowedAuthenticators(authenticators)
            .build()
        prompt.authenticate(
            CancellationSignal(),
            mainExecutor,
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    promptInProgress = false
                    onSuccess()
                }

                override fun onAuthenticationFailed() {
                    biometricMessage = getString(R.string.biometric_failed)
                }

                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                    promptInProgress = false
                    onFailure(getString(R.string.biometric_auth_error))
                }
            },
        )
    }

    private fun biometricAvailabilityMessage(status: Int): String = when (status) {
        BiometricManager.BIOMETRIC_ERROR_NO_HARDWARE -> getString(R.string.biometric_no_hardware)
        BiometricManager.BIOMETRIC_ERROR_HW_UNAVAILABLE -> getString(R.string.biometric_unavailable)
        BiometricManager.BIOMETRIC_ERROR_NONE_ENROLLED -> getString(R.string.biometric_not_enrolled)
        else -> getString(R.string.biometric_unavailable)
    }

    private fun deleteAllUserData(): Boolean = try {
        ProviderManager(applicationContext).deleteAllProvidersAndSecrets()
        OperationHistory(SharedPreferencesOperationHistoryStorage(applicationContext)).deleteAll()
        BiometricLockPreferences.setEnabled(this, false)
        secretAccessUnlocked = true
        biometricMessage = null
        BiometricSessionLock.update(isEnabled = false, isUnlocked = true)
        true
    } catch (_: Exception) {
        false
    }
}
