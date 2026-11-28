package com.hardik.shieldlock.apps

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.graphics.drawable.Drawable

data class InstalledApp(val packageName: String, val label: String, val icon: Drawable)

class AppCatalog(private val context: Context) {
    fun loadLaunchableUserApps(includeSystemApps: Boolean = false): List<InstalledApp> {
        val pm = context.packageManager
        val launcherIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val homePackage = pm.resolveActivity(
            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), 0
        )?.activityInfo?.packageName

        return pm.queryIntentActivities(launcherIntent, 0)
            .asSequence()
            .mapNotNull { it.activityInfo?.applicationInfo }
            .filter { info ->
                val allowed = if (includeSystemApps) {
                    !isPlatformReservedPackage(info.packageName)
                } else {
                    info.packageName != homePackage &&
                        !isCriticalPackage(info.packageName) &&
                        (info.flags and ApplicationInfo.FLAG_SYSTEM) == 0
                }
                info.packageName != context.packageName && allowed
            }
            .distinctBy { it.packageName }
            .mapNotNull { info ->
                runCatching {
                    InstalledApp(
                        packageName = info.packageName,
                        label = pm.getApplicationLabel(info).toString(),
                        icon = pm.getApplicationIcon(info)
                    )
                }.getOrNull()
            }
            .sortedBy { it.label.lowercase() }
            .toList()
    }

    private fun isPlatformReservedPackage(name: String): Boolean =
        name == "com.android.systemui" ||
            name.startsWith("com.android.permissioncontroller") ||
            name.startsWith("com.google.android.permissioncontroller") ||
            name == "com.android.intentresolver" ||
            name == "com.android.packageinstaller" ||
            name == "com.google.android.packageinstaller"

    private fun isCriticalPackage(name: String): Boolean =
        isPlatformReservedPackage(name) ||
            name == "com.android.settings" ||
            name == "com.google.android.dialer" ||
            name == "com.android.phone" ||
            name == "com.android.documentsui" ||
            name == "com.google.android.apps.nexuslauncher" ||
            name == "com.android.launcher3"
}
