package com.wxapplock.hook

object HookStatus {
    @Volatile var systemReadyAttached: Boolean = false
    @Volatile var launchHookOk: Boolean = false
    @Volatile var moveTaskHookOk: Boolean = false
    @Volatile var removeTaskHookOk: Boolean = false
    @Volatile var appDiedHookOk: Boolean = false
    @Volatile var antiUninstallHookOk: Boolean = false
    @Volatile var antiClearDataHookOk: Boolean = false
    @Volatile var antiDisableHookOk: Boolean = false
    @Volatile var bridgeRegistered: Boolean = false
    @Volatile var lastError: String = ""

    fun recordError(tag: String, throwable: Throwable) {
        lastError = "$tag: ${throwable.javaClass.simpleName}: ${throwable.message}"
    }
}
