package com.hardik.shieldlock

import android.Manifest
import android.app.ActivityOptions
import android.app.AppOpsManager
import android.graphics.Rect
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Process
import android.provider.Settings
import android.widget.ImageView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Menu
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Divider
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.rememberDrawerState
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.hardik.shieldlock.apps.AppCatalog
import com.hardik.shieldlock.apps.InstalledApp
import com.hardik.shieldlock.data.AppPreferences
import com.hardik.shieldlock.data.AppSettings
import com.hardik.shieldlock.monitoring.UsageMonitorService
import com.hardik.shieldlock.security.CredentialRecord
import com.hardik.shieldlock.security.CredentialSecurity
import com.hardik.shieldlock.security.RecoveryCodeSecurity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { ShieldLockRoot(AppPreferences(applicationContext)) }
    }
}

private data class PermissionSnapshot(
    val usageAccess: Boolean,
    val overlay: Boolean,
    val notifications: Boolean
) {
    val ready: Boolean get() = usageAccess && overlay

    companion object {
        fun read(context: Context): PermissionSnapshot {
            val appOps = context.getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
            val usage = appOps.checkOpNoThrow(
                AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.packageName
            ) == AppOpsManager.MODE_ALLOWED
            val notifications = Build.VERSION.SDK_INT < 33 ||
                context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) ==
                android.content.pm.PackageManager.PERMISSION_GRANTED
            return PermissionSnapshot(usage, Settings.canDrawOverlays(context), notifications)
        }
    }
}

