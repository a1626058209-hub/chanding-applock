package com.wxapplock.hook

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Binder
import android.os.Build
import android.os.Bundle
import com.wxapplock.common.LockProtocol
import de.robv.android.xposed.XposedBridge

class SystemBridgeReceiver(
    private val sessionManager: SessionManager
) : BroadcastReceiver() {

    fun register(systemContext: Context) {
        runCatching {
            val filter = IntentFilter(LockProtocol.ACTION_BRIDGE)
            systemContext.registerReceiver(this, filter, Context.RECEIVER_EXPORTED)
            HookStatus.bridgeRegistered = true
            XposedBridge.log("$TAG: SystemBridgeReceiver registered")
        }.onFailure {
            HookStatus.bridgeRegistered = false
            HookStatus.recordError("SystemBridge", it)
            XposedBridge.log("$TAG: failed to register SystemBridgeReceiver: ${it.message}")
        }
    }

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != LockProtocol.ACTION_BRIDGE) return

        if (!isAuthorizedCaller(context)) {
            XposedBridge.log("$TAG: rejected unauthorized bridge call")
            return
        }

        val cmd = intent.getStringExtra(LockProtocol.EXTRA_CMD) ?: return
        val reply = Bundle()

        when (cmd) {
            LockProtocol.CMD_PING -> {
                reply.putBoolean(LockProtocol.RESP_OK, true)
                reply.putBoolean(LockProtocol.RESP_ACTIVE, true)
                reply.putInt(LockProtocol.RESP_VERSION, LockProtocol.BRIDGE_VERSION)
                reply.putBoolean(LockProtocol.RESP_LAUNCH_HOOK_OK, HookStatus.launchHookOk)
                reply.putBoolean(LockProtocol.RESP_MOVE_TASK_HOOK_OK, HookStatus.moveTaskHookOk)
                reply.putBoolean(LockProtocol.RESP_REMOVE_TASK_HOOK_OK, HookStatus.removeTaskHookOk)
                reply.putBoolean(LockProtocol.RESP_APP_DIED_HOOK_OK, HookStatus.appDiedHookOk)
                reply.putBoolean(LockProtocol.RESP_ANTI_UNINSTALL_HOOK_OK, HookStatus.antiUninstallHookOk)
                reply.putBoolean(LockProtocol.RESP_ANTI_CLEAR_DATA_HOOK_OK, HookStatus.antiClearDataHookOk)
                reply.putBoolean(LockProtocol.RESP_ANTI_DISABLE_HOOK_OK, HookStatus.antiDisableHookOk)
                reply.putLong(
                    LockProtocol.RESP_SELF_BYPASS_REMAINING_SEC,
                    sessionManager.selfBypassRemainingSeconds()
                )
                reply.putInt(LockProtocol.RESP_LOCKED_COUNT, sessionManager.getLockedCount())
                reply.putInt(LockProtocol.RESP_ACTIVE_SESSION_COUNT, sessionManager.getActiveSessionCount())
                reply.putString(LockProtocol.RESP_LAST_ERROR, HookStatus.lastError)
            }

            LockProtocol.CMD_GET_SESSIONS -> {
                reply.putBoolean(LockProtocol.RESP_OK, true)
                reply.putStringArrayList(LockProtocol.RESP_SESSIONS_PACKED, sessionManager.packActiveSessions())
            }

            LockProtocol.CMD_GRANT_UNLOCK -> {
                val pkg = intent.getStringExtra(LockProtocol.EXTRA_TARGET_PACKAGE)
                val userId = intent.getIntExtra(LockProtocol.EXTRA_USER_ID, 0)
                val minutes = intent.getIntExtra(LockProtocol.EXTRA_SESSION_MINUTES, -1)
                if (!pkg.isNullOrBlank()) {
                    val session = sessionManager.grantUnlock(
                        packageName = pkg,
                        userId = userId,
                        overrideMinutes = if (minutes > 0) minutes else null
                    )
                    val launched = sessionManager.launchUnlockedTarget(pkg, userId)
                    reply.putBoolean(LockProtocol.RESP_OK, true)
                    reply.putBoolean(LockProtocol.RESP_LAUNCHED, launched)
                    reply.putLong(LockProtocol.RESP_EXPIRE_AT_ELAPSED, session.expireAtElapsed)
                } else {
                    reply.putBoolean(LockProtocol.RESP_OK, false)
                    reply.putBoolean(LockProtocol.RESP_LAUNCHED, false)
                }
            }

            LockProtocol.CMD_REVOKE_AND_KILL -> {
                val pkg = intent.getStringExtra(LockProtocol.EXTRA_TARGET_PACKAGE)
                val userId = intent.getIntExtra(LockProtocol.EXTRA_USER_ID, 0)
                if (!pkg.isNullOrBlank()) {
                    sessionManager.revokeAndKill(pkg, userId, "manual_kill")
                    reply.putBoolean(LockProtocol.RESP_OK, true)
                } else {
                    reply.putBoolean(LockProtocol.RESP_OK, false)
                }
            }

            LockProtocol.CMD_RELOAD_CONFIG -> {
                val pkgs = intent.getStringArrayListExtra(LockProtocol.EXTRA_LOCKED_PACKAGES)?.toSet()
                val minutes = if (intent.hasExtra(LockProtocol.EXTRA_SESSION_MINUTES)) {
                    intent.getIntExtra(LockProtocol.EXTRA_SESSION_MINUTES, LockProtocol.DEFAULT_SESSION_MINUTES)
                } else {
                    null
                }
                val killOnRecents = if (intent.hasExtra(LockProtocol.EXTRA_KILL_ON_RECENTS_REMOVE)) {
                    intent.getBooleanExtra(LockProtocol.EXTRA_KILL_ON_RECENTS_REMOVE, true)
                } else {
                    null
                }
                val selfProtArmed = if (intent.hasExtra(LockProtocol.EXTRA_SELF_PROTECTION_ARMED)) {
                    intent.getBooleanExtra(LockProtocol.EXTRA_SELF_PROTECTION_ARMED, false)
                } else {
                    null
                }
                val advModeArmed = if (intent.hasExtra(LockProtocol.EXTRA_ADVANCED_MODE_ARMED)) {
                    intent.getBooleanExtra(LockProtocol.EXTRA_ADVANCED_MODE_ARMED, false)
                } else {
                    null
                }

                if (pkgs != null || minutes != null || killOnRecents != null || selfProtArmed != null || advModeArmed != null) {
                    sessionManager.applyConfigUpdate(pkgs, minutes, killOnRecents, selfProtArmed, advModeArmed)
                } else {
                    sessionManager.reloadConfigFromPrefs()
                }
                reply.putBoolean(LockProtocol.RESP_OK, true)
                reply.putInt(LockProtocol.RESP_LOCKED_COUNT, sessionManager.getLockedCount())
            }

            LockProtocol.CMD_EMERGENCY_SELF_DESTRUCT -> {
                val uninstalled = sessionManager.emergencySelfDestruct()
                reply.putBoolean(LockProtocol.RESP_OK, true)
                reply.putBoolean(LockProtocol.RESP_UNINSTALLED, uninstalled)
            }

            LockProtocol.CMD_GRANT_SELF_TAMPER_BYPASS -> {
                val minutes = intent.getIntExtra(
                    LockProtocol.EXTRA_BYPASS_MINUTES,
                    LockProtocol.SELF_BYPASS_DEFAULT_MINUTES
                )
                val expireAt = sessionManager.grantSelfTamperBypass(minutes)
                reply.putBoolean(LockProtocol.RESP_OK, true)
                reply.putLong(LockProtocol.RESP_EXPIRE_AT_ELAPSED, expireAt)
            }

            LockProtocol.CMD_REVOKE_SELF_TAMPER_BYPASS -> {
                sessionManager.revokeSelfTamperBypass()
                reply.putBoolean(LockProtocol.RESP_OK, true)
            }
        }

        if (isOrderedBroadcast) {
            setResultExtras(reply)
        }
    }

    private fun isAuthorizedCaller(context: Context): Boolean {
        val lockAppUid = resolveLockAppUid(context)
        if (lockAppUid < 0) return false

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            val sentFromUid = sentFromUid
            return sentFromUid == lockAppUid
        }
        return Binder.getCallingUid() == lockAppUid
    }

    private fun resolveLockAppUid(context: Context): Int {
        val token = Binder.clearCallingIdentity()
        return try {
            context.packageManager.getPackageUid(LockProtocol.LOCK_APP_PACKAGE, 0)
        } catch (_: Throwable) {
            -1
        } finally {
            Binder.restoreCallingIdentity(token)
        }
    }

    companion object {
        private const val TAG = "WxAppLock"
    }
}
