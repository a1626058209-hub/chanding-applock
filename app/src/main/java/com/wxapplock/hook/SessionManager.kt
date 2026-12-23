package com.wxapplock.hook

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Binder
import android.os.Environment
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import android.os.UserHandle
import com.wxapplock.common.LockProtocol
import de.robv.android.xposed.XposedBridge
import de.robv.android.xposed.XposedHelpers
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

class SessionManager {

    data class SessionKey(val packageName: String, val userId: Int)

    data class UnlockSession(
        val packageName: String,
        val userId: Int,
        val grantedAtElapsed: Long,
        val expireAtElapsed: Long,
        val durationMinutes: Int,
        val sessionId: Long
    )

    @Volatile private var systemContext: Context? = null
    @Volatile private var amsInstance: Any? = null
    @Volatile private var atmsInstance: Any? = null
    @Volatile private var alarmManager: AlarmManager? = null

    @Volatile private var lockedPackages: Set<String> = emptySet()
    @Volatile private var sessionMinutes: Int = LockProtocol.DEFAULT_SESSION_MINUTES
    @Volatile private var killOnRecentsRemove: Boolean = true
    @Volatile private var selfProtectionArmed: Boolean = false
    @Volatile private var advancedModeArmed: Boolean = false
    @Volatile private var selfTamperBypassUntilElapsed: Long = 0L

    private val sessions = ConcurrentHashMap<SessionKey, UnlockSession>()
    private val lastPromptElapsed = ConcurrentHashMap<String, Long>()
    private val pendingLaunchIntents = ConcurrentHashMap<SessionKey, Intent>()
    private val pendingTaskIds = ConcurrentHashMap<SessionKey, Int>()
    private val sessionIdGen = AtomicLong(1L)

    private val workerThread = HandlerThread("WxAppLock-Worker").apply { start() }
    private val workerHandler = Handler(workerThread.looper)

    // Owned directly by system_server (UID 1000) in /data/system/ so boot-time enforcement works
    // immediately without deprecated XSharedPreferences / xposedsharedprefs.
    private val systemStateFile: File by lazy {
        File(File(Environment.getDataDirectory(), "system"), STATE_FILE_NAME)
    }

