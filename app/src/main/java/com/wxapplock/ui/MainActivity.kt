package com.wxapplock.ui

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.drawable.toBitmap
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberCombinedBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.blur
import com.kyant.backdrop.effects.lens
import com.kyant.backdrop.effects.vibrancy
import com.kyant.backdrop.highlight.Highlight
import com.kyant.backdrop.shadow.Shadow
import com.wxapplock.common.ActiveSessionInfo
import com.wxapplock.common.BridgeStatus
import com.wxapplock.common.LockProtocol
import com.wxapplock.data.InstallIdentityStore
import com.wxapplock.data.InstalledAppItem
import com.wxapplock.data.InstalledAppsRepository
import com.wxapplock.data.LockConfig
import com.wxapplock.data.LockConfigStore
import com.wxapplock.data.OfflineAlertChecker
import com.wxapplock.data.OtpManager
import com.wxapplock.data.PushMessage
import com.wxapplock.data.PushResult
import com.wxapplock.data.SystemBridgeClient
import com.wxapplock.data.WeChatPushClient
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        OtpManager.shared.attachStorage(this)
        setContent {
            WxAppLockTheme {
                MainRoot()
            }
        }
    }
}

@Composable
private fun MainRoot() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val configStore = remember { LockConfigStore(context) }
    val identityStore = remember { InstallIdentityStore(context) }

    var selectedTab by remember { mutableIntStateOf(0) }
    var config by remember { mutableStateOf(configStore.load()) }
    var identity by remember { mutableStateOf(identityStore.getOrCreateIdentity()) }
    var lastOfflineAlertTime by remember { mutableStateOf(identityStore.getLastOfflineAlertTime()) }
    var bridgeStatus by remember { mutableStateOf(BridgeStatus()) }
    var bridgeChecked by remember { mutableStateOf(false) }
    var activeSessions by remember { mutableStateOf<List<ActiveSessionInfo>>(emptyList()) }
    val cachedInitial = remember { InstalledAppsRepository.getCachedOrNull() }
    var installedApps by remember { mutableStateOf(cachedInitial ?: emptyList()) }
    var appsLoaded by remember { mutableStateOf(cachedInitial != null) }
    var showDiagnostics by remember { mutableStateOf(false) }

    var pendingDisableApp by remember { mutableStateOf<InstalledAppItem?>(null) }
    var unconfiguredDisableApp by remember { mutableStateOf<InstalledAppItem?>(null) }
    var pendingSupervisorAction by remember { mutableStateOf<Pair<String, () -> Unit>?>(null) }

    suspend fun refreshBridgeAndSessions() {
        val status = SystemBridgeClient.ping(context)
        bridgeStatus = status
        bridgeChecked = true
        if (status.active) {
            identityStore.markModuleEverActive()
            SystemBridgeClient.syncConfig(context, configStore.load())
            activeSessions = SystemBridgeClient.getActiveSessions(context)
        } else {
            activeSessions = emptyList()
            val alerted = OfflineAlertChecker.checkAndNotifyIfModuleDisabled(
                context = context,
                triggerSource = "打开禅定自检",
                retryCount = 1
            )
            if (alerted) {
                lastOfflineAlertTime = identityStore.getLastOfflineAlertTime()
                identity = identityStore.getOrCreateIdentity()
            }
        }
    }

    LaunchedEffect(Unit) {
        launch {
            installedApps = InstalledAppsRepository.loadLaunchableApps(context)
            appsLoaded = true
        }
        refreshBridgeAndSessions()
    }

    LaunchedEffect(bridgeStatus.active, selectedTab) {
        if (!bridgeStatus.active) return@LaunchedEffect
        while (true) {
            delay(1_000L)
            if (selectedTab == 0) {
                activeSessions = SystemBridgeClient.getActiveSessions(context)
            } else if (bridgeStatus.selfBypassRemainingSeconds > 0L) {
                bridgeStatus = SystemBridgeClient.ping(context)
            }
        }
    }

    fun updateAndSync(block: () -> Unit) {
        block()
        val updated = configStore.load()
        config = updated
        scope.launch {
            SystemBridgeClient.syncConfig(context, updated)
            bridgeStatus = SystemBridgeClient.ping(context)
        }
    }

    LiquidGlassStage { bgBackdrop ->
        val contentBackdrop = rememberLayerBackdrop()
        val floatingBackdrop = rememberCombinedBackdrop(bgBackdrop, contentBackdrop)

        Box(modifier = Modifier.fillMaxSize()) {
            // Scrollable content recorded into contentBackdrop so BOTH the floating Top Glass Bar
            // and the floating LiquidBottomTabs bar refract live scrolling cards & icons!
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .layerBackdrop(contentBackdrop)
            ) {
                if (selectedTab == 0) {
                    AppsTab(
                        config = config,
                        fingerprint = identity.fingerprint,
                        bridgeStatus = bridgeStatus,
                        bridgeChecked = bridgeChecked,
                        activeSessions = activeSessions,
                        installedApps = installedApps,
                        appsLoaded = appsLoaded,
                        showDiagnostics = showDiagnostics,
                        onToggleDiagnostics = { showDiagnostics = !showDiagnostics },
                        onKillNow = { session ->
                            scope.launch {
                                SystemBridgeClient.revokeAndKill(context, session.packageName, session.userId)
                                activeSessions = SystemBridgeClient.getActiveSessions(context)
                            }
                        },
                        onToggleAppLock = { app, locked ->
                            if (locked) {
                                updateAndSync {
                                    val next = config.lockedPackages.toMutableSet()
                                    next.add(app.packageName)
                                    configStore.saveLockedPackages(next)
                                }
                            } else {
                                if (config.isPushConfigured) {
                                    pendingDisableApp = app
                                } else {
                                    unconfiguredDisableApp = app
                                }
                            }
                        }
                    )
                } else {
                    SettingsScreen(
                        config = config,
                        identity = identity,
                        lastOfflineAlertTime = lastOfflineAlertTime,
                        identityStore = identityStore,
                        bridgeStatus = bridgeStatus,
                        onRequireSupervisorAuth = { label, action ->
                            pendingSupervisorAction = label to action
                        },
                        onSavePushConfig = { channel, pushPlusToken, pushPlusFriendToken, serverChanSendKey ->
                            val wasConfigured = config.isPushConfigured
                            val previousSignature = config.bindingSignature
                            updateAndSync {
                                configStore.savePushConfig(
                                    channel = channel,
                                    pushPlusToken = pushPlusToken,
                                    pushPlusFriendToken = pushPlusFriendToken,
                                    serverChanSendKey = serverChanSendKey
                                )
                                val updatedCfg = configStore.load()
                                identityStore.clearBindingIfUidChanged(updatedCfg.bindingSignature)
                                if (updatedCfg.isPushConfigured &&
                                    (!wasConfigured || updatedCfg.bindingSignature != previousSignature)
                                ) {
                                    val meta = identityStore.nextSignedMeta("init_bind:${updatedCfg.pushChannel.id}")
                                    val notice = WeChatPushClient.buildInitBindNoticeMessage(
                                        channel = updatedCfg.pushChannel,
                                        isRebind = wasConfigured,
                                        meta = meta
                                    )
                                    WeChatPushClient.sendAsyncInBackground(updatedCfg, notice)
                                }
                                identity = identityStore.getOrCreateIdentity()
                            }
                        },
                        onBindingVerified = { signature ->
                            identityStore.markBindingVerified(signature)
                            identity = identityStore.getOrCreateIdentity()
                        },
                        onSaveDeviceAlias = { alias ->
                            identityStore.saveDeviceAlias(alias)
                            identity = identityStore.getOrCreateIdentity()
                        },
                        onSavePolicy = { minutes, killOnRecents ->
                            updateAndSync { configStore.saveLockPolicy(minutes, killOnRecents) }
                        },
                        onToggleSelfProtection = { enabled ->
                            updateAndSync { configStore.setSelfProtectionEnabled(enabled) }
                        },
                        onToggleAdvancedMode = { enabled ->
                            updateAndSync { configStore.setAdvancedModeEnabled(enabled) }
                        },
                        onEmergencyForceUninstall = {
                            val currentCfg = configStore.load()
                            if (currentCfg.isPushConfigured) {
                                val meta = identityStore.nextSignedMeta("emergency_force_uninstall")
                                val alert = WeChatPushClient.buildEmergencyForceUninstallAlertMessage(
                                    lockedCount = currentCfg.lockedPackages.size,
                                    meta = meta
                                )
                                withTimeoutOrNull(6_000L) {
                                    WeChatPushClient.send(currentCfg, alert)
                                }
                            }
                            configStore.clearAllLocksForUninstall()
                            config = configStore.load()

                            val res = SystemBridgeClient.emergencySelfDestruct(context)
                            if (res.ok && res.uninstalledBySystem) {
                                // Wait briefly for system_server silent uninstall; if ROM blocks silent uninstall,
                                // open the native system uninstall dialog with all locks already cleared.
                                delay(2_500L)
                            }
                            val fallbackIntent = Intent(
                                Intent.ACTION_DELETE,
                                Uri.parse("package:${LockProtocol.LOCK_APP_PACKAGE}")
                            ).apply {
                                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            }
                            runCatching { context.startActivity(fallbackIntent) }
                        },
                        onGrantSelfBypass = {
                            scope.launch {
                                SystemBridgeClient.grantSelfTamperBypass(
                                    context,
                                    LockProtocol.SELF_BYPASS_DEFAULT_MINUTES
                                )
                                bridgeStatus = SystemBridgeClient.ping(context)
                            }
                        },
                        onRevokeSelfBypass = {
                            scope.launch {
                                SystemBridgeClient.revokeSelfTamperBypass(context)
                                bridgeStatus = SystemBridgeClient.ping(context)
                            }
                        }
                    )
                }
            }

            // Floating Liquid Glass Top Header (refracts scrolling cards gliding underneath!)
            Row(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    modifier = Modifier
                        .drawBackdrop(
                            backdrop = floatingBackdrop,
                            shape = { RoundedCornerShape(50) },
                            effects = {
                                vibrancy()
                                blur(6.dp.toPx())
                                lens(
                                    refractionHeight = 14.dp.toPx(),
                                    refractionAmount = 22.dp.toPx(),
                                    depthEffect = true,
                                    chromaticAberration = true
                                )
                            },
                            highlight = { Highlight.Default },
                            shadow = { Shadow.Default },
                            onDrawSurface = { drawRect(Color(0xFFFAFAFA).copy(alpha = 0.56f)) }
                        )
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    ZenLogoMark(size = 28.dp)
                    Spacer(modifier = Modifier.width(10.dp))
                    Column {
                        Text(
                            text = if (selectedTab == 0) "禅定" else "配置",
                            fontSize = 17.sp,
                            fontWeight = FontWeight.Bold,
                            color = ZenInk
                        )
                        Text(
                            text = if (selectedTab == 0) "静心守戒 · 微信远程守护" else "微信绑定与防绕过规则",
                            style = MaterialTheme.typography.labelSmall,
                            color = ZenSecondary
                        )
                    }
                }

                Box(
                    modifier = Modifier
                        .size(46.dp)
                        .drawBackdrop(
                            backdrop = floatingBackdrop,
                            shape = { CircleShape },
                            effects = {
                                vibrancy()
                                blur(6.dp.toPx())
                                lens(
                                    refractionHeight = 12.dp.toPx(),
                                    refractionAmount = 20.dp.toPx(),
                                    depthEffect = true,
                                    chromaticAberration = true
                                )
                            },
                            highlight = { Highlight.Default },
                            shadow = { Shadow.Default },
                            onDrawSurface = { drawRect(Color(0xFFFAFAFA).copy(alpha = 0.56f)) }
                        )
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = { scope.launch { refreshBridgeAndSessions() } }
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.Refresh,
                        contentDescription = "刷新状态",
                        tint = ZenEmerald,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }

            // Floating Draggable Liquid Glass Bottom TabBar
            LiquidBottomTabs(
                selectedTabIndex = { selectedTab },
                onTabSelected = { selectedTab = it },
                backdrop = floatingBackdrop,
                tabsCount = 2,
                accentColor = ZenEmerald,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(horizontal = 36.dp, vertical = 14.dp)
            ) {
                LiquidTabItem(
                    icon = Icons.Default.Lock,
                    label = "守戒",
                    selected = selectedTab == 0,
                    onClick = { selectedTab = 0 }
                )
                LiquidTabItem(
                    icon = Icons.Default.Settings,
                    label = "配置",
                    selected = selectedTab == 1,
                    onClick = { selectedTab = 1 }
                )
            }
        }
    }

    if (pendingDisableApp != null) {
        val targetApp = pendingDisableApp!!
        DisableAppLockDialog(
            app = targetApp,
            config = config,
            identityStore = identityStore,
            onDismiss = { pendingDisableApp = null },
            onVerified = {
                pendingDisableApp = null
                identity = identityStore.getOrCreateIdentity()
                updateAndSync {
                    val next = config.lockedPackages.toMutableSet()
                    next.remove(targetApp.packageName)
                    configStore.saveLockedPackages(next)
                }
            }
        )
    }

    if (pendingSupervisorAction != null) {
        val (actionLabel, callback) = pendingSupervisorAction!!
        SupervisorAuthDialog(
            actionLabel = actionLabel,
            config = config,
            identityStore = identityStore,
            onDismiss = { pendingSupervisorAction = null },
            onVerified = {
                pendingSupervisorAction = null
                identity = identityStore.getOrCreateIdentity()
                callback()
            }
        )
    }

    if (unconfiguredDisableApp != null) {
        val targetApp = unconfiguredDisableApp!!
        AlertDialog(
            onDismissRequest = { unconfiguredDisableApp = null },
            containerColor = Color(0xF5FFFFFF),
            shape = RoundedCornerShape(26.dp),
            title = { Text("尚未配置对方微信", fontWeight = FontWeight.Bold, color = ZenInk) },
            text = {
                Text(
                    text = "你还没有在「配置」页填写对方微信推送密钥（PushPlus Token 或 Server酱 SendKey），暂时无法发送验证码。\n\n" +
                        "配置完成后，关闭任何已选中应用的锁定都将强制要求对方微信验证码。",
                    style = MaterialTheme.typography.bodySmall,
                    color = ZenSecondary
                )
            },
            confirmButton = {
                LiquidGlassButton(
                    onClick = {
                        unconfiguredDisableApp = null
                        updateAndSync {
                            val next = config.lockedPackages.toMutableSet()
                            next.remove(targetApp.packageName)
                            configStore.saveLockedPackages(next)
                        }
                    },
                    tint = ZenEmerald,
                    height = 42.dp
                ) {
                    Text("仍然关闭锁定", fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        unconfiguredDisableApp = null
                        selectedTab = 1
                    }
                ) {
                    Text("去配置", color = ZenEmerald)
                }
            }
        )
    }
}

