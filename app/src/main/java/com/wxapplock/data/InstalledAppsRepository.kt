package com.wxapplock.data

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import com.wxapplock.common.LockProtocol
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class InstalledAppItem(
    val packageName: String,
    val label: String,
    val isSystemApp: Boolean
)

object InstalledAppsRepository {

    @Volatile
    private var cachedApps: List<InstalledAppItem>? = null

    fun getCachedOrNull(): List<InstalledAppItem>? = cachedApps

    suspend fun loadLaunchableApps(context: Context): List<InstalledAppItem> =
        withContext(Dispatchers.IO) {
            val pm = context.packageManager
            val launcherIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
            val resolveInfos = pm.queryIntentActivities(launcherIntent, PackageManager.MATCH_ALL)

            val seen = HashSet<String>()
            val items = ArrayList<InstalledAppItem>()
            for (info in resolveInfos) {
                val pkg = info.activityInfo?.packageName ?: continue
                if (pkg == LockProtocol.LOCK_APP_PACKAGE || !seen.add(pkg)) continue
                val appInfo = info.activityInfo.applicationInfo
                val isSystem = (appInfo.flags and ApplicationInfo.FLAG_SYSTEM) != 0 &&
                    (appInfo.flags and ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) == 0
                val label = info.loadLabel(pm)?.toString()?.takeIf { it.isNotBlank() } ?: pkg
                items.add(
                    InstalledAppItem(
                        packageName = pkg,
                        label = label,
                        isSystemApp = isSystem
                    )
                )
            }
            val sorted = items.sortedWith(compareBy<InstalledAppItem> { it.isSystemApp }.thenBy { it.label.lowercase() })
            cachedApps = sorted
            sorted
        }

    fun getAppLabel(context: Context, packageName: String): String {
        val pm = context.packageManager
        return runCatching {
            val info = pm.getApplicationInfo(packageName, 0)
            pm.getApplicationLabel(info)?.toString()?.takeIf { it.isNotBlank() } ?: packageName
        }.getOrDefault(packageName)
    }
}
