package com.wxapplock.hook

import android.content.Intent
import android.content.pm.ActivityInfo
import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XposedBridge
import de.robv.android.xposed.XposedHelpers

class LaunchInterceptHook(
    private val sessionManager: SessionManager
) {
    fun install(classLoader: ClassLoader) {
        hookActivityStarter(classLoader)
        hookMoveTaskToFront(classLoader)
    }

    private fun hookActivityStarter(classLoader: ClassLoader) {
        runCatching {
            val starterClass = XposedHelpers.findClass(
                "com.android.server.wm.ActivityStarter",
                classLoader
            )
            val hooks = XposedBridge.hookAllMethods(
                starterClass,
                "executeRequest",
                object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam) {
                        val request = param.args.firstOrNull {
                            it != null && it.javaClass.simpleName == "Request"
                        } ?: return

                        val intent = getFieldOrNull(request, "intent") as? Intent
                        val activityInfo = getFieldOrNull(request, "activityInfo") as? ActivityInfo
                        val userId = (getFieldOrNull(request, "userId") as? Int) ?: 0

                        val targetPkg = activityInfo?.packageName
                            ?: intent?.component?.packageName
                            ?: intent?.`package`
                            ?: return

                        if (!sessionManager.shouldIntercept(targetPkg, userId)) {
                            return
                        }

                        XposedBridge.log("$TAG: intercept launch of $targetPkg (u$userId)")
                        // Return START_SUCCESS (0) to silently absorb original launch without launcher error toast
                        param.result = 0
                        sessionManager.launchUnlockScreen(targetPkg, userId, intent)
                    }
                }
            )
            HookStatus.launchHookOk = hooks.isNotEmpty()
            XposedBridge.log("$TAG: hooked ActivityStarter.executeRequest (${hooks.size} methods)")
        }.onFailure {
            HookStatus.launchHookOk = false
            HookStatus.recordError("ActivityStarter", it)
            XposedBridge.log("$TAG: failed to hook ActivityStarter.executeRequest: ${it.message}")
        }
    }

    private fun hookMoveTaskToFront(classLoader: ClassLoader) {
        runCatching {
            val atmsClass = XposedHelpers.findClass(
                "com.android.server.wm.ActivityTaskManagerService",
                classLoader
            )
            val hooks = XposedBridge.hookAllMethods(
                atmsClass,
                "moveTaskToFront",
                object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam) {
                        sessionManager.updateAtmsIfNeeded(param.thisObject)
                        val taskId = extractTaskIdFromArgs(param.args) ?: return
                        val task = findTaskById(param.thisObject, taskId) ?: return
                        val (pkg, userId) = TaskInspector.extractPackageAndUser(task) ?: return

                        if (!sessionManager.shouldIntercept(pkg, userId)) {
                            return
                        }

                        XposedBridge.log("$TAG: intercept moveTaskToFront for $pkg (taskId=$taskId, u$userId)")
                        param.result = null
                        sessionManager.launchUnlockScreen(pkg, userId, null, taskId)
                    }
                }
            )
            HookStatus.moveTaskHookOk = hooks.isNotEmpty()
            XposedBridge.log("$TAG: hooked ATMS.moveTaskToFront (${hooks.size} methods)")
        }.onFailure {
            HookStatus.moveTaskHookOk = false
            HookStatus.recordError("moveTaskToFront", it)
            XposedBridge.log("$TAG: failed to hook ATMS.moveTaskToFront: ${it.message}")
        }
    }

    private fun extractTaskIdFromArgs(args: Array<Any?>): Int? {
        // Signature: (IApplicationThread appThread, String callingPackage, int taskId, int flags, Bundle bOptions)
        // Find the first Int after a String or at index 2
        if (args.size >= 3 && args[2] is Int) {
            return args[2] as Int
        }
        return args.firstOrNull { it is Int } as? Int
    }

    private fun findTaskById(atms: Any, taskId: Int): Any? {
        return runCatching {
            val rootWindowContainer = XposedHelpers.getObjectField(atms, "mRootWindowContainer")
            XposedHelpers.callMethod(rootWindowContainer, "anyTaskForId", taskId)
        }.getOrNull()
    }

    private fun getFieldOrNull(obj: Any, fieldName: String): Any? {
        return runCatching { XposedHelpers.getObjectField(obj, fieldName) }.getOrNull()
    }

    companion object {
        private const val TAG = "WxAppLock"
    }
}
