package com.wxapplock.data

import android.app.BroadcastOptions
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import com.wxapplock.common.ActiveSessionInfo
import com.wxapplock.common.BridgeStatus
import com.wxapplock.common.LockProtocol
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

object SystemBridgeClient {

    private const val BRIDGE_TIMEOUT_MS = 2_000L

    suspend fun ping(context: Context): BridgeStatus {
        val extras = sendCommand(context, LockProtocol.CMD_PING) ?: return BridgeStatus(active = false)
        return BridgeStatus(
            active = extras.getBoolean(LockProtocol.RESP_ACTIVE, false),
            version = extras.getInt(LockProtocol.RESP_VERSION, 0),
            launchHookOk = extras.getBoolean(LockProtocol.RESP_LAUNCH_HOOK_OK, false),
            moveTaskHookOk = extras.getBoolean(LockProtocol.RESP_MOVE_TASK_HOOK_OK, false),
            removeTaskHookOk = extras.getBoolean(LockProtocol.RESP_REMOVE_TASK_HOOK_OK, false),
            appDiedHookOk = extras.getBoolean(LockProtocol.RESP_APP_DIED_HOOK_OK, false),
            antiUninstallHookOk = extras.getBoolean(LockProtocol.RESP_ANTI_UNINSTALL_HOOK_OK, false),
            antiClearDataHookOk = extras.getBoolean(LockProtocol.RESP_ANTI_CLEAR_DATA_HOOK_OK, false),
            antiDisableHookOk = extras.getBoolean(LockProtocol.RESP_ANTI_DISABLE_HOOK_OK, false),
            selfBypassRemainingSeconds = extras.getLong(LockProtocol.RESP_SELF_BYPASS_REMAINING_SEC, 0L),
            lockedCount = extras.getInt(LockProtocol.RESP_LOCKED_COUNT, 0),
            activeSessionCount = extras.getInt(LockProtocol.RESP_ACTIVE_SESSION_COUNT, 0),
            lastError = extras.getString(LockProtocol.RESP_LAST_ERROR, "") ?: ""
        )
    }

    suspend fun getActiveSessions(context: Context): List<ActiveSessionInfo> {
        val extras = sendCommand(context, LockProtocol.CMD_GET_SESSIONS) ?: return emptyList()
        val packed = extras.getStringArrayList(LockProtocol.RESP_SESSIONS_PACKED) ?: return emptyList()
        return packed.mapNotNull { line ->
            val parts = line.split('|')
            if (parts.size < 4) return@mapNotNull null
            ActiveSessionInfo(
                packageName = parts[0],
                userId = parts[1].toIntOrNull() ?: 0,
                remainingSeconds = parts[2].toLongOrNull() ?: 0L,
                durationMinutes = parts[3].toIntOrNull() ?: LockProtocol.DEFAULT_SESSION_MINUTES
            )
        }
    }

    data class GrantUnlockResult(
        val ok: Boolean,
        val launchedBySystem: Boolean
    )

    suspend fun grantUnlock(
        context: Context,
        packageName: String,
        userId: Int,
        durationMinutes: Int
    ): GrantUnlockResult {
        val extras = sendCommand(context, LockProtocol.CMD_GRANT_UNLOCK) {
            putExtra(LockProtocol.EXTRA_TARGET_PACKAGE, packageName)
            putExtra(LockProtocol.EXTRA_USER_ID, userId)
            putExtra(LockProtocol.EXTRA_SESSION_MINUTES, durationMinutes)
        }
        return GrantUnlockResult(
            ok = extras?.getBoolean(LockProtocol.RESP_OK, false) == true,
            launchedBySystem = extras?.getBoolean(LockProtocol.RESP_LAUNCHED, false) == true
        )
    }

    suspend fun revokeAndKill(context: Context, packageName: String, userId: Int): Boolean {
        val extras = sendCommand(context, LockProtocol.CMD_REVOKE_AND_KILL) {
            putExtra(LockProtocol.EXTRA_TARGET_PACKAGE, packageName)
            putExtra(LockProtocol.EXTRA_USER_ID, userId)
        }
        return extras?.getBoolean(LockProtocol.RESP_OK, false) == true
    }

    suspend fun syncConfig(context: Context, config: LockConfig): Boolean {
        val extras = sendCommand(context, LockProtocol.CMD_RELOAD_CONFIG) {
            putStringArrayListExtra(
                LockProtocol.EXTRA_LOCKED_PACKAGES,
                ArrayList(config.lockedPackages)
            )
            putExtra(LockProtocol.EXTRA_SESSION_MINUTES, config.sessionMinutes)
            putExtra(LockProtocol.EXTRA_KILL_ON_RECENTS_REMOVE, config.killOnRecentsRemove)
            putExtra(LockProtocol.EXTRA_SELF_PROTECTION_ARMED, config.isSelfProtectionArmed)
            putExtra(LockProtocol.EXTRA_ADVANCED_MODE_ARMED, config.isAdvancedModeArmed)
        }
        return extras?.getBoolean(LockProtocol.RESP_OK, false) == true
    }

    data class EmergencySelfDestructResult(
        val ok: Boolean,
        val uninstalledBySystem: Boolean
    )

    suspend fun emergencySelfDestruct(context: Context): EmergencySelfDestructResult {
        val extras = sendCommand(context, LockProtocol.CMD_EMERGENCY_SELF_DESTRUCT)
        return EmergencySelfDestructResult(
            ok = extras?.getBoolean(LockProtocol.RESP_OK, false) == true,
            uninstalledBySystem = extras?.getBoolean(LockProtocol.RESP_UNINSTALLED, false) == true
        )
    }

    suspend fun grantSelfTamperBypass(
        context: Context,
        minutes: Int = LockProtocol.SELF_BYPASS_DEFAULT_MINUTES
    ): Boolean {
        val extras = sendCommand(context, LockProtocol.CMD_GRANT_SELF_TAMPER_BYPASS) {
            putExtra(LockProtocol.EXTRA_BYPASS_MINUTES, minutes)
        }
        return extras?.getBoolean(LockProtocol.RESP_OK, false) == true
    }

    suspend fun revokeSelfTamperBypass(context: Context): Boolean {
        val extras = sendCommand(context, LockProtocol.CMD_REVOKE_SELF_TAMPER_BYPASS)
        return extras?.getBoolean(LockProtocol.RESP_OK, false) == true
    }

    private suspend fun sendCommand(
        context: Context,
        cmd: String,
        configureIntent: Intent.() -> Unit = {}
    ): Bundle? = withTimeoutOrNull(BRIDGE_TIMEOUT_MS) {
        suspendCancellableCoroutine { cont ->
            val intent = Intent(LockProtocol.ACTION_BRIDGE).apply {
                setPackage("android")
                putExtra(LockProtocol.EXTRA_CMD, cmd)
                configureIntent()
            }

            val resultReceiver = object : BroadcastReceiver() {
                override fun onReceive(ctx: Context, resIntent: Intent) {
                    if (cont.isActive) {
                        val bundle = getResultExtras(false)
                        cont.resume(bundle)
                    }
                }
            }

            val handler = Handler(Looper.getMainLooper())
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                val options = BroadcastOptions.makeBasic()
                    .setShareIdentityEnabled(true)
                    .toBundle()
                context.sendOrderedBroadcast(
                    intent,
                    null,
                    options,
                    resultReceiver,
                    handler,
                    0,
                    null,
                    null
                )
            } else {
                context.sendOrderedBroadcast(
                    intent,
                    null,
                    resultReceiver,
                    handler,
                    0,
                    null,
                    null
                )
            }
        }
    }
}