@Composable
private fun AppsTab(
    config: LockConfig,
    fingerprint: String,
    bridgeStatus: BridgeStatus,
    bridgeChecked: Boolean,
    activeSessions: List<ActiveSessionInfo>,
    installedApps: List<InstalledAppItem>,
    appsLoaded: Boolean,
    showDiagnostics: Boolean,
    onToggleDiagnostics: () -> Unit,
    onKillNow: (ActiveSessionInfo) -> Unit,
    onToggleAppLock: (app: InstalledAppItem, locked: Boolean) -> Unit
) {
    val context = LocalContext.current
    var searchQuery by remember { mutableStateOf("") }
    var includeSystemApps by remember { mutableStateOf(false) }

    // Never classify locked apps as "uninstalled" until the installed app list finishes loading;
    // otherwise every launch flashes amber "已卸载 · 重新安装后自动保持锁定" cards!
    val uninstalledLockedApps = remember(appsLoaded, installedApps, config.lockedPackages, searchQuery) {
        if (!appsLoaded) return@remember emptyList()
        val installedSet = installedApps.map { it.packageName }.toSet()
        val q = searchQuery.trim().lowercase()
        config.lockedPackages
            .filter { !installedSet.contains(it) }
            .filter { q.isEmpty() || it.lowercase().contains(q) }
            .sorted()
            .map { pkg -> InstalledAppItem(packageName = pkg, label = pkg, isSystemApp = false) }
    }

    val filteredApps = remember(installedApps, config.lockedPackages, searchQuery, includeSystemApps) {
        val q = searchQuery.trim().lowercase()
        installedApps
            .filter { item ->
                (includeSystemApps || !item.isSystemApp || config.lockedPackages.contains(item.packageName)) &&
                    (q.isEmpty() || item.label.lowercase().contains(q) || item.packageName.lowercase().contains(q))
            }
            .sortedWith(
                compareByDescending<InstalledAppItem> { config.lockedPackages.contains(it.packageName) }
                    .thenBy { it.label.lowercase() }
            )
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 74.dp, bottom = 108.dp),
        verticalArrangement = Arrangement.spacedBy(11.dp)
    ) {
        item {
            StatusCard(
                bridgeStatus = bridgeStatus,
                bridgeChecked = bridgeChecked,
                config = config,
                fingerprint = fingerprint,
                showDiagnostics = showDiagnostics,
                onToggleDiagnostics = onToggleDiagnostics
            )
        }

        if (activeSessions.isNotEmpty()) {
            item {
                LiquidGlassPanel(
                    tint = Color(0xFFF0FDF9),
                    surfaceAlpha = 0.68f,
                    contentPadding = 16.dp
                ) {
                    Text(
                        text = "当前临时放行 · 满时静默强杀",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = ZenEmerald
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    activeSessions.forEachIndexed { idx, session ->
                        val label = remember(session.packageName) {
                            InstalledAppsRepository.getAppLabel(context, session.packageName)
                        }
                        val totalSec = (session.durationMinutes * 60L).coerceAtLeast(1L)
                        val progress = (session.remainingSeconds.toFloat() / totalSec.toFloat()).coerceIn(0f, 1f)
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(label, fontWeight = FontWeight.SemiBold, color = ZenInk)
                                    Text(
                                        text = "剩余 ${formatCountdown(session.remainingSeconds)}",
                                        fontFamily = FontFamily.Monospace,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = ZenEmerald
                                    )
                                }
                                LiquidGlassButton(
                                    onClick = { onKillNow(session) },
                                    tint = ZenCoral,
                                    height = 38.dp
                                ) {
                                    Text("即刻收回", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                                }
                            }
                            LinearProgressIndicator(
                                progress = { progress },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(4.dp)
                                    .clip(RoundedCornerShape(50)),
                                color = ZenEmerald,
                                trackColor = ZenEmeraldSoft
                            )
                        }
                        if (idx < activeSessions.lastIndex) {
                            Spacer(modifier = Modifier.height(10.dp))
                            HorizontalDivider(color = ZenBorder)
                            Spacer(modifier = Modifier.height(10.dp))
                        }
                    }
                }
            }
        }

        item {
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = { Text("搜索应用名称或包名…", color = ZenMuted) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(50),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = ZenEmerald,
                    unfocusedBorderColor = Color(0xEEFFFFFF),
                    focusedContainerColor = Color(0xEBFFFFFF),
                    unfocusedContainerColor = Color(0xD8FFFFFF)
                )
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 10.dp, bottom = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                LiquidGlassChip(
                    text = "已守戒 ${config.lockedPackages.size} 个应用",
                    selected = true,
                    onClick = {}
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = "系统应用",
                        style = MaterialTheme.typography.bodySmall,
                        color = ZenSecondary
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    LiquidToggle(
                        checked = includeSystemApps,
                        onCheckedChange = { includeSystemApps = it }
                    )
                }
            }
        }

        if (!appsLoaded) {
            item {
                LiquidGlassPanel(
                    surfaceAlpha = 0.52f,
                    cornerRadius = 20.dp,
                    contentPadding = 16.dp
                ) {
                    Text(
                        text = "正在加载已安装应用列表…",
                        style = MaterialTheme.typography.bodySmall,
                        color = ZenSecondary
                    )
                }
            }
        }

        items(uninstalledLockedApps, key = { "uninstalled:${it.packageName}" }) { app ->
            AppLockRow(
                app = app,
                isLocked = true,
                isUninstalled = true,
                onToggle = { checked -> onToggleAppLock(app, checked) }
            )
        }

        items(filteredApps, key = { it.packageName }) { app ->
            val isLocked = config.lockedPackages.contains(app.packageName)
            AppLockRow(
                app = app,
                isLocked = isLocked,
                isUninstalled = false,
                onToggle = { checked -> onToggleAppLock(app, checked) }
            )
        }
    }
}

