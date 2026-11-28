package com.hardik.shieldlock.monitoring

import android.app.AppOpsManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import androidx.biometric.BiometricManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.Process
import android.provider.Settings
import com.hardik.shieldlock.MainActivity
import com.hardik.shieldlock.data.AppPreferences
import com.hardik.shieldlock.data.AppSettings
import com.hardik.shieldlock.security.CredentialRecord
import com.hardik.shieldlock.security.CredentialSecurity
import com.hardik.shieldlock.security.RecoveryCodeSecurity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import java.util.UUID

class UsageMonitorService : Service() {
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private lateinit var preferences: AppPreferences
    private lateinit var overlay: LockOverlayController
    private lateinit var sidebar: SystemSidebarController
    private var lastTopPackage: String? = null
    private var unlockedPackage: String? = null
    // Long.MAX_VALUE means the app is unlocked while foreground; grace starts on leaving it.
    private var unlockedUntilMillis: Long = 0L
    // Keeps the just-authenticated app unlocked while the transparent prompt Activity returns.
    private var biometricReturnPackage: String? = null
    private var pendingBiometricPackage: String? = null
    private var pendingBiometricChallenge: String? = null
    private var lastEventTime = 0L
    private var initializedEvents = false
    private var monitorStarted = false
    private val screenOffReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action != Intent.ACTION_SCREEN_OFF) return
            // A screen-off event ends every temporary app-unlock session immediately.
            unlockedPackage = null
            unlockedUntilMillis = 0L
            biometricReturnPackage = null
            pendingBiometricPackage = null
            pendingBiometricChallenge = null
            lastTopPackage = null
            lastEventTime = 0L
            initializedEvents = false
            overlay.hide()
        }
    }

    override fun onCreate() {
        super.onCreate()
        preferences = AppPreferences(applicationContext)
        overlay = LockOverlayController(this)
        sidebar = SystemSidebarController(this)
        createNotificationChannel()
        val screenOffFilter = IntentFilter(Intent.ACTION_SCREEN_OFF)
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(screenOffReceiver, screenOffFilter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            @Suppress("DEPRECATION")
            registerReceiver(screenOffReceiver, screenOffFilter)
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_BIOMETRIC_AUTHENTICATED) {
            val targetPackage = intent.getStringExtra(EXTRA_BIOMETRIC_PACKAGE)
            val challenge = intent.getStringExtra(EXTRA_BIOMETRIC_CHALLENGE)
            if (
                !targetPackage.isNullOrBlank() &&
                targetPackage == pendingBiometricPackage &&
                challenge == pendingBiometricChallenge
            ) {
                serviceScope.launch {
                    val current = preferences.settings.first()
                    if (targetPackage in current.protectedPackages) {
                        unlockedPackage = targetPackage
                        unlockedUntilMillis = Long.MAX_VALUE
                        biometricReturnPackage = targetPackage
                        pendingBiometricPackage = null
                        pendingBiometricChallenge = null
                        overlay.hide()
                    }
                }
            }
            return START_NOT_STICKY
        }
        if (intent?.action == ACTION_STOP) {
            serviceScope.launch {
                preferences.setMonitoring(false)
                overlay.hide()
                if (!preferences.settings.first().systemSidebarEnabled) {
                    sidebar.hide()
                    stopSelf()
                }
            }
            return START_STICKY
        }
        try {
            val notification = buildNotification()
            if (Build.VERSION.SDK_INT >= 34) {
                startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
            } else startForeground(NOTIFICATION_ID, notification)
        } catch (_: Exception) {
            serviceScope.launch {
                preferences.setMonitoring(false)
                preferences.setSystemSidebarEnabled(false)
                sidebar.hide()
                stopSelf()
            }
            return START_NOT_STICKY
        }
        if (!monitorStarted) {
            monitorStarted = true
            serviceScope.launch { monitorLoop() }
        }
        return START_STICKY
    }

    private suspend fun monitorLoop() {
        val usageStats = getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager
        while (currentCoroutineContext().isActive) {
            val settings = preferences.settings.first()
            if (!settings.monitoring && !settings.systemSidebarEnabled) {
                overlay.hide()
                sidebar.hide()
                stopSelf()
                break
            }
            if (!Settings.canDrawOverlays(this)) {
                overlay.hide()
                sidebar.hide()
                delay(2_000)
                continue
            }
            if (settings.systemSidebarEnabled && overlay.showingPackage == null) {
                sidebar.showHandle()
            } else {
                sidebar.hide()
            }

            // Usage Access is only needed for app-lock enforcement, not the global sidebar.
            if (!settings.monitoring) {
                overlay.hide()
                delay(POLL_INTERVAL_MS)
                continue
            }
            if (!hasUsageAccess()) {
                overlay.hide()
                delay(2_000)
                continue
            }

            val topPackage = readForegroundPackage(usageStats)
            when {
                topPackage == unlockedPackage -> {
                    biometricReturnPackage = null
                    unlockedUntilMillis = Long.MAX_VALUE
                }
                topPackage == packageName && biometricReturnPackage == unlockedPackage -> {
                    // The transparent biometric host is on top; wait for the protected app to resume.
                }
                else -> {
                    if (unlockedPackage != null && unlockedUntilMillis == Long.MAX_VALUE) {
                        unlockedUntilMillis = System.currentTimeMillis() +
                            settings.gracePeriodSeconds * 1_000L
                    }
                    if (unlockedPackage != null && System.currentTimeMillis() >= unlockedUntilMillis) {
                        unlockedPackage = null
                        unlockedUntilMillis = 0L
                        biometricReturnPackage = null
                    }
                }
            }
            if (topPackage.isNullOrBlank() || topPackage == packageName) {
                overlay.hide()
            } else if (topPackage in settings.protectedPackages) {
                if (unlockedPackage != topPackage && overlay.showingPackage != topPackage) {
                    showLock(topPackage, settings)
                }
            } else {
                overlay.hide()
            }
            if (overlay.showingPackage != null) {
                sidebar.hide()
            } else if (settings.systemSidebarEnabled) {
                sidebar.showHandle()
            }
            delay(POLL_INTERVAL_MS)
        }
    }

    private fun showLock(packageName: String, settings: AppSettings) {
        sidebar.hide()
        val label = runCatching {
            packageManager.getApplicationLabel(packageManager.getApplicationInfo(packageName, 0)).toString()
        }.getOrDefault("Selected app")

        val biometricAvailable = settings.biometricEnabled && runCatching {
            BiometricManager.from(this).canAuthenticate(
                BiometricManager.Authenticators.BIOMETRIC_STRONG
            ) == BiometricManager.BIOMETRIC_SUCCESS
        }.getOrDefault(false)

        val displayed = overlay.show(
            packageName = packageName,
            appLabel = label,
            settings = settings,
            verify = { entered ->
                val current = preferences.settings.first()
                val now = System.currentTimeMillis()
                if (current.lockUntilMillis > now) {
                    AuthAttemptResult(false, current.lockUntilMillis - now)
                } else {
                    val record = CredentialRecord(current.credentialType, current.salt, current.verifier)
                    if (withContext(Dispatchers.Default) { CredentialSecurity.verify(entered, record) }) {
                        preferences.clearFailures()
                        AuthAttemptResult(true)
                    } else {
                        val until = preferences.recordFailure(now)
                        AuthAttemptResult(false, (until - now).coerceAtLeast(0L))
                    }
                }
            },
            verifyRecovery = { entered ->
                val current = preferences.settings.first()
                val now = System.currentTimeMillis()
                if (current.lockUntilMillis > now) {
                    AuthAttemptResult(false, current.lockUntilMillis - now)
                } else if (
                    withContext(Dispatchers.Default) {
                        RecoveryCodeSecurity.verify(entered, current.recoverySalt, current.recoveryVerifier)
                    }
                ) {
                    preferences.clearFailures()
                    AuthAttemptResult(true)
                } else {
                    val until = preferences.recordFailure(now)
                    AuthAttemptResult(false, (until - now).coerceAtLeast(0L))
                }
            },
            resetCredential = { type, credential ->
                val record = withContext(Dispatchers.Default) { CredentialSecurity.create(type, credential) }
                preferences.replaceCredentialUsingRecovery(record)
            },
            biometricAvailable = biometricAvailable,
            onBiometricUnlock = {
                val challenge = UUID.randomUUID().toString()
                pendingBiometricPackage = packageName
                pendingBiometricChallenge = challenge
                overlay.hide()
                try {
                    startActivity(
                        Intent(this, BiometricPromptActivity::class.java).apply {
                            addFlags(
                                Intent.FLAG_ACTIVITY_NEW_TASK or
                                    Intent.FLAG_ACTIVITY_MULTIPLE_TASK or
                                    Intent.FLAG_ACTIVITY_NO_ANIMATION
                            )
                            putExtra(BiometricPromptActivity.EXTRA_TARGET_PACKAGE, packageName)
                            putExtra(BiometricPromptActivity.EXTRA_APP_LABEL, label)
                            putExtra(BiometricPromptActivity.EXTRA_CHALLENGE, challenge)
                        }
                    )
                } catch (_: Exception) {
                    if (pendingBiometricChallenge == challenge) {
                        pendingBiometricPackage = null
                        pendingBiometricChallenge = null
                    }
                }
            },
            onUnlock = {
                unlockedPackage = packageName
                unlockedUntilMillis = Long.MAX_VALUE
                biometricReturnPackage = null
                pendingBiometricPackage = null
                pendingBiometricChallenge = null
                overlay.hide()
            }
        )
        if (!displayed) {
            serviceScope.launch { preferences.setMonitoring(false) }
            stopSelf()
        }
    }

    private fun readForegroundPackage(manager: UsageStatsManager): String? {
        val now = System.currentTimeMillis()
        val from = if (!initializedEvents) now - INITIAL_LOOKBACK_MS
            else (lastEventTime - 2_000L).coerceAtLeast(now - 60_000L)
        val events = runCatching { manager.queryEvents(from, now) }.getOrNull() ?: return lastTopPackage
        val event = UsageEvents.Event()
        while (events.hasNextEvent()) {
            events.getNextEvent(event)
            lastEventTime = maxOf(lastEventTime, event.timeStamp)
            val resumed = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                event.eventType == UsageEvents.Event.ACTIVITY_RESUMED
            } else event.eventType == UsageEvents.Event.MOVE_TO_FOREGROUND
            val paused = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                event.eventType == UsageEvents.Event.ACTIVITY_PAUSED ||
                    event.eventType == UsageEvents.Event.ACTIVITY_STOPPED
            } else event.eventType == UsageEvents.Event.MOVE_TO_BACKGROUND
            when {
                resumed -> lastTopPackage = event.packageName
                paused && lastTopPackage == event.packageName -> lastTopPackage = null
                Build.VERSION.SDK_INT >= 28 &&
                    event.eventType == UsageEvents.Event.SCREEN_NON_INTERACTIVE -> lastTopPackage = null
            }
        }
        initializedEvents = true
        return lastTopPackage
    }

    private fun hasUsageAccess(): Boolean {
        val appOps = getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
        return appOps.checkOpNoThrow(
            AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), packageName
        ) == AppOpsManager.MODE_ALLOWED
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            val channel = NotificationChannel(
                CHANNEL_ID, "ShieldLock monitoring", NotificationManager.IMPORTANCE_LOW
            ).apply { description = "Shows when ShieldLock app monitoring is active." }
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }

    private fun buildNotification(): Notification {
        val openIntent = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        @Suppress("DEPRECATION")
        val builder = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, CHANNEL_ID)
            else Notification.Builder(this)
        return builder.setSmallIcon(android.R.drawable.ic_lock_lock)
            .setContentTitle("ShieldLock is active")
            .setContentText("App protection or the system-wide sidebar is enabled.")
            .setContentIntent(openIntent)
            .setOngoing(true)
            .build()
    }

    override fun onDestroy() {
        runCatching { unregisterReceiver(screenOffReceiver) }
        overlay.hide()
        sidebar.hide()
        runBlocking(Dispatchers.IO) { preferences.setMonitoring(false) }
        serviceScope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        const val ACTION_STOP = "com.hardik.shieldlock.action.STOP_MONITORING"
        const val ACTION_BIOMETRIC_AUTHENTICATED =
            "com.hardik.shieldlock.action.BIOMETRIC_AUTHENTICATED"
        const val EXTRA_BIOMETRIC_PACKAGE = "com.hardik.shieldlock.extra.BIOMETRIC_PACKAGE"
        const val EXTRA_BIOMETRIC_CHALLENGE = "com.hardik.shieldlock.extra.BIOMETRIC_CHALLENGE"
        private const val CHANNEL_ID = "shieldlock_monitoring"
        private const val NOTIFICATION_ID = 4721
        private const val POLL_INTERVAL_MS = 900L
        private const val INITIAL_LOOKBACK_MS = 12 * 60 * 60 * 1000L
    }
}
