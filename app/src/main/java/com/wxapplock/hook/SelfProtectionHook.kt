package com.wxapplock.hook

import android.content.Intent
import android.content.IntentSender
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.content.pm.VersionedPackage
import com.wxapplock.common.LockProtocol
import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XposedBridge
import de.robv.android.xposed.XposedHelpers

class SelfProtectionHook(
    private val sessionManager: SessionManager
) {
    fun install(classLoader: ClassLoader) {
        var uninstallOk = false
        if (hookPackageInstallerUninstall(classLoader)) uninstallOk = true
        if (hookDeletePackageHelper(classLoader)) uninstallOk = true
        HookStatus.antiUninstallHookOk = uninstallOk

        HookStatus.antiClearDataHookOk = hookClearApplicationUserData(classLoader)
        HookStatus.antiDisableHookOk = hookSetApplicationEnabledSetting(classLoader)
    }

    private fun hookPackageInstallerUninstall(classLoader: ClassLoader): Boolean {
        return runCatching {
            val cls = XposedHelpers.findClass(
                "com.android.server.pm.PackageInstallerService",
                classLoader
            )
            var count = 0
            for (methodName in listOf("uninstall", "uninstallExistingPackage")) {
                val hooks = XposedBridge.hookAllMethods(
                    cls,
                    methodName,
                    object : XC_MethodHook() {
                        override fun beforeHookedMethod(param: MethodHookParam) {
                            val pkg = extractPackageFromUninstallArgs(param.args) ?: return
                            if (pkg != LockProtocol.LOCK_APP_PACKAGE) return
                            if (!sessionManager.shouldBlockSelfTamper()) return

                            XposedBridge.log("$TAG: blocked PackageInstallerService.$methodName for $pkg")
                            notifyUninstallBlocked(param.args, pkg)
                            param.result = null
                            sessionManager.launchSelfProtectVerifyScreen("卸载「禅定」", extractUserId(param.args))
                        }
                    }
                )
                count += hooks.size
            }
            XposedBridge.log("$TAG: hooked PackageInstallerService uninstall ($count methods)")
            count > 0
        }.onFailure {
            HookStatus.recordError("PackageInstaller.uninstall", it)
            XposedBridge.log("$TAG: failed to hook PackageInstallerService uninstall: ${it.message}")
        }.getOrDefault(false)
    }

    private fun hookDeletePackageHelper(classLoader: ClassLoader): Boolean {
        return runCatching {
            val cls = XposedHelpers.findClass(
                "com.android.server.pm.DeletePackageHelper",
                classLoader
            )
            val hooks = XposedBridge.hookAllMethods(
                cls,
                "deletePackageVersionedInternal",
                object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam) {
                        val pkg = extractPackageFromUninstallArgs(param.args) ?: return
                        if (pkg != LockProtocol.LOCK_APP_PACKAGE) return
                        if (!sessionManager.shouldBlockSelfTamper()) return

                        XposedBridge.log("$TAG: blocked DeletePackageHelper.deletePackageVersionedInternal for $pkg")
                        notifyDeleteObserverBlocked(param.args, pkg)
                        param.result = null
                        sessionManager.launchSelfProtectVerifyScreen("卸载「禅定」", extractUserId(param.args))
                    }
                }
            )
            XposedBridge.log("$TAG: hooked DeletePackageHelper (${hooks.size} methods)")
            hooks.isNotEmpty()
        }.onFailure {
            XposedBridge.log("$TAG: DeletePackageHelper hook skipped/failed: ${it.message}")
        }.getOrDefault(false)
    }

    private fun hookClearApplicationUserData(classLoader: ClassLoader): Boolean {
        return runCatching {
            val amsClass = XposedHelpers.findClass(
                "com.android.server.am.ActivityManagerService",
                classLoader
            )
            val hooks = XposedBridge.hookAllMethods(
                amsClass,
                "clearApplicationUserData",
                object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam) {
                        val pkg = param.args.firstOrNull { it is String } as? String ?: return
                        if (pkg != LockProtocol.LOCK_APP_PACKAGE) return
                        if (!sessionManager.shouldBlockSelfTamper()) return

                        XposedBridge.log("$TAG: blocked AMS.clearApplicationUserData for $pkg")
                        // Notify IPackageDataObserver so Settings UI does not hang
                        param.args.firstOrNull { arg ->
                            arg != null && arg.javaClass.interfaces.any { it.simpleName == "IPackageDataObserver" } ||
                                (arg != null && arg.javaClass.name.contains("IPackageDataObserver"))
                        }?.let { observer ->
                            runCatching {
                                XposedHelpers.callMethod(observer, "onRemoveCompleted", pkg, false)
                            }
                        }
                        param.result = false
                        sessionManager.launchSelfProtectVerifyScreen("清除「禅定」数据", extractUserId(param.args))
                    }
                }
            )
            XposedBridge.log("$TAG: hooked AMS.clearApplicationUserData (${hooks.size} methods)")
            hooks.isNotEmpty()
        }.onFailure {
            HookStatus.recordError("AMS.clearData", it)
            XposedBridge.log("$TAG: failed to hook AMS.clearApplicationUserData: ${it.message}")
        }.getOrDefault(false)
    }

    private fun hookSetApplicationEnabledSetting(classLoader: ClassLoader): Boolean {
        var total = 0
        val candidateClasses = listOf(
            "com.android.server.pm.PackageManagerService\$IPackageManagerImpl",
            "com.android.server.pm.IPackageManagerBase",
            "com.android.server.pm.PackageManagerService"
        )
        for (className in candidateClasses) {
            runCatching {
                val cls = XposedHelpers.findClass(className, classLoader)
                val hooks = XposedBridge.hookAllMethods(
                    cls,
                    "setApplicationEnabledSetting",
                    object : XC_MethodHook() {
                        override fun beforeHookedMethod(param: MethodHookParam) {
                            if (param.args.size < 2) return
                            val pkg = param.args[0] as? String ?: return
                            val newState = param.args[1] as? Int ?: return
                            if (pkg != LockProtocol.LOCK_APP_PACKAGE) return
                            val isDisabling = newState == PackageManager.COMPONENT_ENABLED_STATE_DISABLED ||
                                newState == PackageManager.COMPONENT_ENABLED_STATE_DISABLED_USER ||
                                newState == PackageManager.COMPONENT_ENABLED_STATE_DISABLED_UNTIL_USED
                            if (!isDisabling) return
                            if (!sessionManager.shouldBlockSelfTamper()) return

                            val userId = (param.args.getOrNull(3) as? Int)?.takeIf { it in 0..999 }
                                ?: extractUserId(param.args)
                            XposedBridge.log("$TAG: blocked $className.setApplicationEnabledSetting($pkg, state=$newState, u$userId)")
                            param.result = null
                            sessionManager.launchSelfProtectVerifyScreen("停用「禅定」", userId)
                        }
                    }
                )
                total += hooks.size
                if (hooks.isNotEmpty()) {
                    XposedBridge.log("$TAG: hooked $className.setApplicationEnabledSetting (${hooks.size} methods)")
                }
            }.onFailure {
                XposedBridge.log("$TAG: $className.setApplicationEnabledSetting skipped: ${it.message}")
            }
        }
        return total > 0
    }

    private fun extractPackageFromUninstallArgs(args: Array<Any?>): String? {
        for (arg in args) {
            if (arg is VersionedPackage) {
                return arg.packageName
            }
        }
        return args.firstOrNull { it is String } as? String
    }

    private fun extractUserId(args: Array<Any?>): Int {
        // userId is normally the last Int argument (e.g. 0)
        val ints = args.filterIsInstance<Int>()
        return ints.lastOrNull()?.takeIf { it in 0..999 } ?: 0
    }

    private fun notifyUninstallBlocked(args: Array<Any?>, pkg: String) {
        val ctx = sessionManager.getSystemContext() ?: return
        val sender = args.firstOrNull { it is IntentSender } as? IntentSender ?: return
        val fillIn = Intent().apply {
            putExtra(PackageInstaller.EXTRA_PACKAGE_NAME, pkg)
            putExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE_BLOCKED)
            putExtra(
                PackageInstaller.EXTRA_STATUS_MESSAGE,
                "已启用「禅定」防卸载保护，请先通过监督人微信验证码授权"
            )
        }
        runCatching {
            sender.sendIntent(ctx, 0, fillIn, null, null)
        }
    }

    private fun notifyDeleteObserverBlocked(args: Array<Any?>, pkg: String) {
        val observer = args.firstOrNull { arg ->
            arg != null && arg.javaClass.name.contains("IPackageDeleteObserver")
        } ?: return
        runCatching {
            XposedHelpers.callMethod(
                observer,
                "onPackageDeleted",
                pkg,
                -1, // DELETE_FAILED_INTERNAL_ERROR
                "Blocked by WxAppLock self-protection"
            )
        }
    }

    companion object {
        private const val TAG = "WxAppLock"
    }
}
