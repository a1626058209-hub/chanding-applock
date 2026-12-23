package com.wxapplock.data

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.provider.Settings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class BootCheckReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        if (action != Intent.ACTION_BOOT_COMPLETED && action != Intent.ACTION_MY_PACKAGE_REPLACED) {
            return
        }

        val pendingResult = goAsync()
        val appContext = context.applicationContext
        CoroutineScope(Dispatchers.IO).launch {
            try {
                delay(12_000L)
                OfflineAlertChecker.checkAndNotifyIfModuleDisabled(
                    context = appContext,
                    triggerSource = if (action == Intent.ACTION_BOOT_COMPLETED) "手机重启自检" else "应用更新自检",
                    retryCount = 2
                )
            } finally {
                pendingResult.finish()
            }
        }
    }
}

object OfflineAlertChecker {

    suspend fun checkAndNotifyIfModuleDisabled(
        context: Context,
        triggerSource: String,
        retryCount: Int = 1
    ): Boolean {
        val config = LockConfigStore(context).load()
        val identityStore = InstallIdentityStore(context)

        val status = SystemBridgeClient.ping(context)
        if (status.active) {
            identityStore.markModuleEverActive()
            // Sync latest MODE_PRIVATE config into system_server's /data/system mirror on every boot
            SystemBridgeClient.syncConfig(context, config)
            return false
        }

        if (!config.isPushConfigured) return false

        val shouldAlert = identityStore.wasModuleEverActive() || config.lockedPackages.isNotEmpty()
        if (!shouldAlert) return false

        val bootCount = resolveBootCount(context)
        if (!identityStore.shouldSendOfflineAlertForBoot(bootCount)) {
            return false
        }

        val meta = identityStore.nextSignedMeta("offline:$bootCount")
        val message = WeChatPushClient.buildOfflineAlertMessage(
            triggerSource = triggerSource,
            lockedCount = config.lockedPackages.size,
            meta = meta
        )

        repeat(retryCount.coerceAtLeast(1)) { attempt ->
            val res = WeChatPushClient.send(config, message)
            if (res is PushResult.Success) {
                val nowText = SimpleDateFormat("MM-dd HH:mm:ss", Locale.CHINA).format(Date())
                identityStore.recordOfflineAlertSent(bootCount, nowText)
                return true
            }
            if (attempt < retryCount - 1) {
                delay(15_000L)
            }
        }
        return false
    }

    private fun resolveBootCount(context: Context): Int {
        return runCatching {
            Settings.Global.getInt(context.contentResolver, Settings.Global.BOOT_COUNT, 0)
        }.getOrDefault(0)
    }
}
