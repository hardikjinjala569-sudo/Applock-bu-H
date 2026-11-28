package com.hardik.shieldlock.monitoring

import android.content.Intent
import android.os.Bundle
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity

/**
 * Hosts AndroidX's system-owned biometric prompt in a transparent task.
 * The lock overlay is hidden before this Activity is launched, so the OS prompt
 * remains visible and the protected app is underneath this temporary task.
 */
class BiometricPromptActivity : FragmentActivity() {
    private var resultDelivered = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val targetPackage = intent.getStringExtra(EXTRA_TARGET_PACKAGE)
        val appLabel = intent.getStringExtra(EXTRA_APP_LABEL) ?: "the selected app"
        val challenge = intent.getStringExtra(EXTRA_CHALLENGE)
        if (targetPackage.isNullOrBlank() || challenge.isNullOrBlank()) {
            finish()
            return
        }

        val authenticators = BiometricManager.Authenticators.BIOMETRIC_STRONG
        if (BiometricManager.from(this).canAuthenticate(authenticators) !=
            BiometricManager.BIOMETRIC_SUCCESS
        ) {
            finish()
            return
        }

        val prompt = BiometricPrompt(
            this,
            ContextCompat.getMainExecutor(this),
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(
                    result: BiometricPrompt.AuthenticationResult
                ) {
                    if (resultDelivered) return
                    resultDelivered = true
                    val serviceIntent = Intent(
                        this@BiometricPromptActivity,
                        UsageMonitorService::class.java
                    ).apply {
                        action = UsageMonitorService.ACTION_BIOMETRIC_AUTHENTICATED
                        putExtra(UsageMonitorService.EXTRA_BIOMETRIC_PACKAGE, targetPackage)
                        putExtra(UsageMonitorService.EXTRA_BIOMETRIC_CHALLENGE, challenge)
                    }
                    runCatching { startService(serviceIntent) }
                    finish()
                }

                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                    resultDelivered = true
                    finish()
                }
            }
        )

        val promptInfo = BiometricPrompt.PromptInfo.Builder()
            .setTitle("Unlock ShieldLock")
            .setSubtitle("Verify to continue to $appLabel")
            .setDescription("Use an enrolled strong biometric to unlock this app.")
            .setNegativeButtonText("Use ShieldLock PIN")
            .setAllowedAuthenticators(authenticators)
            .build()

        if (savedInstanceState == null) {
            runCatching { prompt.authenticate(promptInfo) }
                .onFailure { finish() }
        }
    }

    companion object {
        const val EXTRA_TARGET_PACKAGE = "com.hardik.shieldlock.extra.TARGET_PACKAGE"
        const val EXTRA_APP_LABEL = "com.hardik.shieldlock.extra.APP_LABEL"
        const val EXTRA_CHALLENGE = "com.hardik.shieldlock.extra.CHALLENGE"
    }
}