@Composable
private fun ShieldLockRoot(preferences: AppPreferences) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val settings by preferences.settings.collectAsStateWithLifecycle(initialValue = AppSettings())
    val scope = rememberCoroutineScope()
    val lifecycleOwner = LocalLifecycleOwner.current
    var permissions by remember { mutableStateOf(PermissionSnapshot.read(context)) }
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var apps by remember { mutableStateOf<List<InstalledApp>>(emptyList()) }
    var search by rememberSaveable { mutableStateOf("") }
    var filter by rememberSaveable { mutableStateOf("All") }
    val drawerState = rememberDrawerState(initialValue = DrawerValue.Closed)

    val notificationPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { permissions = PermissionSnapshot.read(context) }

    DisposableEffect(lifecycleOwner, tab) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                permissions = PermissionSnapshot.read(context)
                // Refresh the launcher catalog after returning from Settings or another app.
                // This also picks up apps installed or removed while ShieldLock was paused.
                if (tab == 1 || tab == 3) {
                    scope.launch {
                        apps = withContext(Dispatchers.IO) {
                            AppCatalog(context.applicationContext).loadLaunchableUserApps()
                        }
                    }
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(tab) {
        if (tab == 1 || tab == 3) {
            apps = withContext(Dispatchers.IO) {
                AppCatalog(context.applicationContext).loadLaunchableUserApps()
            }
        }
    }

    val dark = settings.theme == "Dark" || settings.theme == "AMOLED" ||
        (settings.theme == "System" && isSystemInDarkTheme())
    val scheme = when {
        settings.theme == "AMOLED" -> androidx.compose.material3.darkColorScheme(
            primary = Color(0xFF9ABEFF), background = Color.Black, surface = Color(0xFF080A0F)
        )
        dark -> androidx.compose.material3.darkColorScheme(
            primary = Color(0xFF9ABEFF), secondary = Color(0xFF83D5CB)
        )
        else -> androidx.compose.material3.lightColorScheme(
            primary = Color(0xFF315A9B), secondary = Color(0xFF536D9A),
            surface = Color(0xFFF8F9FD)
        )
    }

    MaterialTheme(colorScheme = scheme) {
        if (!settings.configured) {
            SetupScreen { type, credential ->
                scope.launch {
                    // PBKDF2 is intentionally derived off the UI thread to keep setup responsive.
                    val record = withContext(Dispatchers.Default) {
                        CredentialSecurity.create(type, credential)
                    }
                    preferences.saveCredential(record)
                }
            }
        } else {
            ModalNavigationDrawer(
                drawerState = drawerState,
                gesturesEnabled = true,
                drawerContent = {
                    ModalDrawerSheet {
                        Text(
                            "ShieldLock",
                            modifier = Modifier.padding(20.dp),
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold
                        )
                        Divider()
                        val destinations = listOf(
                            Triple("Home", Icons.Rounded.Security, 0),
                            Triple("Apps", Icons.Rounded.Apps, 1),
                            Triple("Style", Icons.Rounded.Palette, 2),
                            Triple("Tools", Icons.Rounded.Apps, 3),
                            Triple("Settings", Icons.Rounded.Settings, 4)
                        )
                        destinations.forEach { (label, icon, index) ->
                            NavigationDrawerItem(
                                label = { Text(label) },
                                selected = tab == index,
                                onClick = {
                                    tab = index
                                    scope.launch { drawerState.close() }
                                },
                                icon = {
                                    androidx.compose.material3.Icon(icon, contentDescription = label)
                                },
                                modifier = Modifier.padding(horizontal = 12.dp)
                            )
                        }
                    }
                }
            ) {
            Scaffold(
                contentWindowInsets = WindowInsets.safeDrawing,
                bottomBar = {
                    NavigationBar {
                        val destinations = listOf(
                            Triple("Home", Icons.Rounded.Security, 0),
                            Triple("Apps", Icons.Rounded.Apps, 1),
                            Triple("Style", Icons.Rounded.Palette, 2),
                            Triple("Tools", Icons.Rounded.Apps, 3),
                            Triple("Settings", Icons.Rounded.Settings, 4)
                        )
                        destinations.forEach { (label, icon, index) ->
                            NavigationBarItem(
                                selected = tab == index,
                                onClick = { tab = index },
                                icon = { androidx.compose.material3.Icon(icon, contentDescription = label) },
                                label = { Text(label) }
                            )
                        }
                    }
                }
            ) { padding ->
                Column(Modifier.fillMaxSize().padding(padding).padding(horizontal = 18.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End
                    ) {
                        TextButton(onClick = { scope.launch { drawerState.open() } }) {
                            androidx.compose.material3.Icon(Icons.Rounded.Menu, contentDescription = "Open sidebar")
                            Spacer(Modifier.width(6.dp))
                            Text("Sidebar")
                        }
                    }
                    when (tab) {
                        0 -> HomeScreen(
                            settings, permissions,
                            onStart = {
                                when {
                                    !permissions.usageAccess -> openUsageSettings(context)
                                    !permissions.overlay -> openOverlaySettings(context)
                                    Build.VERSION.SDK_INT >= 33 && !permissions.notifications ->
                                        notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
                                    else -> scope.launch {
                                        preferences.setMonitoring(true)
                                        ContextCompat.startForegroundService(
                                            context, Intent(context, UsageMonitorService::class.java)
                                        )
                                    }
                                }
                            },
                            onPause = {
                                scope.launch {
                                    preferences.setMonitoring(false)
                                    if (!preferences.settings.first().systemSidebarEnabled) {
                                        context.stopService(Intent(context, UsageMonitorService::class.java))
                                    }
                                }
                            },
                            onUsage = { openUsageSettings(context) },
                            onOverlay = { openOverlaySettings(context) }
                        )
                        1 -> AppsScreen(
                            apps, settings.protectedPackages, search, filter,
                            onSearch = { search = it },
                            onFilter = { filter = it },
                            onToggle = { app, enabled ->
                                scope.launch { preferences.setProtected(app.packageName, enabled) }
                            }
                        )
                        2 -> StylesScreen(settings.lockStyle) {
                            scope.launch { preferences.setLockStyle(it) }
                        }
                        3 -> MultitaskingScreen(
                            apps = apps,
                            onOpenSidebar = { scope.launch { drawerState.open() } },
                            onSplitScreen = { launchAppInSplitScreen(context, it.packageName) },
                            onFloatingWindow = { launchAppInFloatingWindow(context, it.packageName) }
                        )
                        else -> SettingsScreen(
                            settings, permissions,
                            onTheme = { scope.launch { preferences.setTheme(it) } },
                            onSystemSidebarEnabled = { enabled ->
                                scope.launch {
                                    if (enabled && !permissions.overlay) {
                                        Toast.makeText(
                                            context,
                                            "Allow Display over other apps, then enable the sidebar again.",
                                            Toast.LENGTH_LONG
                                        ).show()
                                        openOverlaySettings(context)
                                    } else if (enabled && Build.VERSION.SDK_INT >= 33 && !permissions.notifications) {
                                        Toast.makeText(
                                            context,
                                            "Allow notifications for the ongoing sidebar service, then enable it again.",
                                            Toast.LENGTH_LONG
                                        ).show()
                                        notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
                                    } else {
                                        preferences.setSystemSidebarEnabled(enabled)
                                        if (enabled) {
                                            runCatching {
                                                ContextCompat.startForegroundService(
                                                    context,
                                                    Intent(context, UsageMonitorService::class.java)
                                                )
                                            }.onFailure {
                                                preferences.setSystemSidebarEnabled(false)
                                                Toast.makeText(
                                                    context,
                                                    "Could not start the system-wide sidebar service.",
                                                    Toast.LENGTH_LONG
                                                ).show()
                                            }
                                        } else if (!preferences.settings.first().monitoring) {
                                            context.stopService(Intent(context, UsageMonitorService::class.java))
                                        }
                                    }
                                }
                            },
                            onBiometricEnabled = { scope.launch { preferences.setBiometricEnabled(it) } },
                            onGracePeriod = { scope.launch { preferences.setGracePeriodSeconds(it) } },
                            onHapticEnabled = { scope.launch { preferences.setHapticEnabled(it) } },
                            onSoundEffectsEnabled = { scope.launch { preferences.setSoundEffectsEnabled(it) } },
                            onReduceMotion = { scope.launch { preferences.setReduceMotion(it) } },
                            onUsage = { openUsageSettings(context) },
                            onOverlay = { openOverlaySettings(context) },
                            onVerifyPrimary = { entered ->
                                val current = preferences.settings.first()
                                val now = System.currentTimeMillis()
                                if (current.lockUntilMillis > now) {
                                    false
                                } else {
                                    val valid = CredentialSecurity.verify(
                                        entered,
                                        CredentialRecord(current.credentialType, current.salt, current.verifier)
                                    )
                                    if (valid) preferences.clearFailures()
                                    else preferences.recordFailure(now)
                                    valid
                                }
                            },
                            onSaveCredential = { newType, newCredential ->
                                val record = withContext(Dispatchers.Default) {
                                    CredentialSecurity.create(newType, newCredential)
                                }
                                preferences.saveCredential(record)
                            },
                            onSaveRecovery = { code ->
                                val record = withContext(Dispatchers.Default) {
                                    RecoveryCodeSecurity.createRecord(code)
                                }
                                preferences.saveRecoveryCode(record)
                            },
                            onResetRecovery = { recoveryCode, newType, newCredential ->
                                val current = preferences.settings.first()
                                val recoveryValid = current.recoveryConfigured &&
                                    withContext(Dispatchers.Default) {
                                        RecoveryCodeSecurity.verify(
                                            recoveryCode,
                                            current.recoverySalt,
                                            current.recoveryVerifier
                                        )
                                    }
                                if (recoveryValid) {
                                    val newRecord = withContext(Dispatchers.Default) {
                                        CredentialSecurity.create(newType, newCredential)
                                    }
                                    preferences.replaceCredentialUsingRecovery(newRecord)
                                }
                                recoveryValid
                            }
                        )
                    }
                }
            }
            }
        }
    }
}