@Composable
private fun StatusCard(
    bridgeStatus: BridgeStatus,
    bridgeChecked: Boolean,
    config: LockConfig,
    fingerprint: String,
    showDiagnostics: Boolean,
    onToggleDiagnostics: () -> Unit
) {
    val allHooksOk = bridgeStatus.active &&
        bridgeStatus.launchHookOk &&
        bridgeStatus.moveTaskHookOk &&
        bridgeStatus.removeTaskHookOk &&
        bridgeStatus.appDiedHookOk &&
        bridgeStatus.antiUninstallHookOk &&
        bridgeStatus.antiClearDataHookOk &&
        bridgeStatus.antiDisableHookOk

    val accent = when {
        !bridgeChecked -> ZenEmerald
        allHooksOk -> ZenEmerald
        else -> ZenAmber
    }

    LiquidGlassPanel(
        tint = if (!bridgeChecked || bridgeStatus.active) Color(0xFFFAFAFA) else Color(0xFFFFF7E6),
        surfaceAlpha = 0.62f,
        cornerRadius = 24.dp,
        contentPadding = 16.dp
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(9.dp)
                        .clip(CircleShape)
                        .background(accent)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = when {
                        !bridgeChecked -> "正在连接系统框架…"
                        allHooksOk -> "系统框架守护中"
                        bridgeStatus.active -> "已激活 · 部分 Hook 异常"
                        else -> "等待 LSPosed 激活"
                    },
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = accent
                )
            }
            LiquidGlassChip(
                text = if (showDiagnostics) "收起诊断" else "7 项诊断",
                selected = showDiagnostics,
                onClick = onToggleDiagnostics
            )
        }

        Spacer(modifier = Modifier.height(10.dp))

        if (!bridgeChecked || bridgeStatus.active) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                MetricTile("已锁", "${config.lockedPackages.size} 项", Modifier.weight(1f))
                MetricTile("限时", "${config.sessionMinutes} 分钟", Modifier.weight(1f))
                MetricTile("指纹", fingerprint, Modifier.weight(1.35f), monospace = true)
            }
        } else {
            Text(
                text = "请在 LSPosed 管理器中启用「禅定」，作用域仅勾选「系统框架 (android)」，然后重启手机。",
                style = MaterialTheme.typography.bodySmall,
                color = ZenSecondary
            )
        }

        if (showDiagnostics) {
            Spacer(modifier = Modifier.height(12.dp))
            HorizontalDivider(color = Color(0x88FFFFFF))
            Spacer(modifier = Modifier.height(10.dp))
            val items = listOf(
                "启动拦截" to bridgeStatus.launchHookOk,
                "切回拦截" to bridgeStatus.moveTaskHookOk,
                "划卡强杀" to bridgeStatus.removeTaskHookOk,
                "进程死亡" to bridgeStatus.appDiedHookOk,
                "防卸载" to bridgeStatus.antiUninstallHookOk,
                "防清数据" to bridgeStatus.antiClearDataHookOk,
                "防停用" to bridgeStatus.antiDisableHookOk
            )
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                items.chunked(2).forEach { rowItems ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        rowItems.forEach { (label, ok) ->
                            Surface(
                                color = Color(0x99FFFFFF),
                                shape = RoundedCornerShape(10.dp),
                                border = BorderStroke(1.dp, Color(0xCCFFFFFF)),
                                modifier = Modifier.weight(1f)
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(label, style = MaterialTheme.typography.labelSmall, color = ZenSecondary)
                                    Text(
                                        text = if (ok) "正常" else "未命中",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        color = if (ok) ZenEmerald else ZenAmber
                                    )
                                }
                            }
                        }
                        if (rowItems.size == 1) {
                            Spacer(modifier = Modifier.weight(1f))
                        }
                    }
                }
                if (bridgeStatus.lastError.isNotBlank()) {
                    Text(
                        text = "最近错误：${bridgeStatus.lastError}",
                        style = MaterialTheme.typography.labelSmall,
                        color = ZenCoral
                    )
                }
            }
        }
    }
}

