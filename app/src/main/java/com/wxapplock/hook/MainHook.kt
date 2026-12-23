package com.wxapplock.hook

import android.content.Context
import de.robv.android.xposed.IXposedHookLoadPackage
import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XposedBridge
import de.robv.android.xposed.XposedHelpers
import de.robv.android.xposed.callbacks.XC_LoadPackage
import java.util.concurrent.atomic.AtomicBoolean

class MainHook : IXposedHookLoadPackage {

    private val initialized = AtomicBoolean(false)
    private val sessionManager = SessionManager()
    private val bridgeReceiver = SystemBridgeReceiver(sessionManager)

    override fun handleLoadPackage(lpparam: XC_LoadPackage.LoadPackageParam) {
        if (lpparam.packageName != "android") return

        XposedBridge.log("$TAG: loading hooks into system_server")

        hookSystemReady(lpparam.classLoader)
        LaunchInterceptHook(sessionManager).install(lpparam.classLoader)
        LifecycleRevokeHook(sessionManager).install(lpparam.classLoader)
        SelfProtectionHook(sessionManager).install(lpparam.classLoader)
    }

    private fun hookSystemReady(classLoader: ClassLoader) {
        runCatching {
            val amsClass = XposedHelpers.findClass(
                "com.android.server.am.ActivityManagerService",
                classLoader
            )
            XposedBridge.hookAllMethods(
                amsClass,
                "systemReady",
                object : XC_MethodHook() {
                    override fun afterHookedMethod(param: MethodHookParam) {
                        if (!initialized.compareAndSet(false, true)) return

                        val ams = param.thisObject
                        val context = runCatching {
                            XposedHelpers.getObjectField(ams, "mContext") as? Context
                        }.getOrNull()
                        val atms = runCatching {
                            XposedHelpers.getObjectField(ams, "mActivityTaskManager")
                        }.getOrNull()

                        if (context == null) {
                            XposedBridge.log("$TAG: mContext was null in AMS.systemReady")
                            return
                        }

                        sessionManager.attachSystemServices(context, ams, atms)
                        bridgeReceiver.register(context)
                        HookStatus.systemReadyAttached = true
                        XposedBridge.log("$TAG: systemReady attached successfully")
                    }
                }
            )
        }.onFailure {
            HookStatus.recordError("AMS.systemReady", it)
            XposedBridge.log("$TAG: failed to hook AMS.systemReady: ${it.message}")
        }
    }

    companion object {
        private const val TAG = "WxAppLock"
    }
}