@Composable
private fun SetupScreen(onFinish: (String, String) -> Unit) {
    var type by rememberSaveable { mutableStateOf("pin") }
    var first by rememberSaveable { mutableStateOf("") }
    var second by rememberSaveable { mutableStateOf("") }
    val valid = when (type) {
        "pin" -> first.length in 4..8 && first.all(Char::isDigit)
        "password" -> first.length >= 6
        else -> first.length >= 4 && first.toSet().size >= 4
    }
    val matches = first == second && second.isNotEmpty()

    Column(
        Modifier.fillMaxSize().padding(horizontal = 24.dp, vertical = 28.dp),
        verticalArrangement = Arrangement.Center
    ) {
        Surface(color = MaterialTheme.colorScheme.primaryContainer, shape = RoundedCornerShape(22.dp)) {
            androidx.compose.material3.Icon(
                Icons.Rounded.Security, null,
                modifier = Modifier.padding(18.dp).size(42.dp),
                tint = MaterialTheme.colorScheme.primary
            )
        }
        Spacer(Modifier.height(20.dp))
        Text("Welcome to ShieldLock", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(8.dp))
        Text(
            "Choose apps to cover with your own lock surface. Android permissions are required; protection is best-effort, not system-level.",
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(22.dp))
        Text("1. Choose your unlock method", fontWeight = FontWeight.SemiBold)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("pin" to "PIN", "password" to "Password", "pattern" to "Pattern").forEach { (value, label) ->
                FilterChip(selected = type == value, onClick = {
                    type = value
                    first = ""
                    second = ""
                }, label = { Text(label) })
            }
        }
        Spacer(Modifier.height(12.dp))
        Text("2. Create your credential", fontWeight = FontWeight.SemiBold)
        if (type == "pattern") {
            PatternPad(first) { first = it }
            TextButton(onClick = { first = "" }) { Text("Clear first pattern") }
            Text("3. Enter it again to confirm", fontWeight = FontWeight.SemiBold)
            PatternPad(second) { second = it }
            TextButton(onClick = { second = "" }) { Text("Clear confirmation") }
        } else {
            OutlinedTextField(
                value = first,
                onValueChange = { first = if (type == "pin") it.filter(Char::isDigit).take(8) else it.take(64) },
                modifier = Modifier.fillMaxWidth(),
                label = { Text(if (type == "pin") "4–8 digit PIN" else "Password (6+ characters)") },
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(
                    keyboardType = if (type == "pin") KeyboardType.NumberPassword else KeyboardType.Password
                )
            )
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = second,
                onValueChange = { second = if (type == "pin") it.filter(Char::isDigit).take(8) else it.take(64) },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("Confirm credential") },
                singleLine = true,
                visualTransformation = PasswordVisualTransformation()
            )
        }
        Spacer(Modifier.height(18.dp))
        Button(onClick = { onFinish(type, first) }, enabled = valid && matches, modifier = Modifier.fillMaxWidth()) {
            Text("Create ShieldLock")
        }
        Spacer(Modifier.height(10.dp))
        Text(
            "Your credential becomes a salted verifier and is not stored as plain text.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun PatternPad(value: String, onChange: (String) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
        repeat(3) { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                repeat(3) { column ->
                    val node = (row * 3 + column + 1).toString()
                    val selected = node in value
                    Surface(
                        Modifier.weight(1f).height(48.dp).clickable {
                            if (!selected && value.length < 9) onChange(value + node)
                        },
                        shape = CircleShape,
                        color = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant
                    ) {
                        Box(contentAlignment = Alignment.Center) { Text(node, fontWeight = FontWeight.Bold) }
                    }
                }
            }
        }
        Text("Selected nodes: ${value.length} / 9", style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun HomeScreen(
    settings: AppSettings,
    permissions: PermissionSnapshot,
    onStart: () -> Unit,
    onPause: () -> Unit,
    onUsage: () -> Unit,
    onOverlay: () -> Unit
) {
    val status = when {
        !permissions.ready -> "Needs setup"
        !settings.monitoring -> "Paused"
        else -> "Monitoring active"
    }
    Column(Modifier.fillMaxSize().padding(top = 22.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Text("ShieldLock", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
        Text("Your app privacy dashboard", color = MaterialTheme.colorScheme.onSurfaceVariant)
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
            shape = RoundedCornerShape(28.dp)
        ) {
            Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    androidx.compose.material3.Icon(
                        Icons.Rounded.Security, null, tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(32.dp)
                    )
                    Spacer(Modifier.width(12.dp))
                    Column {
                        Text(status, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                        Text("${settings.protectedPackages.size} apps selected", style = MaterialTheme.typography.bodyMedium)
                    }
                }
                Text(
                    if (permissions.ready && settings.monitoring)
                        "ShieldLock is checking foreground app usage. Device restrictions can affect reliability."
                    else "Grant both special-access permissions before starting monitoring.",
                    style = MaterialTheme.typography.bodySmall
                )
                Button(onClick = if (settings.monitoring) onPause else onStart, modifier = Modifier.fillMaxWidth()) {
                    androidx.compose.material3.Icon(
                        if (settings.monitoring) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        contentDescription = null
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(if (settings.monitoring) "Pause monitoring" else "Start monitoring")
                }
            }
        }
        Text("Permission checklist", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        PermissionRow("Usage Access", permissions.usageAccess, "Detects which app is in the foreground", onUsage)
        PermissionRow("Display over other apps", permissions.overlay, "Shows ShieldLock's own lock surface", onOverlay)
        PermissionRow("Notifications", permissions.notifications, "Ongoing monitoring status (Android 13+)", onStart)
        Card(shape = RoundedCornerShape(20.dp)) {
            Row(Modifier.padding(16.dp), verticalAlignment = Alignment.Top) {
                androidx.compose.material3.Icon(Icons.Rounded.Warning, null, tint = MaterialTheme.colorScheme.tertiary)
                Spacer(Modifier.width(10.dp))
                Text(
                    "Best-effort protection only. Settings, force-stop, uninstall, reboot and OEM battery controls can bypass or interrupt an ordinary app locker.",
                    style = MaterialTheme.typography.bodySmall
                )
            }
        }
    }
}

@Composable
private fun PermissionRow(title: String, granted: Boolean, detail: String, onClick: () -> Unit) {
    Card(shape = RoundedCornerShape(18.dp)) {
        Row(
            Modifier.fillMaxWidth().clickable(onClick = onClick).padding(14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            androidx.compose.material3.Icon(
                if (granted) Icons.Rounded.CheckCircle else Icons.Rounded.Warning,
                null,
                tint = if (granted) Color(0xFF2E8B69) else MaterialTheme.colorScheme.tertiary
            )
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(title, fontWeight = FontWeight.SemiBold)
                Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Text(if (granted) "Ready" else "Open", style = MaterialTheme.typography.labelMedium)
        }
    }
}

@Composable
private fun AppsScreen(
    apps: List<InstalledApp>,
    protected: Set<String>,
    search: String,
    filter: String,
    onSearch: (String) -> Unit,
    onFilter: (String) -> Unit,
    onToggle: (InstalledApp, Boolean) -> Unit
) {
    val visible = apps.filter { app ->
        app.label.contains(search, ignoreCase = true) &&
            when (filter) {
                "Protected" -> app.packageName in protected
                "Not protected" -> app.packageName !in protected
                else -> true
            }
    }
    Column(Modifier.fillMaxSize().padding(top = 18.dp)) {
        Text("Choose apps", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        Text("Only launcher-visible user apps are listed.", color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(12.dp))
        OutlinedTextField(
            value = search,
            onValueChange = onSearch,
            modifier = Modifier.fillMaxWidth(),
            leadingIcon = { androidx.compose.material3.Icon(Icons.Rounded.Search, null) },
            label = { Text("Search installed apps") },
            singleLine = true
        )
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf("All", "Protected", "Not protected").forEach {
                FilterChip(selected = filter == it, onClick = { onFilter(it) }, label = { Text(it) })
            }
        }
        Spacer(Modifier.height(8.dp))
        if (apps.isEmpty()) {
            Text("No eligible launcher apps were found.", modifier = Modifier.padding(16.dp))
        } else {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                items(visible, key = { it.packageName }) { app ->
                    Card(shape = RoundedCornerShape(16.dp)) {
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            AndroidView(
                                factory = { ImageView(it).apply {
                                    setImageDrawable(app.icon)
                                    scaleType = ImageView.ScaleType.CENTER_INSIDE
                                } },
                                modifier = Modifier.size(40.dp)
                            )
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(app.label, fontWeight = FontWeight.SemiBold)
                                Text(
                                    app.packageName, style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Switch(
                                checked = app.packageName in protected,
                                onCheckedChange = { onToggle(app, it) }
                            )
                        }
                    }
                }
            }
        }
    }
}



@Composable
private fun MultitaskingScreen(
    apps: List<InstalledApp>,
    onOpenSidebar: () -> Unit,
    onSplitScreen: (InstalledApp) -> Unit,
    onFloatingWindow: (InstalledApp) -> Unit
) {
    var search by rememberSaveable { mutableStateOf("") }
    val visibleApps = apps.filter { it.label.contains(search, ignoreCase = true) }

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(top = 8.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            Text("Multitasking", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            Text(
                "Quickly open apps using Android's window features.",
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        item {
            Card(shape = RoundedCornerShape(18.dp)) {
                Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("System-wide Sidebar", fontWeight = FontWeight.SemiBold)
                    Text(
                        "Enable System-wide Sidebar in Settings to show the edge handle above other apps. This button opens ShieldLock navigation only.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Button(onClick = onOpenSidebar, modifier = Modifier.fillMaxWidth()) {
                        Text("Open ShieldLock Menu")
                    }
                }
            }
        }
        item {
            Card(shape = RoundedCornerShape(18.dp)) {
                Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Split Screen", fontWeight = FontWeight.SemiBold)
                    Text(
                        "Choose an app below to request an adjacent window. Android only honours this request when the device and current task support split-screen; otherwise the app may open full screen.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
        item {
            Card(shape = RoundedCornerShape(18.dp)) {
                Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Floating Window", fontWeight = FontWeight.SemiBold)
                    Text(
                        "ShieldLock requests a smaller launch area. This works only on devices/window modes that allow freeform windows. If it opens full screen, use Recents and look for your phone's Floating window or Pop-up view option.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
        item {
            OutlinedTextField(
                value = search,
                onValueChange = { search = it },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("Search apps") },
                singleLine = true
            )
            Text("Choose an app", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        }
        if (visibleApps.isEmpty()) {
            item {
                Text(
                    if (apps.isEmpty()) "No launcher apps found." else "No apps match your search.",
                    modifier = Modifier.padding(12.dp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else {
            items(visibleApps, key = { it.packageName }) { app ->
                Card(shape = RoundedCornerShape(16.dp)) {
                    Column(Modifier.fillMaxWidth().padding(12.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            AndroidView(
                                factory = { ImageView(it).apply {
                                    setImageDrawable(app.icon)
                                    scaleType = ImageView.ScaleType.CENTER_INSIDE
                                } },
                                modifier = Modifier.size(38.dp)
                            )
                            Spacer(Modifier.width(10.dp))
                            Text(app.label, modifier = Modifier.weight(1f), fontWeight = FontWeight.SemiBold)
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            TextButton(
                                onClick = { onSplitScreen(app) },
                                modifier = Modifier.weight(1f)
                            ) { Text("Split Screen") }
                            TextButton(
                                onClick = { onFloatingWindow(app) },
                                modifier = Modifier.weight(1f)
                            ) { Text("Floating") }
                        }
                    }
                }
            }
        }
    }
}

private fun launchAppInSplitScreen(context: Context, packageName: String) {
    val intent = context.packageManager.getLaunchIntentForPackage(packageName)
    if (intent == null) {
        Toast.makeText(context, "This app cannot be launched.", Toast.LENGTH_SHORT).show()
        return
    }
    intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_LAUNCH_ADJACENT)
    runCatching { context.startActivity(intent) }
        .onFailure {
            Toast.makeText(context, "Android could not open this app in split-screen.", Toast.LENGTH_LONG).show()
        }
}

private fun launchAppInFloatingWindow(context: Context, packageName: String) {
    val intent = context.packageManager.getLaunchIntentForPackage(packageName)
    if (intent == null) {
        Toast.makeText(context, "This app cannot be launched.", Toast.LENGTH_SHORT).show()
        return
    }
    val metrics = context.resources.displayMetrics
    val bounds = Rect(
        metrics.widthPixels / 8,
        metrics.heightPixels / 6,
        metrics.widthPixels * 7 / 8,
        metrics.heightPixels * 5 / 6
    )
    val options = ActivityOptions.makeBasic().setLaunchBounds(bounds)
    intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    runCatching { context.startActivity(intent, options.toBundle()) }
        .onFailure {
            Toast.makeText(context, "The device did not allow a floating-window launch.", Toast.LENGTH_LONG).show()
        }
}

@Composable
private fun StylesScreen(selected: String, onSelect: (String) -> Unit) {
    val styles = listOf(
        "Classic PIN", "Minimal PIN", "Glass", "AMOLED Black", "Gradient Flow",
        "Neon Cyber", "Material Clean", "Soft Pastel", "Midnight Premium", "Nature Calm", "Pattern Focus"
    )
    var previewStyle by rememberSaveable { mutableStateOf<String?>(null) }

    Column(Modifier.fillMaxSize().padding(top = 18.dp)) {
        Text("Lock style", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        Text("Preview a style before applying it to your lock screen.", color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(12.dp))
        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(styles) { style ->
                Card(
                    Modifier.fillMaxWidth().clickable { previewStyle = style },
                    shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = if (selected == style) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface
                    )
                ) {
                    Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                        androidx.compose.material3.Icon(Icons.Rounded.Palette, null)
                        Spacer(Modifier.width(12.dp))
                        Text(style, modifier = Modifier.weight(1f), fontWeight = FontWeight.SemiBold)
                        Text(if (selected == style) "Applied" else "Preview", color = MaterialTheme.colorScheme.primary)
                    }
                }
            }
        }
    }

    previewStyle?.let { style ->
        AlertDialog(
            onDismissRequest = { previewStyle = null },
            title = { Text("$style preview") },
            text = { LockStylePreview(style) },
            confirmButton = {
                TextButton(onClick = {
                    onSelect(style)
                    previewStyle = null
                }) { Text(if (selected == style) "Keep style" else "Apply style") }
            },
            dismissButton = {
                TextButton(onClick = { previewStyle = null }) { Text("Close") }
            }
        )
    }
}

@Composable
private fun LockStylePreview(style: String) {
    val background = when (style) {
        "AMOLED Black" -> Color.Black
        "Soft Pastel" -> Color(0xFFF2E9F7)
        "Nature Calm" -> Color(0xFF183C35)
        "Neon Cyber" -> Color(0xFF090D20)
        "Gradient Flow" -> Color(0xFF283F82)
        "Midnight Premium" -> Color(0xFF101A31)
        "Glass" -> Color(0xFF34445F)
        else -> Color(0xFF17243B)
    }
    val foreground = if (style == "Soft Pastel") Color(0xFF28213A) else Color.White
    Surface(
        modifier = Modifier.fillMaxWidth().height(260.dp),
        color = background,
        shape = RoundedCornerShape(22.dp)
    ) {
        Column(
            modifier = Modifier.fillMaxSize().padding(18.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            androidx.compose.material3.Icon(
                Icons.Rounded.Security, contentDescription = "ShieldLock preview",
                tint = foreground, modifier = Modifier.size(34.dp)
            )
            Spacer(Modifier.height(8.dp))
            Text("ShieldLock", color = foreground, fontWeight = FontWeight.Bold)
            Text("Unlock to continue", color = foreground.copy(alpha = 0.8f))
            Spacer(Modifier.height(14.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                repeat(4) { index ->
                    Surface(
                        modifier = Modifier.size(12.dp),
                        shape = CircleShape,
                        color = if (index == 0) foreground else foreground.copy(alpha = 0.3f)
                    ) {}
                }
            }
            Spacer(Modifier.height(16.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                repeat(3) { digit ->
                    Surface(
                        modifier = Modifier.size(42.dp),
                        shape = if (style == "Minimal PIN") CircleShape else RoundedCornerShape(12.dp),
                        color = foreground.copy(alpha = if (style == "Glass") 0.22f else 0.14f)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Text((digit + 1).toString(), color = foreground)
                        }
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            Text("Sample preview • $style", color = foreground.copy(alpha = 0.72f), style = MaterialTheme.typography.labelSmall)
        }
    }
}

@Composable
private fun ChangeCredentialSection(
    settings: AppSettings,
    onVerifyPrimary: suspend (String) -> Boolean,
    onSaveCredential: suspend (String, String) -> Unit
) {
    val scope = rememberCoroutineScope()
    var stage by remember { mutableIntStateOf(0) }
    var current by remember { mutableStateOf("") }
    var type by remember { mutableStateOf(settings.credentialType) }
    var first by remember { mutableStateOf("") }
    var second by remember { mutableStateOf("") }
    var error by remember { mutableStateOf("") }
    var working by remember { mutableStateOf(false) }

    val valid = when (type) {
        "pin" -> first.length in 4..8 && first.all(Char::isDigit)
        "password" -> first.length >= 6
        else -> first.length >= 4 && first.toSet().size >= 4
    }

    Card(shape = RoundedCornerShape(18.dp)) {
        Column(
            Modifier.fillMaxWidth().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text("Change unlock credential", fontWeight = FontWeight.SemiBold)
            Text(
                "Verify your current credential before choosing a new PIN, password or pattern. Your recovery code remains active.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Button(
                onClick = {
                    current = ""
                    first = ""
                    second = ""
                    type = settings.credentialType
                    error = ""
                    stage = 1
                },
                modifier = Modifier.fillMaxWidth()
            ) { Text("Change credential") }
        }
    }

    if (stage == 1) {
        AlertDialog(
            onDismissRequest = { stage = 0; current = "" },
            title = { Text("Verify current credential") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (settings.credentialType == "pattern") {
                        PatternPad(current) { current = it }
                        TextButton(onClick = { current = "" }) { Text("Clear pattern") }
                    } else {
                        OutlinedTextField(
                            value = current,
                            onValueChange = {
                                current = if (settings.credentialType == "pin") it.filter(Char::isDigit).take(8) else it.take(64)
                            },
                            modifier = Modifier.fillMaxWidth(),
                            label = { Text(if (settings.credentialType == "pin") "Current PIN" else "Current password") },
                            singleLine = true,
                            visualTransformation = PasswordVisualTransformation(),
                            keyboardOptions = KeyboardOptions(
                                keyboardType = if (settings.credentialType == "pin") KeyboardType.NumberPassword else KeyboardType.Password
                            )
                        )
                    }
                    if (error.isNotEmpty()) Text(error, color = MaterialTheme.colorScheme.error)
                }
            },
            confirmButton = {
                TextButton(
                    enabled = current.isNotEmpty() && !working,
                    onClick = {
                        scope.launch {
                            working = true
                            try {
                                val verified = withContext(Dispatchers.Default) { onVerifyPrimary(current) }
                                if (verified) {
                                    current = ""
                                    error = ""
                                    stage = 2
                                } else {
                                    current = ""
                                    error = "Incorrect credential or retry delay is active."
                                }
                            } catch (_: Exception) {
                                current = ""
                                error = "Could not verify the credential. Please try again."
                            } finally {
                                working = false
                            }
                        }
                    }
                ) { Text(if (working) "Checking…" else "Continue") }
            },
            dismissButton = { TextButton(onClick = { stage = 0; current = "" }) { Text("Cancel") } }
        )
    }

    if (stage == 2) {
        AlertDialog(
            onDismissRequest = { stage = 0; first = ""; second = "" },
            title = { Text("Choose a new credential") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("pin" to "PIN", "password" to "Password", "pattern" to "Pattern").forEach { (value, label) ->
                            FilterChip(
                                selected = type == value,
                                onClick = { type = value; first = ""; second = ""; error = "" },
                                label = { Text(label) }
                            )
                        }
                    }
                    if (type == "pattern") {
                        Text("New pattern")
                        PatternPad(first) { first = it }
                        TextButton(onClick = { first = "" }) { Text("Clear pattern") }
                        Text("Confirm new pattern")
                        PatternPad(second) { second = it }
                        TextButton(onClick = { second = "" }) { Text("Clear confirmation") }
                    } else {
                        OutlinedTextField(
                            value = first,
                            onValueChange = {
                                first = if (type == "pin") it.filter(Char::isDigit).take(8) else it.take(64)
                            },
                            modifier = Modifier.fillMaxWidth(),
                            label = { Text(if (type == "pin") "New 4–8 digit PIN" else "New password (6+ characters)") },
                            singleLine = true,
                            visualTransformation = PasswordVisualTransformation(),
                            keyboardOptions = KeyboardOptions(
                                keyboardType = if (type == "pin") KeyboardType.NumberPassword else KeyboardType.Password
                            )
                        )
                        OutlinedTextField(
                            value = second,
                            onValueChange = {
                                second = if (type == "pin") it.filter(Char::isDigit).take(8) else it.take(64)
                            },
                            modifier = Modifier.fillMaxWidth(),
                            label = { Text("Confirm new credential") },
                            singleLine = true,
                            visualTransformation = PasswordVisualTransformation()
                        )
                    }
                    if (error.isNotEmpty()) Text(error, color = MaterialTheme.colorScheme.error)
                }
            },
            confirmButton = {
                TextButton(
                    enabled = valid && first == second && first.isNotEmpty() && !working,
                    onClick = {
                        scope.launch {
                            working = true
                            try {
                                onSaveCredential(type, first)
                                first = ""
                                second = ""
                                error = ""
                                stage = 0
                            } catch (_: Exception) {
                                error = "Could not save the new credential. Please try again."
                            } finally {
                                working = false
                            }
                        }
                    }
                ) { Text(if (working) "Saving…" else "Save new credential") }
            },
            dismissButton = { TextButton(onClick = { stage = 0; first = ""; second = "" }) { Text("Cancel") } }
        )
    }
}

@Composable
private fun RecoveryCodeSettingsSection(
    settings: AppSettings,
    onVerifyPrimary: suspend (String) -> Boolean,
    onSaveRecovery: suspend (String) -> Unit
) {
    val scope = rememberCoroutineScope()
    var dialogStage by remember { mutableIntStateOf(0) }
    var primaryInput by remember { mutableStateOf("") }
    var recoveryCode by remember { mutableStateOf("") }
    var confirmation by remember { mutableStateOf("") }
    var error by remember { mutableStateOf("") }
    var verifying by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }

    Card(shape = RoundedCornerShape(18.dp)) {
        Column(
            Modifier.fillMaxWidth().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text("Recovery code", fontWeight = FontWeight.SemiBold)
            Text(
                if (settings.recoveryConfigured) {
                    "A one-time recovery code is active. Replace it to invalidate the previous code."
                } else {
                    "Create a one-time code so you can reset your unlock credential if you forget it."
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Button(
                onClick = {
                    primaryInput = ""
                    confirmation = ""
                    recoveryCode = ""
                    error = ""
                    dialogStage = 1
                },
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(if (settings.recoveryConfigured) "Replace recovery code" else "Create recovery code")
            }
        }
    }

    if (dialogStage == 1) {
        AlertDialog(
            onDismissRequest = { dialogStage = 0; primaryInput = "" },
            title = { Text("Confirm your current credential") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Enter your current unlock credential before creating or replacing the recovery code.")
                    if (settings.credentialType == "pattern") {
                        PatternPad(primaryInput) { primaryInput = it }
                        TextButton(onClick = { primaryInput = "" }) { Text("Clear pattern") }
                    } else {
                        OutlinedTextField(
                            value = primaryInput,
                            onValueChange = {
                                primaryInput = if (settings.credentialType == "pin") {
                                    it.filter(Char::isDigit).take(8)
                                } else it.take(64)
                            },
                            modifier = Modifier.fillMaxWidth(),
                            label = { Text(if (settings.credentialType == "pin") "Current PIN" else "Current password") },
                            singleLine = true,
                            visualTransformation = PasswordVisualTransformation(),
                            keyboardOptions = KeyboardOptions(
                                keyboardType = if (settings.credentialType == "pin") {
                                    KeyboardType.NumberPassword
                                } else KeyboardType.Password
                            )
                        )
                    }
                    if (error.isNotEmpty()) Text(error, color = MaterialTheme.colorScheme.error)
                }
            },
            confirmButton = {
                TextButton(
                    enabled = primaryInput.isNotEmpty() && !verifying,
                    onClick = {
                        scope.launch {
                            verifying = true
                            try {
                                val verified = withContext(Dispatchers.Default) { onVerifyPrimary(primaryInput) }
                                if (verified) {
                                    recoveryCode = RecoveryCodeSecurity.generate()
                                    confirmation = ""
                                    primaryInput = ""
                                    error = ""
                                    dialogStage = 2
                                } else {
                                    primaryInput = ""
                                    error = "Incorrect current credential or retry delay is active."
                                }
                            } catch (_: Exception) {
                                primaryInput = ""
                                error = "Could not verify the credential. Please try again."
                            } finally {
                                verifying = false
                            }
                        }
                    }
                ) { Text(if (verifying) "Checking…" else "Continue") }
            },
            dismissButton = { TextButton(onClick = { dialogStage = 0; primaryInput = "" }) { Text("Cancel") } }
        )
    }

    if (dialogStage == 2) {
        AlertDialog(
            onDismissRequest = { dialogStage = 0; recoveryCode = ""; confirmation = "" },
            title = { Text("Save your recovery code") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("This code is shown only once. Write it down and keep it somewhere private.")
                    Text(
                        recoveryCode,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold
                    )
                    OutlinedTextField(
                        value = confirmation,
                        onValueChange = { confirmation = it.take(28).uppercase() },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("Enter the code again to confirm") },
                        singleLine = true
                    )
                    Text(
                        "Only a salted verifier will be stored on this device. The plain recovery code is not saved.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (error.isNotEmpty()) Text(error, color = MaterialTheme.colorScheme.error)
                }
            },
            confirmButton = {
                TextButton(
                    enabled = confirmation.isNotBlank() && !saving,
                    onClick = {
                        if (RecoveryCodeSecurity.normalize(confirmation) ==
                            RecoveryCodeSecurity.normalize(recoveryCode)
                        ) {
                            scope.launch {
                                saving = true
                                try {
                                    onSaveRecovery(recoveryCode)
                                    recoveryCode = ""
                                    confirmation = ""
                                    error = ""
                                    dialogStage = 0
                                } catch (_: Exception) {
                                    error = "Could not save the recovery code. Please try again."
                                } finally {
                                    saving = false
                                }
                            }
                        } else {
                            error = "The recovery code does not match."
                        }
                    }
                ) { Text(if (saving) "Saving…" else "Confirm and save") }
            },
            dismissButton = {
                TextButton(onClick = { dialogStage = 0; recoveryCode = ""; confirmation = "" }) { Text("Cancel") }
            }
        )
    }
}

@Composable
private fun RecoveryCodeResetSection(
    settings: AppSettings,
    onResetRecovery: suspend (String, String, String) -> Boolean
) {
    val scope = rememberCoroutineScope()
    var open by remember { mutableStateOf(false) }
    var code by remember { mutableStateOf("") }
    var type by remember { mutableStateOf("pin") }
    var first by remember { mutableStateOf("") }
    var second by remember { mutableStateOf("") }
    var error by remember { mutableStateOf("") }
    var working by remember { mutableStateOf(false) }

    val validCredential = when (type) {
        "pin" -> first.length in 4..8 && first.all(Char::isDigit)
        "password" -> first.length >= 6
        else -> first.length >= 4 && first.toSet().size >= 4
    }
    val matches = first.isNotEmpty() && first == second

    if (settings.recoveryConfigured) {
        OutlinedTextField(
            value = code,
            onValueChange = { code = it.take(28).uppercase(); error = "" },
            modifier = Modifier.fillMaxWidth(),
            label = { Text("Recovery code") },
            supportingText = { Text("Use the one-time code you saved earlier.") },
            singleLine = true
        )
        Text("Reset your unlock credential", fontWeight = FontWeight.SemiBold)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("pin" to "PIN", "password" to "Password", "pattern" to "Pattern").forEach { (value, label) ->
                FilterChip(selected = type == value, onClick = {
                    type = value
                    first = ""
                    second = ""
                    error = ""
                }, label = { Text(label) })
            }
        }
        if (type == "pattern") {
            Text("New pattern")
            PatternPad(first) { first = it }
            TextButton(onClick = { first = "" }) { Text("Clear pattern") }
            Text("Confirm new pattern")
            PatternPad(second) { second = it }
            TextButton(onClick = { second = "" }) { Text("Clear confirmation") }
        } else {
            OutlinedTextField(
                value = first,
                onValueChange = {
                    first = if (type == "pin") it.filter(Char::isDigit).take(8) else it.take(64)
                    error = ""
                },
                modifier = Modifier.fillMaxWidth(),
                label = { Text(if (type == "pin") "New 4–8 digit PIN" else "New password (6+ characters)") },
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(
                    keyboardType = if (type == "pin") KeyboardType.NumberPassword else KeyboardType.Password
                )
            )
            OutlinedTextField(
                value = second,
                onValueChange = {
                    second = if (type == "pin") it.filter(Char::isDigit).take(8) else it.take(64)
                    error = ""
                },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("Confirm new credential") },
                singleLine = true,
                visualTransformation = PasswordVisualTransformation()
            )
        }
        Button(
            onClick = {
                scope.launch {
                    working = true
                    error = ""
                    try {
                        val reset = onResetRecovery(code, type, first)
                        if (reset) {
                            code = ""
                            first = ""
                            second = ""
                            error = ""
                            open = false
                        } else {
                            code = ""
                            error = "Recovery code is incorrect or has already been used."
                        }
                    } catch (_: Exception) {
                        error = "Could not reset the credential. Please try again."
                    } finally {
                        working = false
                    }
                }
            },
            enabled = RecoveryCodeSecurity.isValid(code) && validCredential && matches && !working,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(if (working) "Resetting…" else "Verify code and reset credential")
        }
        if (error.isNotEmpty()) Text(error, color = MaterialTheme.colorScheme.error)
        Text(
            "A successful reset permanently consumes this recovery code. Create a new recovery code afterward.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    } else {
        Text(
            "Create a recovery code above before using recovery to reset your credential.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun SettingToggleRow(
    title: String,
    description: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, fontWeight = FontWeight.SemiBold)
            Text(description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
private fun SettingsScreen(
    settings: AppSettings,
    permissions: PermissionSnapshot,
    onTheme: (String) -> Unit,
    onSystemSidebarEnabled: (Boolean) -> Unit,
    onBiometricEnabled: (Boolean) -> Unit,
    onGracePeriod: (Int) -> Unit,
    onHapticEnabled: (Boolean) -> Unit,
    onSoundEffectsEnabled: (Boolean) -> Unit,
    onReduceMotion: (Boolean) -> Unit,
    onUsage: () -> Unit,
    onOverlay: () -> Unit,
    onVerifyPrimary: suspend (String) -> Boolean,
    onSaveCredential: suspend (String, String) -> Unit,
    onSaveRecovery: suspend (String) -> Unit,
    onResetRecovery: suspend (String, String, String) -> Boolean
) {
    Column(Modifier.fillMaxSize().padding(top = 18.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text("Settings", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        Text("System-wide controls", fontWeight = FontWeight.SemiBold)
        SettingToggleRow(
            "System-wide Sidebar",
            "Show a movable edge handle over other apps. Tap it or swipe inward to open apps with Open, Split and Float actions.",
            settings.systemSidebarEnabled,
            onSystemSidebarEnabled
        )
        Text(
            "Requires Display over other apps permission and the active ShieldLock foreground service.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Divider()
        Text("Appearance", fontWeight = FontWeight.SemiBold)
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.weight(1f)) {
                Text("Biometric unlock", fontWeight = FontWeight.SemiBold)
                Text(
                    "Allow Android's strong biometric prompt as an optional unlock method.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Switch(checked = settings.biometricEnabled, onCheckedChange = onBiometricEnabled)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("System", "Light", "Dark", "AMOLED").forEach {
                FilterChip(selected = settings.theme == it, onClick = { onTheme(it) }, label = { Text(it) })
            }
        }
        Divider()
        Text("App unlock behavior", fontWeight = FontWeight.SemiBold)
        Text(
            "After you unlock an app, choose how long it can remain unlocked after you leave it. Each app has its own session; unlocking one app does not unlock another.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf(0, 5, 10, 15, 30).forEach { seconds ->
                FilterChip(
                    selected = settings.gracePeriodSeconds == seconds,
                    onClick = { onGracePeriod(seconds) },
                    label = { Text(if (seconds == 0) "Immediate" else "${seconds}s") }
                )
            }
        }
        Divider()
        Text("Feedback & accessibility", fontWeight = FontWeight.SemiBold)
        SettingToggleRow("Haptic feedback", "Vibrate gently when using the lock screen.", settings.hapticEnabled, onHapticEnabled)
        SettingToggleRow("Sound effects", "Play a subtle system click when submitting unlock attempts.", settings.soundEffectsEnabled, onSoundEffectsEnabled)
        SettingToggleRow("Reduce motion", "Keep ShieldLock feedback minimal and avoid optional motion effects.", settings.reduceMotion, onReduceMotion)
        Divider()
        Text("Permission diagnostics", fontWeight = FontWeight.SemiBold)
        PermissionRow("Usage Access", permissions.usageAccess, "Required for foreground detection", onUsage)
        PermissionRow("Overlay access", permissions.overlay, "Required for the lock surface", onOverlay)
        Text("Monitoring: ${if (settings.monitoring) "On" else "Off"}")
        Text("Selected apps: ${settings.protectedPackages.size}")
        val context = androidx.compose.ui.platform.LocalContext.current
        Button(onClick = {
            val report = buildString {
                appendLine("ShieldLock diagnostic report")
                appendLine("Android SDK: ${Build.VERSION.SDK_INT}")
                appendLine("App-lock monitoring: ${if (settings.monitoring) "On" else "Off"}")
                appendLine("System sidebar: ${if (settings.systemSidebarEnabled) "On" else "Off"}")
                appendLine("Protected app count: ${settings.protectedPackages.size}")
                appendLine("Usage Access: ${if (permissions.usageAccess) "Granted" else "Missing"}")
                appendLine("Overlay access: ${if (permissions.overlay) "Granted" else "Missing"}")
                appendLine("Notifications: ${if (permissions.notifications) "Granted" else "Missing"}")
                appendLine("Biometric unlock: ${if (settings.biometricEnabled) "Enabled" else "Disabled"}")
                appendLine("Generated locally; contains no credentials or app package names.")
            }
            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            clipboard.setPrimaryClip(ClipData.newPlainText("ShieldLock diagnostic report", report))
            Toast.makeText(context, "Privacy-safe diagnostic report copied.", Toast.LENGTH_SHORT).show()
        }, modifier = Modifier.fillMaxWidth()) {
            Text("Copy diagnostic report")
        }
        ChangeCredentialSection(settings, onVerifyPrimary, onSaveCredential)
        RecoveryCodeSettingsSection(settings, onVerifyPrimary, onSaveRecovery)
        RecoveryCodeResetSection(settings, onResetRecovery)
        Divider()
        Text("Privacy", fontWeight = FontWeight.SemiBold)
        Text(
            "ShieldLock has no account, server, ads or analytics. The protected-app list, credential verifier and recovery verifier stay on this device. Android may still restrict monitoring or overlays.",
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text("Version 1.0.0 • Personal-use build", style = MaterialTheme.typography.bodySmall)
    }
}

private fun openUsageSettings(context: Context) {
    runCatching {
        context.startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}

private fun openOverlaySettings(context: Context) {
    runCatching {
        context.startActivity(
            Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${context.packageName}"))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }
}
