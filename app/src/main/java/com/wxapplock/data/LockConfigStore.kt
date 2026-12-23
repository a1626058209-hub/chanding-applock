package com.wxapplock.data

import android.content.Context
import android.content.SharedPreferences
import com.wxapplock.common.LockProtocol

enum class PushChannel(val id: String, val displayName: String, val siteUrl: String) {
    SERVERCHAN("serverchan", "Server酱 Turbo", "https://sct.ftqq.com"),
    PUSHPLUS("pushplus", "PushPlus", "https://www.pushplus.plus");

    companion object {
        fun fromId(id: String?): PushChannel =
            entries.firstOrNull { it.id == id } ?: SERVERCHAN
    }
}

data class LockConfig(
    val lockedPackages: Set<String> = emptySet(),
    val sessionMinutes: Int = LockProtocol.DEFAULT_SESSION_MINUTES,
    val killOnRecentsRemove: Boolean = true,
    val selfProtectionEnabled: Boolean = true,
    val advancedModeEnabled: Boolean = false,
    val pushChannel: PushChannel = PushChannel.SERVERCHAN,
    val pushPlusToken: String = "",
    val pushPlusFriendToken: String = "",
    val serverChanSendKey: String = ""
) {
    val isPushConfigured: Boolean
        get() = when (pushChannel) {
            PushChannel.PUSHPLUS -> pushPlusToken.isNotBlank()
            PushChannel.SERVERCHAN -> serverChanSendKey.isNotBlank()
        }

    val isSelfProtectionArmed: Boolean
        get() = selfProtectionEnabled && isPushConfigured

    val isAdvancedModeArmed: Boolean
        get() = advancedModeEnabled && isPushConfigured

    val bindingSignature: String
        get() = when (pushChannel) {
            PushChannel.PUSHPLUS -> "pushplus:${pushPlusToken.trim()}:${pushPlusFriendToken.trim()}"
            PushChannel.SERVERCHAN -> "serverchan:${serverChanSendKey.trim()}"
        }
}

/**
 * Pure MODE_PRIVATE SharedPreferences with synchronous commit() so configuration is 100%
 * persisted across process kills and reboots without deprecated MODE_WORLD_READABLE /
 * New XSharedPreferences redirection bugs.
 */
class LockConfigStore(context: Context) {

    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(LockProtocol.PREFS_NAME, Context.MODE_PRIVATE)

    fun load(): LockConfig {
        val pkgs = prefs.getStringSet(LockProtocol.KEY_LOCKED_PACKAGES, emptySet())
            ?.filter { it.isNotBlank() && it != LockProtocol.LOCK_APP_PACKAGE }
            ?.toSet()
            ?: emptySet()
        val minutes = prefs.getInt(
            LockProtocol.KEY_SESSION_MINUTES,
            LockProtocol.DEFAULT_SESSION_MINUTES
        ).coerceIn(LockProtocol.MIN_SESSION_MINUTES, LockProtocol.MAX_SESSION_MINUTES)
        val killOnRecents = prefs.getBoolean(LockProtocol.KEY_KILL_ON_RECENTS_REMOVE, true)
        val selfProtection = prefs.getBoolean(LockProtocol.KEY_SELF_PROTECTION, true)
        val advancedMode = prefs.getBoolean(LockProtocol.KEY_ADVANCED_MODE, false)
        val channel = PushChannel.fromId(
            prefs.getString(LockProtocol.KEY_PUSH_CHANNEL, PushChannel.SERVERCHAN.id)
        )
        val pushPlusToken = prefs.getString(LockProtocol.KEY_PUSHPLUS_TOKEN, "") ?: ""
        val pushPlusFriendToken = prefs.getString(LockProtocol.KEY_PUSHPLUS_FRIEND_TOKEN, "") ?: ""
        val serverChanSendKey = prefs.getString(LockProtocol.KEY_SERVERCHAN_SENDKEY, "") ?: ""

        return LockConfig(
            lockedPackages = pkgs,
            sessionMinutes = minutes,
            killOnRecentsRemove = killOnRecents,
            selfProtectionEnabled = selfProtection,
            advancedModeEnabled = advancedMode,
            pushChannel = channel,
            pushPlusToken = pushPlusToken,
            pushPlusFriendToken = pushPlusFriendToken,
            serverChanSendKey = serverChanSendKey
        )
    }

    fun saveLockedPackages(packages: Set<String>): Boolean {
        val cleaned = LinkedHashSet<String>()
        packages.forEach { pkg ->
            if (pkg.isNotBlank() && pkg != LockProtocol.LOCK_APP_PACKAGE) {
                cleaned.add(pkg)
            }
        }
        return prefs.edit()
            .putStringSet(LockProtocol.KEY_LOCKED_PACKAGES, cleaned)
            .commit()
    }

    fun savePushConfig(
        channel: PushChannel,
        pushPlusToken: String,
        pushPlusFriendToken: String,
        serverChanSendKey: String
    ): Boolean {
        return prefs.edit()
            .putString(LockProtocol.KEY_PUSH_CHANNEL, channel.id)
            .putString(LockProtocol.KEY_PUSHPLUS_TOKEN, pushPlusToken.trim())
            .putString(LockProtocol.KEY_PUSHPLUS_FRIEND_TOKEN, pushPlusFriendToken.trim())
            .putString(LockProtocol.KEY_SERVERCHAN_SENDKEY, serverChanSendKey.trim())
            .commit()
    }

    fun saveLockPolicy(sessionMinutes: Int, killOnRecentsRemove: Boolean): Boolean {
        val clamped = sessionMinutes.coerceIn(
            LockProtocol.MIN_SESSION_MINUTES,
            LockProtocol.MAX_SESSION_MINUTES
        )
        return prefs.edit()
            .putInt(LockProtocol.KEY_SESSION_MINUTES, clamped)
            .putBoolean(LockProtocol.KEY_KILL_ON_RECENTS_REMOVE, killOnRecentsRemove)
            .commit()
    }

    fun setSelfProtectionEnabled(enabled: Boolean): Boolean {
        return prefs.edit()
            .putBoolean(LockProtocol.KEY_SELF_PROTECTION, enabled)
            .commit()
    }

    fun setAdvancedModeEnabled(enabled: Boolean): Boolean {
        return prefs.edit()
            .putBoolean(LockProtocol.KEY_ADVANCED_MODE, enabled)
            .commit()
    }

    fun clearAllLocksForUninstall(): Boolean {
        return prefs.edit()
            .putStringSet(LockProtocol.KEY_LOCKED_PACKAGES, LinkedHashSet())
            .putBoolean(LockProtocol.KEY_SELF_PROTECTION, false)
            .putBoolean(LockProtocol.KEY_ADVANCED_MODE, false)
            .commit()
    }
}
