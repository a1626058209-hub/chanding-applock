# Keep LSPosed / Xposed entry point, hooks, and IPC protocol intact
-keep class com.wxapplock.hook.** { *; }
-keep class com.wxapplock.common.** { *; }
-keep class com.kyant.backdrop.** { *; }
-keep class com.kyant.shapes.** { *; }
-dontwarn de.robv.android.xposed.**

# Keep Android components referenced via manifest or reflection
-keep class com.wxapplock.data.BootCheckReceiver { *; }
-keep class com.wxapplock.ui.MainActivity { *; }
-keep class com.wxapplock.ui.UnlockActivity { *; }
