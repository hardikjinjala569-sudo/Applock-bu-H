package com.hardik.shieldlock.monitoring

import android.content.Context
import android.graphics.PixelFormat
import android.os.Build
import android.view.Gravity
import android.view.WindowManager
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
                    LockSurface(appLabel, settings.credentialType, settings.lockStyle, verify, onUnlock)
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
    verify: suspend (String) -> AuthAttemptResult,
    onUnlock: () -> Unit
) {
    var entered by remember(appLabel) { mutableStateOf("") }
    var feedback by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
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
                    Text("Unlock to continue to $appLabel", color = foreground.copy(alpha = 0.82f))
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
                            scope.launch {
                                busy = true
                                val result = verify(entered)
                                busy = false
                                if (result.success) onUnlock() else {
                                    feedback = if (result.waitMillis > 0L) {
                                        "Too many attempts. Wait ${(result.waitMillis + 999) / 1000} seconds."
                                    } else "Incorrect credential. Try again."
                                    entered = ""
                                }
                            }
                        }
                    ) { Text(if (busy) "Checking…" else "Unlock") }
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
