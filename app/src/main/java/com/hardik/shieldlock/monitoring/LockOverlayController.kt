package com.hardik.shieldlock.monitoring

import android.content.Context
import android.graphics.PixelFormat
import android.os.Build
import android.view.Gravity
import android.view.WindowManager
import android.view.SoundEffectConstants
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.setViewTreeLifecycleOwner
import com.hardik.shieldlock.data.AppSettings
import kotlinx.coroutines.launch

data class AuthAttemptResult(val success: Boolean, val waitMillis: Long = 0L)

class LockOverlayController(context: Context) {
    private val appContext = context.applicationContext
    private val windowManager = appContext.getSystemService(WindowManager::class.java)
    private var composeView: ComposeView? = null
    private var lifecycleOwner: OverlayLifecycleOwner? = null
    var showingPackage: String? = null
        private set

    fun show(
        packageName: String,
        appLabel: String,
        settings: AppSettings,
        verify: suspend (String) -> AuthAttemptResult,
        verifyRecovery: suspend (String) -> AuthAttemptResult,
        resetCredential: suspend (String, String) -> Unit,
        biometricAvailable: Boolean,
        onBiometricUnlock: () -> Unit,
        onUnlock: () -> Unit
    ): Boolean {
        if (showingPackage == packageName) return true
        hide()
        return runCatching {
            val owner = OverlayLifecycleOwner()
            owner.lifecycle.currentState = Lifecycle.State.CREATED
            val view = ComposeView(appContext)
            view.setViewTreeLifecycleOwner(owner)
            view.setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindow)
            view.setContent {
                MaterialTheme {
                    LockSurface(
                        appLabel = appLabel,
                        credentialType = settings.credentialType,
                        style = settings.lockStyle,
                        recoveryAvailable = settings.recoveryConfigured,
                        hapticEnabled = settings.hapticEnabled,
                        soundEffectsEnabled = settings.soundEffectsEnabled,
                        biometricAvailable = biometricAvailable,
                        verify = verify,
                        verifyRecovery = verifyRecovery,
                        resetCredential = resetCredential,
                        onBiometricUnlock = onBiometricUnlock,
                        onUnlock = onUnlock
                    )
                }
            }
            val overlayType = if (Build.VERSION.SDK_INT >= 26) {
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            } else WindowManager.LayoutParams.TYPE_SYSTEM_ALERT
            val params = WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT,
                overlayType,
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                    WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT
            ).apply { gravity = Gravity.TOP or Gravity.START }
            windowManager.addView(view, params)
            owner.lifecycle.currentState = Lifecycle.State.RESUMED
            composeView = view
            lifecycleOwner = owner
            showingPackage = packageName
            true
        }.getOrDefault(false)
    }

    fun hide() {
        val view = composeView
        composeView = null
        showingPackage = null
        runCatching { if (view != null) windowManager.removeView(view) }
        lifecycleOwner?.lifecycle?.currentState = Lifecycle.State.DESTROYED
        lifecycleOwner = null
    }
}

private class OverlayLifecycleOwner : LifecycleOwner {
    override val lifecycle = LifecycleRegistry(this)
}

