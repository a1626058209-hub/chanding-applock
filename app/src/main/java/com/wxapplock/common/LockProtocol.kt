package com.wxapplock.common

object LockProtocol {
    const val LOCK_APP_PACKAGE = "com.wxapplock"
    const val UNLOCK_ACTIVITY_CLASS = "com.wxapplock.ui.UnlockActivity"
    const val VIRTUAL_PKG_LSPOSED = "__lsposed_manager__"
    const val PREFS_NAME = "lock_config"
    const val BRIDGE_VERSION = 1

    const val DEFAULT_SESSION_MINUTES = 40
    const val MIN_SESSION_MINUTES = 1
    const val MAX_SESSION_MINUTES = 240
    const val SELF_BYPASS_DEFAULT_MINUTES = 5

    // SharedPreferences keys
    const val KEY_LOCKED_PACKAGES = "locked_packages"
    const val KEY_SESSION_MINUTES = "session_minutes"
    const val KEY_KILL_ON_RECENTS_REMOVE = "kill_on_recents_remove"
    const val KEY_SELF_PROTECTION = "self_protection"
    const val KEY_ADVANCED_MODE = "advanced_mode"
    const val KEY_PUSH_CHANNEL = "push_channel"
    const val KEY_PUSHPLUS_TOKEN = "pushplus_token"
    const val KEY_PUSHPLUS_FRIEND_TOKEN = "pushplus_friend_token"
    const val KEY_SERVERCHAN_SENDKEY = "serverchan_sendkey"

    // IPC Broadcast actions
    const val ACTION_BRIDGE = "com.wxapplock.action.SYSTEM_BRIDGE"
    const val ACTION_SESSION_EXPIRED = "com.wxapplock.internal.SESSION_EXPIRED"

    // IPC Commands
    const val EXTRA_CMD = "cmd"
    const val CMD_PING = "ping"
    const val CMD_GET_SESSIONS = "get_sessions"
    const val CMD_GRANT_UNLOCK = "grant_unlock"
    const val CMD_REVOKE_AND_KILL = "revoke_and_kill"
    const val CMD_RELOAD_CONFIG = "reload_config"
    const val CMD_GRANT_SELF_TAMPER_BYPASS = "grant_self_tamper_bypass"
    const val CMD_REVOKE_SELF_TAMPER_BYPASS = "revoke_self_tamper_bypass"
    const val CMD_EMERGENCY_SELF_DESTRUCT = "emergency_self_destruct"

    // IPC & UnlockActivity extras
    const val EXTRA_UNLOCK_MODE = "unlock_mode"
    const val MODE_UNLOCK_APP = "unlock_app"
    const val MODE_SELF_PROTECT = "self_protect"
    const val EXTRA_SELF_ACTION_LABEL = "self_action_label"
    const val EXTRA_TARGET_PACKAGE = "target_package"
    const val EXTRA_USER_ID = "user_id"
    const val EXTRA_ORIGINAL_INTENT = "original_intent"
    const val EXTRA_SESSION_MINUTES = "session_minutes"
    const val EXTRA_SESSION_ID = "session_id"
    const val EXTRA_LOCKED_PACKAGES = "locked_packages"
    const val EXTRA_KILL_ON_RECENTS_REMOVE = "kill_on_recents_remove"
    const val EXTRA_SELF_PROTECTION_ARMED = "self_protection_armed"
    const val EXTRA_ADVANCED_MODE_ARMED = "advanced_mode_armed"
    const val EXTRA_BYPASS_MINUTES = "bypass_minutes"

    // Bridge Response keys
    const val RESP_OK = "ok"
    const val RESP_LAUNCHED = "launched"
    const val RESP_UNINSTALLED = "uninstalled"
    const val RESP_ACTIVE = "active"
    const val RESP_VERSION = "version"
    const val RESP_LAUNCH_HOOK_OK = "launch_hook_ok"
    const val RESP_MOVE_TASK_HOOK_OK = "move_task_hook_ok"
    const val RESP_REMOVE_TASK_HOOK_OK = "remove_task_hook_ok"
    const val RESP_APP_DIED_HOOK_OK = "app_died_hook_ok"
    const val RESP_ANTI_UNINSTALL_HOOK_OK = "anti_uninstall_hook_ok"
    const val RESP_ANTI_CLEAR_DATA_HOOK_OK = "anti_clear_data_hook_ok"
    const val RESP_ANTI_DISABLE_HOOK_OK = "anti_disable_hook_ok"
    const val RESP_SELF_BYPASS_REMAINING_SEC = "self_bypass_remaining_sec"
    const val RESP_LOCKED_COUNT = "locked_count"
    const val RESP_ACTIVE_SESSION_COUNT = "active_session_count"
    const val RESP_LAST_ERROR = "last_error"
    const val RESP_EXPIRE_AT_ELAPSED = "expire_at_elapsed"
    const val RESP_SESSIONS_PACKED = "sessions_packed"
}

data class ActiveSessionInfo(
    val packageName: String,
    val userId: Int,
    val remainingSeconds: Long,
    val durationMinutes: Int
)

data class BridgeStatus(
    val active: Boolean = false,
    val version: Int = 0,
    val launchHookOk: Boolean = false,
    val moveTaskHookOk: Boolean = false,
    val removeTaskHookOk: Boolean = false,
    val appDiedHookOk: Boolean = false,
    val antiUninstallHookOk: Boolean = false,
    val antiClearDataHookOk: Boolean = false,
    val antiDisableHookOk: Boolean = false,
    val selfBypassRemainingSeconds: Long = 0L,
    val lockedCount: Int = 0,
    val activeSessionCount: Int = 0,
    val lastError: String = ""
)
