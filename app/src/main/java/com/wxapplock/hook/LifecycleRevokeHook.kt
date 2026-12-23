package com.wxapplock.hook

import android.content.ComponentName
import android.content.Intent
import android.content.pm.ApplicationInfo
import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XposedBridge
import de.robv.android.xposed.XposedHelpers

object TaskInspector {
    fun extractPackageAndUser(task: Any): Pair<String, Int>? {
        val realActivity = runCatching {
            XposedHelpers.getObjectField(task, "realActivity") as? ComponentName
        }.getOrNull()
        val origActivity = runCatching {
            XposedHelpers.getObjectField(task, "origActivity") as? ComponentName
        }.getOrNull()
        val baseIntent = runCatching {
            XposedHelpers.callMethod(task, "getBaseIntent") as? Intent
        }.getOrNull() ?: runCatching {
            XposedHelpers.getObjectField(task, "intent") as? Intent
        }.getOrNull()

        val pkg = realActivity?.packageName
            ?: origActivity?.packageName
            ?: baseIntent?.component?.packageName
            ?: baseIntent?.`package`
            ?: return null

        val userId = runCatching {
            XposedHelpers.getIntField(task, "mUserId")
        }.getOrDefault(0)

        return pkg to userId
    }
}

class LifecycleRevokeHook(
    private val sessionManager: SessionManager
) {
    fun install(classLoader: ClassLoader) {
        var removeTaskOk = false
        if (hookSupervisorRemoveTask(classLoader)) removeTaskOk = true
        if (hookAtmsRemoveTask(classLoader)) removeTaskOk = true
        HookStatus.removeTaskHookOk = removeTaskOk

        hookAppDiedLocked(classLoader)
    }

    private fun hookSupervisorRemoveTask(classLoader: ClassLoader): Boolean {
        return runCatching {
            val supervisorClass = XposedHelpers.findClass(
                "com.android.server.wm.ActivityTaskSupervisor",
                classLoader
            )
            val hooks = XposedBridge.hookAllMethods(
                supervisorClass,
                "removeTask",
                object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam) {
                        val task = param.args.firstOrNull {
                            it != null && it.javaClass.simpleName == "Task"
                        } ?: return

                        // Standard signature: removeTask(Task task, boolean killProcess, boolean removeFromRecents, String reason, ...)
                        val booleans = param.args.filterIsInstance<Boolean>()
                        val removeFromRecents = if (booleans.size >= 2) booleans[1] else true
                        if (!removeFromRecents) return

                        val (pkg, userId) = TaskInspector.extractPackageAndUser(task) ?: return
                        if (!sessionManager.isPackageLocked(pkg)) return

                        if (sessionManager.isKillOnRecentsRemove()) {
                            sessionManager.revokeAndKill(
                                packageName = pkg,
                                userId = userId,
                                reason = "recents_removed",
                                delayKillMs = 180L
                            )
                        } else {
                            sessionManager.revokeSessionOnly(pkg, userId, "recents_removed")
                        }
                    }
                }
            )
            XposedBridge.log("$TAG: hooked ActivityTaskSupervisor.removeTask (${hooks.size} methods)")
            hooks.isNotEmpty()
        }.onFailure {
            HookStatus.recordError("Supervisor.removeTask", it)
            XposedBridge.log("$TAG: failed to hook ActivityTaskSupervisor.removeTask: ${it.message}")
        }.getOrDefault(false)
    }

    private fun hookAtmsRemoveTask(classLoader: ClassLoader): Boolean {
        return runCatching {
            val atmsClass = XposedHelpers.findClass(
                "com.android.server.wm.ActivityTaskManagerService",
                classLoader
            )
            val hooks = XposedBridge.hookAllMethods(
                atmsClass,
                "removeTask",
                object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam) {
                        val taskId = param.args.firstOrNull { it is Int } as? Int ?: return
                        val rootWindowContainer = runCatching {
                            XposedHelpers.getObjectField(param.thisObject, "mRootWindowContainer")
                        }.getOrNull() ?: return
                        val task = runCatching {
                            XposedHelpers.callMethod(rootWindowContainer, "anyTaskForId", taskId)
                        }.getOrNull() ?: return

                        val (pkg, userId) = TaskInspector.extractPackageAndUser(task) ?: return
                        if (!sessionManager.isPackageLocked(pkg)) return

                        if (sessionManager.isKillOnRecentsRemove()) {
                            sessionManager.revokeAndKill(
                                packageName = pkg,
                                userId = userId,
                                reason = "atms_removeTask",
                                delayKillMs = 180L
                            )
                        } else {
                            sessionManager.revokeSessionOnly(pkg, userId, "atms_removeTask")
                        }
                    }
                }
            )
            XposedBridge.log("$TAG: hooked ATMS.removeTask (${hooks.size} methods)")
            hooks.isNotEmpty()
        }.onFailure {
            HookStatus.recordError("ATMS.removeTask", it)
            XposedBridge.log("$TAG: failed to hook ATMS.removeTask: ${it.message}")
        }.getOrDefault(false)
    }

    private fun hookAppDiedLocked(classLoader: ClassLoader) {
        runCatching {
            val amsClass = XposedHelpers.findClass(
                "com.android.server.am.ActivityManagerService",
                classLoader
            )
            val hooks = XposedBridge.hookAllMethods(
                amsClass,
                "appDiedLocked",
                object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam) {
                        val processRecord = param.args.firstOrNull {
                            it != null && it.javaClass.simpleName == "ProcessRecord"
                        } ?: return

                        val processName = runCatching {
                            XposedHelpers.getObjectField(processRecord, "processName") as? String
                        }.getOrNull() ?: return
                        val appInfo = runCatching {
                            XposedHelpers.getObjectField(processRecord, "info") as? ApplicationInfo
                        }.getOrNull() ?: return
                        val pkg = appInfo.packageName ?: return

                        // Only revoke when the main process dies, ignoring auxiliary sub-processes (e.g. :push, :webview)
                        if (processName != pkg) return
                        if (!sessionManager.isPackageLocked(pkg)) return

                        val userId = runCatching {
                            XposedHelpers.getIntField(processRecord, "userId")
                        }.getOrDefault(0)

                        sessionManager.revokeSessionOnly(pkg, userId, "main_process_died")
                    }
                }
            )
            HookStatus.appDiedHookOk = hooks.isNotEmpty()
            XposedBridge.log("$TAG: hooked AMS.appDiedLocked (${hooks.size} methods)")
        }.onFailure {
            HookStatus.appDiedHookOk = false
            HookStatus.recordError("AMS.appDiedLocked", it)
            XposedBridge.log("$TAG: failed to hook AMS.appDiedLocked: ${it.message}")
        }
    }

    companion object {
        private const val TAG = "WxAppLock"
    }
}