@Composable
private fun LockSurface(
    appLabel: String,
    credentialType: String,
    style: String,
    recoveryAvailable: Boolean,
    hapticEnabled: Boolean,
    soundEffectsEnabled: Boolean,
    biometricAvailable: Boolean,
    verify: suspend (String) -> AuthAttemptResult,
    verifyRecovery: suspend (String) -> AuthAttemptResult,
    resetCredential: suspend (String, String) -> Unit,
    onBiometricUnlock: () -> Unit,
    onUnlock: () -> Unit
) {
    var entered by remember(appLabel) { mutableStateOf("") }
    var feedback by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var recoveryMode by remember(appLabel) { mutableStateOf(false) }
    var recoveryVerified by remember { mutableStateOf(false) }
    var recoveryEntered by remember { mutableStateOf("") }
    var newType by remember(credentialType) { mutableStateOf(credentialType) }
    var newCredential by remember { mutableStateOf("") }
    var confirmCredential by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current
    val localView = LocalView.current
    fun performSubmitFeedback() {
        if (hapticEnabled) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        if (soundEffectsEnabled) localView.playSoundEffect(SoundEffectConstants.CLICK)
    }
    val background = when (style) {
        "AMOLED Black" -> Color.Black
        "Soft Pastel" -> Color(0xFFF2E9F7)
        "Nature Calm" -> Color(0xFF183C35)
        "Neon Cyber" -> Color(0xFF090D20)
        "Gradient Flow" -> Color(0xFF283F82)
        "Midnight Premium" -> Color(0xFF101A31)
        else -> Color(0xFF17243B)
    }
    val foreground = if (style == "Soft Pastel") Color(0xFF28213A) else Color.White
    val cardColor = if (style == "AMOLED Black") Color(0xFF101010) else foreground.copy(alpha = 0.10f)
    val newCredentialValid = when (newType) {
        "pin" -> newCredential.length in 4..8 && newCredential.all(Char::isDigit)
        "password" -> newCredential.length >= 6
        else -> newCredential.length >= 4 && newCredential.toSet().size >= 4
    }
    val newCredentialMatches = newCredential.isNotEmpty() && newCredential == confirmCredential

    Surface(Modifier.fillMaxSize(), color = background) {
        Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
            Card(
                shape = RoundedCornerShape(30.dp),
                colors = CardDefaults.cardColors(containerColor = cardColor),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    Modifier.padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Surface(shape = CircleShape, color = foreground.copy(alpha = 0.16f)) {
                        androidx.compose.material3.Icon(
                            Icons.Rounded.Lock, "Locked",
                            tint = foreground, modifier = Modifier.padding(15.dp).size(34.dp)
                        )
                    }
                    Text("ShieldLock", color = foreground, style = MaterialTheme.typography.headlineSmall)
                    Text("Unlock to continue to " + appLabel, color = foreground.copy(alpha = 0.82f))

                    if (!recoveryMode) {
                        if (credentialType == "pattern") {
                            OverlayPatternPad(entered) { entered = it }
                            Text("Clear pattern", Modifier.clickable { entered = "" }.padding(8.dp), color = foreground)
                        } else {
                            OutlinedTextField(
                                value = entered,
                                onValueChange = {
                                    entered = if (credentialType == "pin") it.filter(Char::isDigit).take(8) else it.take(64)
                                },
                                modifier = Modifier.fillMaxWidth(),
                                label = { Text(if (credentialType == "pin") "PIN" else "Password") },
                                singleLine = true,
                                visualTransformation = PasswordVisualTransformation(),
                                keyboardOptions = KeyboardOptions(
                                    keyboardType = if (credentialType == "pin") KeyboardType.NumberPassword else KeyboardType.Password
                                )
                            )
                        }
                        if (feedback.isNotEmpty()) Text(feedback, color = Color(0xFFFFC5C5))
                        Button(
                            enabled = entered.isNotEmpty() && !busy,
                            modifier = Modifier.fillMaxWidth(),
                            onClick = {
                                performSubmitFeedback()
                                scope.launch {
                                    busy = true
                                    val result = verify(entered)
                                    busy = false
                                    if (result.success) onUnlock() else {
                                        feedback = if (result.waitMillis > 0L) {
                                            "Too many attempts. Wait " + ((result.waitMillis + 999) / 1000) + " seconds."
                                        } else "Incorrect credential. Try again."
                                        entered = ""
                                    }
                                }
                            }
                        ) { Text(if (busy) "Checking…" else "Unlock") }
                        if (biometricAvailable) {
                            TextButton(
                                onClick = onBiometricUnlock,
                                enabled = !busy,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text("Unlock with biometrics")
                            }
                        }
                        if (recoveryAvailable) {
                            Text(
                                "Forgot your credential? Use recovery code",
                                modifier = Modifier.clickable {
                                    recoveryMode = true
                                    feedback = ""
                                }.padding(8.dp),
                                color = foreground
                            )
                        }
                    } else if (!recoveryVerified) {
                        Text("Enter your 20-character recovery code", color = foreground)
                        OutlinedTextField(
                            value = recoveryEntered,
                            onValueChange = { recoveryEntered = it.take(28).uppercase() },
                            modifier = Modifier.fillMaxWidth(),
                            label = { Text("Recovery code") },
                            singleLine = true
                        )
                        if (feedback.isNotEmpty()) Text(feedback, color = Color(0xFFFFC5C5))
                        Button(
                            enabled = recoveryEntered.isNotBlank() && !busy,
                            modifier = Modifier.fillMaxWidth(),
                            onClick = {
                                performSubmitFeedback()
                                scope.launch {
                                    busy = true
                                    val result = verifyRecovery(recoveryEntered)
                                    busy = false
                                    if (result.success) {
                                        recoveryVerified = true
                                        feedback = ""
                                        recoveryEntered = ""
                                    } else {
                                        feedback = if (result.waitMillis > 0L) {
                                            "Too many attempts. Wait " + ((result.waitMillis + 999) / 1000) + " seconds."
                                        } else "Recovery code is incorrect."
                                        recoveryEntered = ""
                                    }
                                }
                            }
                        ) { Text(if (busy) "Checking…" else "Verify recovery code") }
                    } else {
                        Text("Recovery verified", color = foreground, style = MaterialTheme.typography.titleMedium)
                        Text("Choose a new unlock method", color = foreground.copy(alpha = 0.82f))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf("pin" to "PIN", "password" to "Password", "pattern" to "Pattern").forEach { (value, label) ->
                                Text(
                                    label,
                                    modifier = Modifier.clickable {
                                        newType = value
                                        newCredential = ""
                                        confirmCredential = ""
                                        feedback = ""
                                    }.padding(8.dp),
                                    color = if (newType == value) Color(0xFF9ABEFF) else foreground
                                )
                            }
                        }
                        if (newType == "pattern") {
                            Text("New pattern", color = foreground)
                            OverlayPatternPad(newCredential) { newCredential = it }
                            Text("Clear new pattern", Modifier.clickable { newCredential = "" }.padding(6.dp), color = foreground)
                            Text("Confirm pattern", color = foreground)
                            OverlayPatternPad(confirmCredential) { confirmCredential = it }
                            Text("Clear confirmation", Modifier.clickable { confirmCredential = "" }.padding(6.dp), color = foreground)
                        } else {
                            OutlinedTextField(
                                value = newCredential,
                                onValueChange = {
                                    newCredential = if (newType == "pin") it.filter(Char::isDigit).take(8) else it.take(64)
                                },
                                modifier = Modifier.fillMaxWidth(),
                                label = { Text(if (newType == "pin") "New 4–8 digit PIN" else "New password (6+ characters)") },
                                singleLine = true,
                                visualTransformation = PasswordVisualTransformation(),
                                keyboardOptions = KeyboardOptions(
                                    keyboardType = if (newType == "pin") KeyboardType.NumberPassword else KeyboardType.Password
                                )
                            )
                            OutlinedTextField(
                                value = confirmCredential,
                                onValueChange = {
                                    confirmCredential = if (newType == "pin") it.filter(Char::isDigit).take(8) else it.take(64)
                                },
                                modifier = Modifier.fillMaxWidth(),
                                label = { Text("Confirm new credential") },
                                singleLine = true,
                                visualTransformation = PasswordVisualTransformation()
                            )
                        }
                        if (feedback.isNotEmpty()) Text(feedback, color = Color(0xFFFFC5C5))
                        Button(
                            enabled = newCredentialValid && newCredentialMatches && !busy,
                            modifier = Modifier.fillMaxWidth(),
                            onClick = {
                                scope.launch {
                                    busy = true
                                    try {
                                        resetCredential(newType, newCredential)
                                        onUnlock()
                                    } catch (_: Exception) {
                                        feedback = "Could not save the new credential. Please try again."
                                    } finally {
                                        busy = false
                                    }
                                }
                            }
                        ) { Text(if (busy) "Saving…" else "Save new credential") }
                        Text(
                            "This recovery code is single-use and will be consumed after the reset.",
                            color = foreground.copy(alpha = 0.72f),
                            style = MaterialTheme.typography.bodySmall
                        )
                    }

                    if (recoveryMode) {
                        Text(
                            "Back to unlock",
                            modifier = Modifier.clickable {
                                recoveryMode = false
                                recoveryVerified = false
                                recoveryEntered = ""
                                newCredential = ""
                                confirmCredential = ""
                                feedback = ""
                            }.padding(8.dp),
                            color = foreground
                        )
                    }
                    Text("ShieldLock's own lock surface", color = foreground.copy(alpha = 0.68f), style = MaterialTheme.typography.labelSmall)
                }
            }
        }
    }
}

@Composable
private fun OverlayPatternPad(value: String, onChange: (String) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        repeat(3) { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                repeat(3) { column ->
                    val node = (row * 3 + column + 1).toString()
                    val selected = node in value
                    Surface(
                        Modifier.size(54.dp).clickable { if (!selected && value.length < 9) onChange(value + node) },
                        shape = CircleShape,
                        color = if (selected) Color(0xFF80AFFF) else Color.White.copy(alpha = 0.18f)
                    ) {
                        Box(contentAlignment = Alignment.Center) { Text(node, color = Color.White) }
                    }
                }
            }
        }
        Text("Pattern nodes: ${value.length}", color = Color.White)
    }
}