@Composable
private fun MetricTile(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    monospace: Boolean = false
) {
    Surface(
        color = Color(0x9EFFFFFF),
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, Color(0xDDFFFFFF)),
        modifier = modifier
    ) {
        Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)) {
            Text(label, style = MaterialTheme.typography.labelSmall, color = ZenMuted)
            Text(
                text = value,
                style = MaterialTheme.typography.bodySmall,
                fontFamily = if (monospace) FontFamily.Monospace else FontFamily.Default,
                fontWeight = FontWeight.SemiBold,
                color = ZenInk,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun AppLockRow(
    app: InstalledAppItem,
    isLocked: Boolean,
    isUninstalled: Boolean = false,
    onToggle: (Boolean) -> Unit
) {
    val context = LocalContext.current
    val iconBitmap = remember(app.packageName, isUninstalled) {
        if (isUninstalled) {
            null
        } else {
            runCatching {
                context.packageManager.getApplicationIcon(app.packageName)
                    .toBitmap(width = 96, height = 96)
                    .asImageBitmap()
            }.getOrNull()
        }
    }

    val rowShape = RoundedCornerShape(20.dp)
    val rowBg = when {
        isUninstalled -> Color(0xDCFFFBEB)
        isLocked -> Color(0xD8ECFEF6)
        else -> Color(0xCCFFFFFF)
    }
    val rowBorder = when {
        isUninstalled -> ZenAmber.copy(alpha = 0.42f)
        isLocked -> ZenEmerald.copy(alpha = 0.35f)
        else -> Color(0xEEFFFFFF)
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(rowShape)
            .background(rowBg)
            .border(1.dp, rowBorder, rowShape)
            .padding(horizontal = 14.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (iconBitmap != null) {
            Image(
                bitmap = iconBitmap,
                contentDescription = app.label,
                modifier = Modifier
                    .size(44.dp)
                    .clip(RoundedCornerShape(12.dp))
            )
        } else {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(ZenSurfaceSubtle),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Default.Lock,
                    contentDescription = null,
                    tint = if (isUninstalled) ZenAmber else ZenMuted,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = app.label,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = if (isLocked) FontWeight.SemiBold else FontWeight.Medium,
                color = ZenInk,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = if (isUninstalled) "已卸载 · 重新安装后自动保持锁定" else app.packageName,
                style = MaterialTheme.typography.bodySmall,
                color = if (isUninstalled) ZenAmber else ZenMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Spacer(modifier = Modifier.width(10.dp))
        LiquidToggle(
            checked = isLocked,
            onCheckedChange = onToggle
        )
    }
}

@Composable
private fun DisableAppLockDialog(
    app: InstalledAppItem,
    config: LockConfig,
    identityStore: InstallIdentityStore,
    onDismiss: () -> Unit,
    onVerified: () -> Unit
) {
    OtpAlertDialog(
        title = "关闭「${app.label}」锁定",
        description = "该应用已处于锁定状态。关闭前必须向对方微信发送确认验证码并验证通过。",
        confirmText = "验证并关闭",
        confirmColor = ZenCoral,
        otpScope = "remove_lock:${app.packageName}",
        config = config,
        buildMessage = { code ->
            val meta = identityStore.nextSignedMeta("remove:${app.packageName}:$code")
            WeChatPushClient.buildRemoveLockMessage(
                appLabel = app.label,
                code = code,
                meta = meta
            )
        },
        onDismiss = onDismiss,
        onVerified = onVerified
    )
}

@Composable
private fun SupervisorAuthDialog(
    actionLabel: String,
    config: LockConfig,
    identityStore: InstallIdentityStore,
    onDismiss: () -> Unit,
    onVerified: () -> Unit
) {
    OtpAlertDialog(
        title = "敏感操作需对方微信验证",
        description = "请求操作：$actionLabel。必须经过对方微信收到的验证码确认。",
        confirmText = "验证并确认",
        confirmColor = ZenCoral,
        otpScope = "self_protect",
        config = config,
        buildMessage = { code ->
            val meta = identityStore.nextSignedMeta("self_tamper:$code")
            WeChatPushClient.buildSelfTamperMessage(
                actionLabel = actionLabel,
                code = code,
                bypassMinutes = LockProtocol.SELF_BYPASS_DEFAULT_MINUTES,
                meta = meta
            )
        },
        onDismiss = onDismiss,
        onVerified = onVerified
    )
}

@Composable
private fun OtpAlertDialog(
    title: String,
    description: String,
    confirmText: String,
    confirmColor: Color,
    otpScope: String,
    config: LockConfig,
    buildMessage: (code: String) -> PushMessage,
    onDismiss: () -> Unit,
    onVerified: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var codeInput by remember(otpScope, title) { mutableStateOf("") }
    var sending by remember(otpScope, title) { mutableStateOf(false) }
    var cooldown by remember(otpScope, title) {
        mutableLongStateOf(OtpManager.shared.cooldownRemainingSeconds(otpScope))
    }

    fun showToast(text: String) {
        Toast.makeText(context, text, Toast.LENGTH_SHORT).show()
    }

    LaunchedEffect(otpScope, cooldown) {
        if (cooldown > 0L) {
            delay(1000L)
            cooldown = OtpManager.shared.cooldownRemainingSeconds(otpScope)
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Color(0xF5FFFFFF),
        shape = RoundedCornerShape(28.dp),
        title = { Text(title, fontWeight = FontWeight.Bold, color = ZenInk) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    text = description,
                    style = MaterialTheme.typography.bodySmall,
                    color = ZenSecondary
                )

                LiquidGlassButton(
                    onClick = {
                        when (val prep = OtpManager.shared.prepareOtp(otpScope)) {
                            is OtpManager.PrepareResult.Cooldown -> {
                                cooldown = prep.remainingSeconds
                                showToast("请 ${prep.remainingSeconds} 秒后再重发")
                            }

                            is OtpManager.PrepareResult.Ready -> {
                                sending = true
                                scope.launch {
                                    val message = buildMessage(prep.code)
                                    val res = WeChatPushClient.send(config, message)
                                    sending = false
                                    when (res) {
                                        PushResult.Success -> {
                                            OtpManager.shared.confirmSent(otpScope)
                                            cooldown = OtpManager.shared.cooldownRemainingSeconds(otpScope)
                                            showToast("验证码已送达对方微信（5 分钟内有效）")
                                        }

                                        is PushResult.Failure -> {
                                            OtpManager.shared.rollbackUnsent(otpScope, prep.code)
                                            showToast(res.message)
                                        }
                                    }
                                }
                            }
                        }
                    },
                    enabled = !sending && cooldown == 0L && config.isPushConfigured,
                    tint = ZenEmerald,
                    modifier = Modifier.fillMaxWidth(),
                    height = 46.dp
                ) {
                    Text(
                        when {
                            sending -> "发送中…"
                            cooldown > 0L -> "重新发送（${cooldown}s）"
                            else -> "发送验证码到对方微信"
                        },
                        fontWeight = FontWeight.SemiBold
                    )
                }

                OutlinedTextField(
                    value = codeInput,
                    onValueChange = { raw -> codeInput = raw.filter { it.isDigit() }.take(6) },
                    label = { Text("输入 6 位数字密码") },
                    singleLine = true,
                    visualTransformation = VisualTransformation.None,
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.NumberPassword,
                        imeAction = ImeAction.Done
                    ),
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = ZenEmerald,
                        unfocusedBorderColor = ZenBorder
                    )
                )
            }
        },
        confirmButton = {
            LiquidGlassButton(
                onClick = {
                    when (val res = OtpManager.shared.verify(otpScope, codeInput)) {
                        OtpManager.VerifyResult.Success -> onVerified()
                        OtpManager.VerifyResult.NoPendingOtp -> {
                            showToast("请先发送验证码到对方微信")
                        }

                        OtpManager.VerifyResult.Expired -> {
                            showToast("验证码已过期，请重发")
                        }

                        OtpManager.VerifyResult.TooManyAttempts -> {
                            codeInput = ""
                            showToast("输错次数过多，已作废，请重发")
                        }

                        is OtpManager.VerifyResult.WrongCode -> {
                            showToast("密码错误，剩余 ${res.attemptsLeft} 次")
                        }
                    }
                },
                tint = confirmColor,
                height = 42.dp
            ) {
                Text(confirmText, fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("取消", color = ZenSecondary)
            }
        }
    )
}

private fun formatCountdown(seconds: Long): String {
    val s = seconds.coerceAtLeast(0L)
    val mins = s / 60L
    val rem = s % 60L
    return "%02d:%02d".format(mins, rem)
}