    private val alarmReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action != LockProtocol.ACTION_SESSION_EXPIRED) return
            val pkg = intent.getStringExtra(LockProtocol.EXTRA_TARGET_PACKAGE) ?: return
            val userId = intent.getIntExtra(LockProtocol.EXTRA_USER_ID, 0)
            val sessionId = intent.getLongExtra(LockProtocol.EXTRA_SESSION_ID, -1L)
            handleSessionExpired(pkg, userId, sessionId)
        }
    }

    private val packageChangeReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val pkg = intent.data?.schemeSpecificPart ?: return
            if (!isPackageLocked(pkg)) return
            // Never remove uninstalled apps from lockedPackages; revoke any active unlock session so reinstall starts locked
            val uid = intent.getIntExtra(Intent.EXTRA_UID, -1)
            val userId = if (uid >= 0) uid / 100_000 else 0
            revokeSessionOnly(pkg, userId, "package_${intent.action?.substringAfterLast('.') ?: "changed"}")
        }
    }

    fun attachSystemServices(context: Context, ams: Any, atms: Any?) {
        systemContext = context
        amsInstance = ams
        atmsInstance = atms
        alarmManager = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager

        runCatching {
            val filter = IntentFilter(LockProtocol.ACTION_SESSION_EXPIRED)
            context.registerReceiver(alarmReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
        }.onFailure {
            XposedBridge.log("$TAG: failed to register alarmReceiver: ${it.message}")
            HookStatus.recordError("alarmReceiver", it)
        }

        runCatching {
            val pkgFilter = IntentFilter().apply {
                addAction(Intent.ACTION_PACKAGE_REMOVED)
                addAction(Intent.ACTION_PACKAGE_FULLY_REMOVED)
                addAction(Intent.ACTION_PACKAGE_ADDED)
                addAction(Intent.ACTION_PACKAGE_REPLACED)
                addDataScheme("package")
            }
            context.registerReceiver(packageChangeReceiver, pkgFilter, Context.RECEIVER_EXPORTED)
        }.onFailure {
            XposedBridge.log("$TAG: failed to register packageChangeReceiver: ${it.message}")
        }

        reloadConfigFromPrefs()
    }

    fun updateAtmsIfNeeded(atms: Any?) {
        if (atms != null && atmsInstance == null) {
            atmsInstance = atms
        }
    }

    fun getAtms(): Any? = atmsInstance

    fun getSystemContext(): Context? = systemContext

    fun getLockedCount(): Int = lockedPackages.size

    fun getActiveSessionCount(): Int {
        pruneExpiredSessions()
        return sessions.size
    }

    fun isKillOnRecentsRemove(): Boolean = killOnRecentsRemove

    fun reloadConfigFromPrefs() {
        val token = Binder.clearCallingIdentity()
        try {
            val file = systemStateFile
            if (!file.exists() || !file.canRead()) {
                XposedBridge.log("$TAG: no persisted system policy yet at ${file.absolutePath}")
                return
            }
            val raw = file.readText(Charsets.UTF_8)
            val json = JSONObject(raw)
            val pkgs = HashSet<String>()
            val arr = json.optJSONArray("lockedPackages")
            if (arr != null) {
                for (i in 0 until arr.length()) {
                    val p = arr.optString(i, "")
                    if (p.isNotBlank() && p != LockProtocol.LOCK_APP_PACKAGE) {
                        pkgs.add(p)
                    }
                }
            }
            val minutes = json.optInt("sessionMinutes", LockProtocol.DEFAULT_SESSION_MINUTES)
                .coerceIn(LockProtocol.MIN_SESSION_MINUTES, LockProtocol.MAX_SESSION_MINUTES)
            val killOnRecents = json.optBoolean("killOnRecentsRemove", true)
            val selfProtArmed = json.optBoolean("selfProtectionArmed", false)
            val advModeArmed = json.optBoolean("advancedModeArmed", false)

            lockedPackages = pkgs
            sessionMinutes = minutes
            killOnRecentsRemove = killOnRecents
            selfProtectionArmed = selfProtArmed
            advancedModeArmed = advModeArmed
            XposedBridge.log(
                "$TAG: loaded persisted system policy: locked=${pkgs.size}, minutes=$minutes, killOnRecents=$killOnRecents, selfProtArmed=$selfProtArmed, advModeArmed=$advModeArmed"
            )
        } catch (t: Throwable) {
            XposedBridge.log("$TAG: reloadConfigFromPrefs failed: ${t.message}")
        } finally {
            Binder.restoreCallingIdentity(token)
        }
    }

    fun applyConfigUpdate(
        packages: Set<String>?,
        minutes: Int?,
        killOnRecents: Boolean?,
        selfProtArmed: Boolean? = null,
        advModeArmed: Boolean? = null
    ) {
        if (packages != null) {
            lockedPackages = packages.filter { it.isNotBlank() && it != LockProtocol.LOCK_APP_PACKAGE }.toSet()
        }
        if (minutes != null) {
            sessionMinutes = minutes.coerceIn(LockProtocol.MIN_SESSION_MINUTES, LockProtocol.MAX_SESSION_MINUTES)
        }
        if (killOnRecents != null) {
            killOnRecentsRemove = killOnRecents
        }
        if (selfProtArmed != null) {
            selfProtectionArmed = selfProtArmed
        }
        if (advModeArmed != null) {
            advancedModeArmed = advModeArmed
        }
        XposedBridge.log(
            "$TAG: applied IPC config: locked=${lockedPackages.size}, minutes=$sessionMinutes, killOnRecents=$killOnRecentsRemove, selfProtArmed=$selfProtectionArmed, advModeArmed=$advancedModeArmed"
        )
        persistSystemPolicyAsync()
    }

    /**
     * Emergency self-destruct triggered from Advanced Mode:
     * 1) Immediately clears all locked apps, self-protection, and advanced-mode locks in memory
     * 2) Cancels all active timeout alarms and deletes /data/system/wxapplock_policy.json
     * 3) Schedules genuine silent uninstall of com.wxapplock from system_server (UID 1000)
     */
    fun emergencySelfDestruct(): Boolean {
        lockedPackages = emptySet()
        selfProtectionArmed = false
        advancedModeArmed = false
        selfTamperBypassUntilElapsed = SystemClock.elapsedRealtime() + 30 * 60_000L

        for (key in sessions.keys.toList()) {
            sessions.remove(key)
            cancelAlarm(key.packageName, key.userId)
        }
        pendingLaunchIntents.clear()
        pendingTaskIds.clear()

        val ctx = systemContext
        workerHandler.post {
            val token = Binder.clearCallingIdentity()
            try {
                runCatching { systemStateFile.delete() }
                runCatching { File(systemStateFile.parentFile, "${systemStateFile.name}.tmp").delete() }
                XposedBridge.log("$TAG: emergencySelfDestruct cleared policy and state file")
            } finally {
                Binder.restoreCallingIdentity(token)
            }
        }

        if (ctx == null) return false

        workerHandler.postDelayed({
            val token = Binder.clearCallingIdentity()
            try {
                val statusIntent = Intent("com.wxapplock.internal.UNINSTALL_COMPLETE").apply {
                    setPackage(ctx.packageName)
                }
                val pi = PendingIntent.getBroadcast(
                    ctx,
                    0x5758_554E,
                    statusIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
                )
                ctx.packageManager.packageInstaller.uninstall(
                    LockProtocol.LOCK_APP_PACKAGE,
                    pi.intentSender
                )
                XposedBridge.log("$TAG: emergencySelfDestruct requested silent uninstall of ${LockProtocol.LOCK_APP_PACKAGE}")
            } catch (t: Throwable) {
                XposedBridge.log("$TAG: emergencySelfDestruct silent uninstall failed: ${t.message}")
            } finally {
                Binder.restoreCallingIdentity(token)
            }
        }, 350L)

        return true
    }

    fun isAdvancedModeArmed(): Boolean = advancedModeArmed

    private fun persistSystemPolicyAsync() {
        val snapshotPkgs = ArrayList(lockedPackages)
        val snapshotMinutes = sessionMinutes
        val snapshotKill = killOnRecentsRemove
        val snapshotSelfProt = selfProtectionArmed
        val snapshotAdvMode = advancedModeArmed

        workerHandler.post {
            val token = Binder.clearCallingIdentity()
            try {
                val root = JSONObject().apply {
                    put("lockedPackages", JSONArray(snapshotPkgs))
                    put("sessionMinutes", snapshotMinutes)
                    put("killOnRecentsRemove", snapshotKill)
                    put("selfProtectionArmed", snapshotSelfProt)
                    put("advancedModeArmed", snapshotAdvMode)
                }
                val target = systemStateFile
                val tmp = File(target.parentFile, "${target.name}.tmp")
                tmp.writeText(root.toString(), Charsets.UTF_8)
                if (!tmp.renameTo(target)) {
                    target.writeText(root.toString(), Charsets.UTF_8)
                    tmp.delete()
                }
            } catch (t: Throwable) {
                XposedBridge.log("$TAG: persistSystemPolicy failed: ${t.message}")
            } finally {
                Binder.restoreCallingIdentity(token)
            }
        }
    }

    fun shouldBlockSelfTamper(): Boolean {
        if (!selfProtectionArmed) return false
        return SystemClock.elapsedRealtime() >= selfTamperBypassUntilElapsed
    }

    fun grantSelfTamperBypass(minutes: Int = LockProtocol.SELF_BYPASS_DEFAULT_MINUTES): Long {
        val clamped = minutes.coerceIn(1, 30)
        val expireAt = SystemClock.elapsedRealtime() + clamped * 60_000L
        selfTamperBypassUntilElapsed = expireAt
        XposedBridge.log("$TAG: granted self-tamper bypass for ${clamped}m")
        return expireAt
    }

    fun revokeSelfTamperBypass() {
        selfTamperBypassUntilElapsed = 0L
        XposedBridge.log("$TAG: revoked self-tamper bypass")
    }

    fun selfBypassRemainingSeconds(): Long {
        val remMs = selfTamperBypassUntilElapsed - SystemClock.elapsedRealtime()
        return if (remMs > 0L) remMs / 1000L else 0L
    }

    fun launchSelfProtectVerifyScreen(actionLabel: String, userId: Int = 0) {
        val ctx = systemContext ?: return
        val now = SystemClock.elapsedRealtime()
        val key = "__self_protect__"
        val prev = lastPromptElapsed[key] ?: 0L
        if (now - prev < SELF_PROMPT_DEBOUNCE_MS) {
            return
        }
        lastPromptElapsed[key] = now

        val unlockIntent = Intent().apply {
            component = ComponentName(LockProtocol.LOCK_APP_PACKAGE, LockProtocol.UNLOCK_ACTIVITY_CLASS)
            addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP or
                    Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS
            )
            putExtra(LockProtocol.EXTRA_UNLOCK_MODE, LockProtocol.MODE_SELF_PROTECT)
            putExtra(LockProtocol.EXTRA_SELF_ACTION_LABEL, actionLabel)
            putExtra(LockProtocol.EXTRA_TARGET_PACKAGE, LockProtocol.LOCK_APP_PACKAGE)
            putExtra(LockProtocol.EXTRA_USER_ID, userId)
        }

        workerHandler.post {
            val token = Binder.clearCallingIdentity()
            try {
                // Always launch UnlockActivity in primary user 0 so OPPO App Cloner (user 999) works cleanly
                val primaryUser = XposedHelpers.callStaticMethod(
                    UserHandle::class.java,
                    "of",
                    0
                ) as UserHandle
                XposedHelpers.callMethod(ctx, "startActivityAsUser", unlockIntent, primaryUser)
            } catch (t: Throwable) {
                runCatching { ctx.startActivity(unlockIntent) }
            } finally {
                Binder.restoreCallingIdentity(token)
            }
        }
    }

    fun isPackageLocked(packageName: String?): Boolean {
        if (packageName.isNullOrBlank() || packageName == LockProtocol.LOCK_APP_PACKAGE) return false
        if (lockedPackages.contains(packageName)) return true
        if (advancedModeArmed && (packageName == LockProtocol.VIRTUAL_PKG_LSPOSED || PROTECTED_MANAGER_PACKAGES.contains(packageName))) {
            return true
        }
        return false
    }

    fun shouldIntercept(packageName: String?, userId: Int): Boolean {
        if (!isPackageLocked(packageName)) return false
        val pkg = packageName!!
        val key = SessionKey(pkg, userId)
        val session = sessions[key] ?: return true

        val now = SystemClock.elapsedRealtime()
        if (now >= session.expireAtElapsed) {
            // Double safeguard: expired even if alarm had slight delivery jitter
            if (sessions.remove(key, session)) {
                cancelAlarm(pkg, userId)
                workerHandler.post { forceStopPackage(pkg, userId, "expired_on_launch") }
            }
            return true
        }
        return false
    }

    fun grantUnlock(packageName: String, userId: Int, overrideMinutes: Int? = null): UnlockSession {
        val duration = (overrideMinutes ?: sessionMinutes)
            .coerceIn(LockProtocol.MIN_SESSION_MINUTES, LockProtocol.MAX_SESSION_MINUTES)
        val now = SystemClock.elapsedRealtime()
        val expireAt = now + duration * 60_000L
        val sessionId = sessionIdGen.incrementAndGet()
        val session = UnlockSession(
            packageName = packageName,
            userId = userId,
            grantedAtElapsed = now,
            expireAtElapsed = expireAt,
            durationMinutes = duration,
            sessionId = sessionId
        )

        val key = SessionKey(packageName, userId)
        cancelAlarm(packageName, userId)
        sessions[key] = session
        scheduleExpirationAlarm(session)

        XposedBridge.log("$TAG: granted unlock for $packageName (u$userId) for ${duration}m, sessionId=$sessionId")
        return session
    }

    fun revokeAndKill(packageName: String, userId: Int, reason: String, delayKillMs: Long = 0L) {
        val key = SessionKey(packageName, userId)
        val removed = sessions.remove(key)
        cancelAlarm(packageName, userId)
        if (removed != null || isPackageLocked(packageName)) {
            XposedBridge.log("$TAG: revokeAndKill $packageName (u$userId) reason=$reason delay=${delayKillMs}ms")
            if (delayKillMs > 0L) {
                workerHandler.postDelayed({ forceStopPackage(packageName, userId, reason) }, delayKillMs)
            } else {
                workerHandler.post { forceStopPackage(packageName, userId, reason) }
            }
        }
    }

    fun revokeSessionOnly(packageName: String, userId: Int, reason: String) {
        val key = SessionKey(packageName, userId)
        val removed = sessions.remove(key)
        if (removed != null) {
            cancelAlarm(packageName, userId)
            XposedBridge.log("$TAG: revoked session for $packageName (u$userId) reason=$reason")
        }
    }

    fun packActiveSessions(): ArrayList<String> {
        pruneExpiredSessions()
        val now = SystemClock.elapsedRealtime()
        val result = ArrayList<String>()
        sessions.values.sortedBy { it.expireAtElapsed }.forEach { s ->
            val remSec = ((s.expireAtElapsed - now) / 1000L).coerceAtLeast(0L)
            result.add("${s.packageName}|${s.userId}|$remSec|${s.durationMinutes}")
        }
        return result
    }

    fun launchUnlockScreen(
        packageName: String,
        userId: Int,
        originalIntent: Intent?,
        taskId: Int? = null
    ) {
        val ctx = systemContext ?: return
        val sessionKey = SessionKey(packageName, userId)
        if (originalIntent != null) {
            pendingLaunchIntents[sessionKey] = Intent(originalIntent)
        }
        if (taskId != null && taskId >= 0) {
            pendingTaskIds[sessionKey] = taskId
        }

        val now = SystemClock.elapsedRealtime()
        val prev = lastPromptElapsed[packageName] ?: 0L
        if (now - prev < LAUNCH_DEBOUNCE_MS) {
            return
        }
        lastPromptElapsed[packageName] = now

        val unlockIntent = Intent().apply {
            component = ComponentName(LockProtocol.LOCK_APP_PACKAGE, LockProtocol.UNLOCK_ACTIVITY_CLASS)
            addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP or
                    Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS
            )
            putExtra(LockProtocol.EXTRA_TARGET_PACKAGE, packageName)
            putExtra(LockProtocol.EXTRA_USER_ID, userId)
            putExtra(LockProtocol.EXTRA_SESSION_MINUTES, sessionMinutes)
            if (originalIntent != null) {
                putExtra(LockProtocol.EXTRA_ORIGINAL_INTENT, Intent(originalIntent))
            }
        }

        workerHandler.post {
            val token = Binder.clearCallingIdentity()
            try {
                // Always launch UnlockActivity in primary user 0 (handles OPPO App Cloner user 999)
                val primaryUser = XposedHelpers.callStaticMethod(
                    UserHandle::class.java,
                    "of",
                    0
                ) as UserHandle
                XposedHelpers.callMethod(ctx, "startActivityAsUser", unlockIntent, primaryUser)
            } catch (t: Throwable) {
                XposedBridge.log("$TAG: startActivityAsUser(0) failed, falling back to startActivity: ${t.message}")
                runCatching { ctx.startActivity(unlockIntent) }
            } finally {
                Binder.restoreCallingIdentity(token)
            }
        }
    }

    /**
     * Launches the unlocked target app directly from system_server (UID 1000) so ColorOS
     * cross-app associated-launch restrictions and OPPO App Cloner (userId = 999) never block it.
     */
    fun launchUnlockedTarget(packageName: String, userId: Int): Boolean {
        val ctx = systemContext ?: return false
        val key = SessionKey(packageName, userId)
        val savedIntent = pendingLaunchIntents.remove(key)
        val savedTaskId = pendingTaskIds.remove(key)

        workerHandler.post {
            val token = Binder.clearCallingIdentity()
            try {
                // 1) If intercepted from Recents moveTaskToFront, bring that exact task to front first
                if (savedTaskId != null && savedTaskId >= 0) {
                    val moved = runCatching {
                        val am = ctx.getSystemService(Context.ACTIVITY_SERVICE)
                        if (am != null) {
                            XposedHelpers.callMethod(am, "moveTaskToFront", savedTaskId, 0)
                            true
                        } else {
                            false
                        }
                    }.getOrDefault(false)
                    if (moved) {
                        XposedBridge.log("$TAG: moved unlocked task $savedTaskId ($packageName, u$userId) to front")
                        return@post
                    }
                }

                val targetUser = XposedHelpers.callStaticMethod(
                    UserHandle::class.java,
                    "of",
                    userId
                ) as UserHandle

                // 2) For parasitic LSPosed manager (virtual key), always replay the original parasitic intent!
                val isParasiticLsp = packageName == LockProtocol.VIRTUAL_PKG_LSPOSED
                val launcherIntent = if (isParasiticLsp) null else resolveLauncherIntentForUser(ctx, packageName, userId)
                val primaryCandidate = when {
                    isParasiticLsp -> savedIntent?.let { sanitizeLaunchIntent(it) }
                    savedIntent != null && savedIntent.action != Intent.ACTION_MAIN -> sanitizeLaunchIntent(savedIntent)
                    else -> launcherIntent ?: savedIntent?.let { sanitizeLaunchIntent(it) }
                }

                var started = false
                if (primaryCandidate != null) {
                    started = runCatching {
                        XposedHelpers.callMethod(ctx, "startActivityAsUser", primaryCandidate, targetUser)
                        true
                    }.onFailure {
                        XposedBridge.log("$TAG: primary startActivityAsUser failed for $packageName: ${it.message}")
                    }.getOrDefault(false)
                }

                if (!started && launcherIntent != null && launcherIntent !== primaryCandidate) {
                    started = runCatching {
                        XposedHelpers.callMethod(ctx, "startActivityAsUser", launcherIntent, targetUser)
                        true
                    }.onFailure {
                        XposedBridge.log("$TAG: fallback launcher startActivityAsUser failed for $packageName: ${it.message}")
                    }.getOrDefault(false)
                }

                XposedBridge.log("$TAG: launchUnlockedTarget($packageName, u$userId) started=$started")
            } catch (t: Throwable) {
                XposedBridge.log("$TAG: launchUnlockedTarget error for $packageName: ${t.message}")
            } finally {
                Binder.restoreCallingIdentity(token)
            }
        }
        return true
    }

    private fun sanitizeLaunchIntent(raw: Intent): Intent {
        return Intent(raw).apply {
            flags = (flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY.inv()) or
                Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED
        }
    }

    private fun resolveLauncherIntentForUser(ctx: Context, packageName: String, userId: Int): Intent? {
        if (userId == 0) {
            ctx.packageManager.getLaunchIntentForPackage(packageName)?.let { launch ->
                launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
                return launch
            }
        }
        return runCatching {
            val query = Intent(Intent.ACTION_MAIN).apply {
                addCategory(Intent.CATEGORY_LAUNCHER)
                setPackage(packageName)
            }
            @Suppress("UNCHECKED_CAST")
            val resolved = XposedHelpers.callMethod(
                ctx.packageManager,
                "queryIntentActivitiesAsUser",
                query,
                0,
                userId
            ) as? List<android.content.pm.ResolveInfo>
            val actInfo = resolved?.firstOrNull()?.activityInfo ?: return@runCatching null
            Intent(Intent.ACTION_MAIN).apply {
                addCategory(Intent.CATEGORY_LAUNCHER)
                component = ComponentName(actInfo.packageName, actInfo.name)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
            }
        }.getOrNull()
    }

    private fun handleSessionExpired(packageName: String, userId: Int, sessionId: Long) {
        val key = SessionKey(packageName, userId)
        val current = sessions[key]
        if (current == null || current.sessionId != sessionId) {
            return
        }
        if (sessions.remove(key, current)) {
            XposedBridge.log("$TAG: session $sessionId expired for $packageName (u$userId), hard-killing now")
            workerHandler.post {
                forceStopPackage(packageName, userId, "timeout_${current.durationMinutes}m")
            }
        }
    }

    private fun scheduleExpirationAlarm(session: UnlockSession) {
        val am = alarmManager ?: return
        val pi = buildAlarmPendingIntent(session.packageName, session.userId, session.sessionId) ?: return
        val token = Binder.clearCallingIdentity()
        try {
            am.setExactAndAllowWhileIdle(
                AlarmManager.ELAPSED_REALTIME_WAKEUP,
                session.expireAtElapsed,
                pi
            )
        } catch (t: Throwable) {
            XposedBridge.log("$TAG: scheduleExpirationAlarm failed: ${t.message}")
            HookStatus.recordError("alarm", t)
            // Fallback to workerHandler (less accurate in deep sleep, but better than nothing)
            val delay = (session.expireAtElapsed - SystemClock.elapsedRealtime()).coerceAtLeast(1000L)
            workerHandler.postDelayed(
                { handleSessionExpired(session.packageName, session.userId, session.sessionId) },
                delay
            )
        } finally {
            Binder.restoreCallingIdentity(token)
        }
    }

    private fun cancelAlarm(packageName: String, userId: Int) {
        val am = alarmManager ?: return
        val pi = buildAlarmPendingIntent(packageName, userId, 0L) ?: return
        val token = Binder.clearCallingIdentity()
        try {
            am.cancel(pi)
        } catch (_: Throwable) {
        } finally {
            Binder.restoreCallingIdentity(token)
        }
    }

    private fun buildAlarmPendingIntent(packageName: String, userId: Int, sessionId: Long): PendingIntent? {
        val ctx = systemContext ?: return null
        val intent = Intent(LockProtocol.ACTION_SESSION_EXPIRED).apply {
            setPackage(ctx.packageName)
            putExtra(LockProtocol.EXTRA_TARGET_PACKAGE, packageName)
            putExtra(LockProtocol.EXTRA_USER_ID, userId)
            putExtra(LockProtocol.EXTRA_SESSION_ID, sessionId)
        }
        val requestCode = ((packageName.hashCode() * 31) + userId) and 0x7FFFFFFF
        return PendingIntent.getBroadcast(
            ctx,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun pruneExpiredSessions() {
        val now = SystemClock.elapsedRealtime()
        val iter = sessions.entries.iterator()
        while (iter.hasNext()) {
            val entry = iter.next()
            if (now >= entry.value.expireAtElapsed) {
                val s = entry.value
                iter.remove()
                cancelAlarm(s.packageName, s.userId)
                workerHandler.post { forceStopPackage(s.packageName, s.userId, "pruned_expired") }
            }
        }
    }

    fun forceStopPackage(packageName: String, userId: Int, reason: String) {
        if (packageName == LockProtocol.VIRTUAL_PKG_LSPOSED) return
        val ams = amsInstance ?: return
        val token = Binder.clearCallingIdentity()
        try {
            XposedHelpers.callMethod(ams, "forceStopPackage", packageName, userId)
            XposedBridge.log("$TAG: forceStopPackage($packageName, u$userId) ok [$reason]")
        } catch (t: Throwable) {
            // Fallback: try ActivityManager.forceStopPackageAsUser on systemContext
            XposedBridge.log("$TAG: AMS.forceStopPackage failed (${t.message}), trying fallback")
            runCatching {
                val am = systemContext?.getSystemService(Context.ACTIVITY_SERVICE)
                if (am != null) {
                    XposedHelpers.callMethod(am, "forceStopPackageAsUser", packageName, userId)
                }
            }.onFailure { fallbackErr ->
                XposedBridge.log("$TAG: forceStop fallback failed: ${fallbackErr.message}")
                HookStatus.recordError("forceStop", fallbackErr)
            }
        } finally {
            Binder.restoreCallingIdentity(token)
        }
    }

    companion object {
        private const val TAG = "WxAppLock"
        private const val STATE_FILE_NAME = "wxapplock_policy.json"
        private const val LAUNCH_DEBOUNCE_MS = 650L
        private const val SELF_PROMPT_DEBOUNCE_MS = 1_500L

        val PROTECTED_MANAGER_PACKAGES: Set<String> = setOf(
            "org.lsposed.manager",
            "io.github.lsposed.manager",
            "com.topjohnwu.magisk",
            "me.weishu.kernelsu",
            "com.rifsxd.ksunext",
            "me.bmax.apatch",
            "me.garfieldhan.sukisu.ultra",
            "com.sukisu.ultra"
        )
    }
}
