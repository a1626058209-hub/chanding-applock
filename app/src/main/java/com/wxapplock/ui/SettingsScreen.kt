package com.wxapplock.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.wxapplock.common.BridgeStatus
import com.wxapplock.common.LockProtocol
import com.wxapplock.data.InstallIdentity
import com.wxapplock.data.InstallIdentityStore
import com.wxapplock.data.LockConfig
import com.wxapplock.data.PushChannel
import com.wxapplock.data.PushResult
import com.wxapplock.data.WeChatPushClient
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun SettingsScreen(
    config: LockConfig,
    identity: InstallIdentity,
    lastOfflineAlertTime: String,
    identityStore: InstallIdentityStore,
    bridgeStatus: BridgeStatus,
    onRequireSupervisorAuth: (actionLabel: String, onAuthorized: () -> Unit) -> Unit,
    onSavePushConfig: (
        channel: PushChannel,
        pushPlusToken: String,
        pushPlusFriendToken: String,
        serverChanSendKey: String
    ) -> Unit,
    onBindingVerified: (signature: String) -> Unit,
    onSaveDeviceAlias: (String) -> Unit,
    onSavePolicy: (sessionMinutes: Int, killOnRecentsRemove: Boolean) -> Unit,
    onToggleSelfProtection: (Boolean) -> Unit,
    onToggleAdvancedMode: (Boolean) -> Unit,
    onEmergencyForceUninstall: suspend () -> Unit,
    onGrantSelfBypass: () -> Unit,
    onRevokeSelfBypass: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var showEditPushDialog by remember { mutableStateOf(false) }
    var showEditPolicyDialog by remember { mutableStateOf(false) }
    var showEditAliasDialog by remember { mutableStateOf(false) }
    var showCustomMessageDialog by remember { mutableStateOf(false) }
    var showEnableAdvancedDialog by remember { mutableStateOf(false) }
    var showEmergencyUninstallDialog by remember { mutableStateOf(false) }
    var emergencyUninstalling by remember { mutableStateOf(false) }

    var testingPush by remember { mutableStateOf(false) }
    var copiedUrl by remember(config.pushChannel) { mutableStateOf(false) }

    fun showToast(message: String, long: Boolean = false) {
        Toast.makeText(
            context,
            message,
            if (long) Toast.LENGTH_LONG else Toast.LENGTH_SHORT
        ).show()
    }

    fun copySiteUrl(channel: PushChannel, toast: Boolean = true) {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        cm?.setPrimaryClip(ClipData.newPlainText(channel.displayName, channel.siteUrl))
        copiedUrl = true
        scope.launch {
            delay(2_000L)
            copiedUrl = false
        }
        if (toast) {
            showToast("已复制网址：${channel.siteUrl}")
        }
    }

    fun runCriticalGuarded(actionLabel: String, action: () -> Unit) {
        if (config.isPushConfigured) {
            onRequireSupervisorAuth(actionLabel, action)
        } else {
            action()
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(start = 16.dp, end = 16.dp, top = 74.dp, bottom = 108.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        if (config.isPushConfigured) {
            LiquidGlassPanel(
                tint = Color(0xFFE6F7F0),
                surfaceAlpha = 0.62f,
                cornerRadius = 18.dp,
                contentPadding = 14.dp
            ) {
                Text(
                    text = "防篡改已生效（${config.pushChannel.displayName}）：编辑推送参数、限时规则或关闭防卸载，均需对方微信验证码。",
                    style = MaterialTheme.typography.bodySmall,
                    color = ZenEmerald
                )
            }
        }

        // Card 1: WeChat Push Summary (Editing & Saving via Modal Dialogs)
        LiquidGlassPanel {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "对方微信推送通道",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = ZenInk
                )
                StatusPill(
                    text = if (config.isPushConfigured) "已配置" else "未配置",
                    positive = config.isPushConfigured
                )
            }

            Spacer(modifier = Modifier.height(12.dp))

            // Read-only summary tile
            Surface(
                color = Color(0x9EFFFFFF),
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(1.dp, Color(0xDDFFFFFF)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("当前通道", style = MaterialTheme.typography.bodySmall, color = ZenMuted)
                        Text(
                            text = config.pushChannel.displayName,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = ZenInk
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = if (config.pushChannel == PushChannel.SERVERCHAN) "SendKey" else "Token",
                            style = MaterialTheme.typography.bodySmall,
                            color = ZenMuted
                        )
                        val activeSecret = if (config.pushChannel == PushChannel.SERVERCHAN) {
                            config.serverChanSendKey
                        } else {
                            config.pushPlusToken
                        }
                        Text(
                            text = maskSecret(activeSecret),
                            fontFamily = FontFamily.Monospace,
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.Medium,
                            color = if (activeSecret.isNotBlank()) ZenEmerald else ZenAmber
                        )
                    }
                    if (config.pushChannel == PushChannel.PUSHPLUS && config.pushPlusFriendToken.isNotBlank()) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("好友令牌 to", style = MaterialTheme.typography.bodySmall, color = ZenMuted)
                            Text(
                                text = maskSecret(config.pushPlusFriendToken),
                                fontFamily = FontFamily.Monospace,
                                style = MaterialTheme.typography.bodySmall,
                                color = ZenSecondary
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            // Quick copy URL bar
            Surface(
                color = Color(0x9EFFFFFF),
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(1.dp, Color(0xDDFFFFFF)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 12.dp, end = 8.dp, top = 7.dp, bottom = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "${config.pushChannel.displayName} 官网（发给对方扫码）",
                            style = MaterialTheme.typography.labelSmall,
                            color = ZenMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = config.pushChannel.siteUrl,
                            fontFamily = FontFamily.Monospace,
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.SemiBold,
                            color = ZenEmerald,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    LiquidGlassChip(
                        text = if (copiedUrl) "已复制" else "复制网址",
                        selected = copiedUrl,
                        onClick = { copySiteUrl(config.pushChannel, toast = true) }
                    )
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                LiquidGlassButton(
                    onClick = { showEditPushDialog = true },
                    tint = ZenEmerald,
                    modifier = Modifier.weight(1f),
                    height = 46.dp
                ) {
                    Text(
                        if (config.isPushConfigured) "编辑配置" else "填写配置",
                        fontWeight = FontWeight.SemiBold
                    )
                }

                LiquidGlassButton(
                    onClick = {
                        if (!config.isPushConfigured) {
                            showToast("请先点击「填写配置」输入对方推送密钥")
                            return@LiquidGlassButton
                        }
                        testingPush = true
                        scope.launch {
                            val meta = identityStore.nextSignedMeta("test:${config.pushChannel.id}")
                            val message = WeChatPushClient.buildTestMessage(config.pushChannel, meta)
                            val res = WeChatPushClient.send(config, message)
                            testingPush = false
                            when (res) {
                                PushResult.Success -> {
                                    onBindingVerified(config.bindingSignature)
                                    showToast("测试消息已通过 ${config.pushChannel.displayName} 送达对方微信")
                                }

                                is PushResult.Failure -> {
                                    showToast("测试推送失败：${res.message}", long = true)
                                }
                            }
                        }
                    },
                    enabled = !testingPush,
                    modifier = Modifier.weight(1f),
                    height = 46.dp
                ) {
                    Text(if (testingPush) "发送中…" else "测试推送", fontWeight = FontWeight.Medium)
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            LiquidGlassButton(
                onClick = {
                    if (!config.isPushConfigured) {
                        showToast("请先点击「填写配置」输入对方推送密钥")
                    } else {
                        showCustomMessageDialog = true
                    }
                },
                modifier = Modifier.fillMaxWidth(),
                height = 44.dp
            ) {
                Text("发送自定义消息给对方微信", fontWeight = FontWeight.Medium)
            }
        }

        // Card 2: Timeout & Recents Kill Policy Summary (Edit via Modal Dialog)
        LiquidGlassPanel {
            Text(
                text = "限时与强杀规则",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = ZenInk
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = "解锁起算到期后不提醒直接强杀并重新上锁（息屏正常计时，改系统时间无效）。",
                style = MaterialTheme.typography.bodySmall,
                color = ZenSecondary
            )

            Spacer(modifier = Modifier.height(12.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Surface(
                    color = Color(0x9EFFFFFF),
                    shape = RoundedCornerShape(16.dp),
                    border = BorderStroke(1.dp, Color(0xDDFFFFFF)),
                    modifier = Modifier.weight(1f)
                ) {
                    Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
                        Text("单次放行限时", style = MaterialTheme.typography.labelSmall, color = ZenMuted)
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = "${config.sessionMinutes} 分钟",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = ZenEmerald
                        )
                    }
                }
                Surface(
                    color = Color(0x9EFFFFFF),
                    shape = RoundedCornerShape(16.dp),
                    border = BorderStroke(1.dp, Color(0xDDFFFFFF)),
                    modifier = Modifier.weight(1f)
                ) {
                    Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
                        Text("划卡立即强杀", style = MaterialTheme.typography.labelSmall, color = ZenMuted)
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = if (config.killOnRecentsRemove) "已开启" else "已关闭",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = if (config.killOnRecentsRemove) ZenEmerald else ZenSecondary
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            LiquidGlassButton(
                onClick = { showEditPolicyDialog = true },
                tint = ZenEmerald,
                modifier = Modifier.fillMaxWidth(),
                height = 46.dp
            ) {
                Text("编辑限时与强杀规则", fontWeight = FontWeight.SemiBold)
            }
        }

        // Card 3: Self-Protection & Anti-Reinstall Fingerprint
        LiquidGlassPanel {
            Text(
                text = "防绕过与加密指纹",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = ZenInk
            )

            Spacer(modifier = Modifier.height(12.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("防卸载 / 防清数据 / 防停用", fontWeight = FontWeight.Medium, color = ZenInk)
                    Text(
                        text = when {
                            bridgeStatus.selfBypassRemainingSeconds > 0L ->
                                "临时放行中（剩余 ${bridgeStatus.selfBypassRemainingSeconds}s），到期自动恢复"
                            config.isSelfProtectionArmed ->
                                "已生效：卸载、清除数据或停用均会拦截并要求微信密码"
                            config.selfProtectionEnabled ->
                                "配置对方微信推送后自动生效"
                            else ->
                                "已关闭"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = when {
                            bridgeStatus.selfBypassRemainingSeconds > 0L -> ZenAmber
                            config.isSelfProtectionArmed -> ZenEmerald
                            else -> ZenSecondary
                        }
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
                LiquidToggle(
                    checked = config.selfProtectionEnabled,
                    onCheckedChange = { target ->
                        if (target) {
                            onToggleSelfProtection(true)
                            showToast("防卸载 / 防清数据 / 防停用保护已开启")
                        } else if (config.isSelfProtectionArmed) {
                            onRequireSupervisorAuth("关闭防卸载/防清数据保护") {
                                onToggleSelfProtection(false)
                                showToast("防卸载保护已关闭")
                            }
                        } else {
                            onToggleSelfProtection(false)
                            showToast("防卸载保护已关闭")
                        }
                    }
                )
            }

            if (config.isSelfProtectionArmed) {
                Spacer(modifier = Modifier.height(12.dp))
                if (bridgeStatus.selfBypassRemainingSeconds > 0L) {
                    LiquidGlassButton(
                        onClick = {
                            onRevokeSelfBypass()
                            showToast("已立刻恢复防卸载保护")
                        },
                        tint = ZenEmerald,
                        modifier = Modifier.fillMaxWidth(),
                        height = 44.dp
                    ) {
                        Text("立刻恢复防卸载保护", fontWeight = FontWeight.SemiBold)
                    }
                } else {
                    LiquidGlassButton(
                        onClick = {
                            onRequireSupervisorAuth("临时允许卸载/清除数据/停用（5 分钟）") {
                                onGrantSelfBypass()
                                showToast("验证通过：5 分钟内允许卸载、清除数据或停用", long = true)
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                        height = 44.dp
                    ) {
                        Text("申请 5 分钟临时放行（用于卸载/清数据）", fontWeight = FontWeight.Medium)
                    }
                }
            }

            Spacer(modifier = Modifier.height(14.dp))
            HorizontalDivider(color = Color(0x88FFFFFF))
            Spacer(modifier = Modifier.height(14.dp))

            // Advanced Mode: Lock LSPosed / Root Managers + Emergency Force Uninstall escape hatch
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("进阶模式（锁定 LSPosed）", fontWeight = FontWeight.Medium, color = ZenInk)
                    Text(
                        text = when {
                            config.isAdvancedModeArmed ->
                                "已生效：打开 LSPosed / Magisk / KernelSU 均需对方微信密码；关闭同样需要验证码"
                            config.advancedModeEnabled ->
                                "配置对方微信推送后自动生效"
                            else ->
                                "开启后锁定 LSPosed 与 Root 管理器，防偷偷关模块；联系不上对方可用下方强制卸载脱身"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = if (config.isAdvancedModeArmed) ZenEmerald else ZenSecondary
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
                LiquidToggle(
                    checked = config.advancedModeEnabled,
                    onCheckedChange = { target ->
                        if (target) {
                            if (!config.isPushConfigured) {
                                showToast("请先配置对方微信推送后再开启进阶模式")
                            } else {
                                showEnableAdvancedDialog = true
                            }
                        } else if (config.isAdvancedModeArmed) {
                            onRequireSupervisorAuth("关闭进阶模式（解除 LSPosed 锁定）") {
                                onToggleAdvancedMode(false)
                                showToast("进阶模式已关闭")
                            }
                        } else {
                            onToggleAdvancedMode(false)
                            showToast("进阶模式已关闭")
                        }
                    }
                )
            }

            if (config.isAdvancedModeArmed) {
                Spacer(modifier = Modifier.height(12.dp))
                LiquidGlassButton(
                    onClick = { showEmergencyUninstallDialog = true },
                    enabled = !emergencyUninstalling,
                    tint = ZenCoral,
                    modifier = Modifier.fillMaxWidth(),
                    height = 44.dp
                ) {
                    Text(
                        text = if (emergencyUninstalling) "正在向对方报信并强制卸载…" else "紧急强制卸载（联系不上对方）",
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }

            Spacer(modifier = Modifier.height(14.dp))
            HorizontalDivider(color = Color(0x88FFFFFF))
            Spacer(modifier = Modifier.height(14.dp))

            Surface(
                color = Color(0x9EFFFFFF),
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(1.dp, Color(0xDDFFFFFF)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text("本机加密指纹（重装必变）", style = MaterialTheme.typography.labelSmall, color = ZenMuted)
                        Text(
                            text = identity.fingerprint,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 1.5.sp,
                            color = ZenEmerald
                        )
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        Text("序号 #${identity.messageSeq}", style = MaterialTheme.typography.labelSmall, color = ZenEmerald)
                        Text(identity.installTimeText, style = MaterialTheme.typography.bodySmall, color = ZenSecondary)
                    }
                }
            }

            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = "每条推送均附带指纹、递增序号与 HMAC 校验码；重启后若检测到 LSPosed 被关闭，会自动向对方微信发送【掉线警报】。",
                style = MaterialTheme.typography.bodySmall,
                color = ZenSecondary
            )
            if (lastOfflineAlertTime.isNotBlank()) {
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "最近一次掉线告警：$lastOfflineAlertTime",
                    style = MaterialTheme.typography.bodySmall,
                    color = ZenAmber
                )
            }

            Spacer(modifier = Modifier.height(12.dp))

            // Device Alias read-only row + Edit Dialog trigger
            Surface(
                color = Color(0x9EFFFFFF),
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(1.dp, Color(0xDDFFFFFF)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 14.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("设备备注名", style = MaterialTheme.typography.labelSmall, color = ZenMuted)
                        Text(
                            text = identity.deviceAlias,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium,
                            color = ZenInk,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    LiquidGlassChip(
                        text = "编辑",
                        selected = false,
                        onClick = { showEditAliasDialog = true }
                    )
                }
            }
        }
    }

    // Modal 1: Edit Push Channel & Keys Dialog
    if (showEditPushDialog) {
        EditPushConfigDialog(
            initialConfig = config,
            onCopyUrl = { ch -> copySiteUrl(ch, toast = true) },
            onDismiss = { showEditPushDialog = false },
            onSubmit = { channel, ppToken, ppFriend, scKey ->
                showEditPushDialog = false
                runCriticalGuarded("修改微信推送配置（${channel.displayName}）") {
                    onSavePushConfig(channel, ppToken, ppFriend, scKey)
                    showToast("已保存 ${channel.displayName} 配置并向对方微信发送初始化通知")
                }
            }
        )
    }

    // Modal 2: Edit Timeout & Recents Kill Policy Dialog
    if (showEditPolicyDialog) {
        EditPolicyDialog(
            initialMinutes = config.sessionMinutes,
            initialKillOnRecents = config.killOnRecentsRemove,
            onDismiss = { showEditPolicyDialog = false },
            onSubmit = { minutes, killOnRecents ->
                showEditPolicyDialog = false
                runCriticalGuarded("修改限时与强杀规则（设为 ${minutes} 分钟）") {
                    onSavePolicy(minutes, killOnRecents)
                    showToast("规则已保存并同步（限时 ${minutes} 分钟）")
                }
            }
        )
    }

    // Modal 3: Edit Device Alias Dialog
    if (showEditAliasDialog) {
        EditDeviceAliasDialog(
            initialAlias = identity.deviceAlias,
            onDismiss = { showEditAliasDialog = false },
            onSubmit = { alias ->
                showEditAliasDialog = false
                onSaveDeviceAlias(alias)
                showToast("设备备注名已保存")
            }
        )
    }

    // Modal 3.5: Send Custom Message Dialog
    if (showCustomMessageDialog) {
        SendCustomMessageDialog(
            channelName = config.pushChannel.displayName,
            onDismiss = { showCustomMessageDialog = false },
            onSend = { customTitle, customContent ->
                val meta = identityStore.nextSignedMeta("custom_msg")
                val msg = WeChatPushClient.buildCustomMessage(
                    customTitle = customTitle,
                    customContent = customContent,
                    meta = meta
                )
                val res = WeChatPushClient.send(config, msg)
                when (res) {
                    PushResult.Success -> {
                        onBindingVerified(config.bindingSignature)
                        showCustomMessageDialog = false
                        showToast("自定义消息已通过 ${config.pushChannel.displayName} 送达对方微信")
                    }

                    is PushResult.Failure -> {
                        showToast("发送失败：${res.message}", long = true)
                    }
                }
            }
        )
    }

    // Modal 4: Enable Advanced Mode Warning & Double Confirmation Dialog
    if (showEnableAdvancedDialog) {
        AlertDialog(
            onDismissRequest = { showEnableAdvancedDialog = false },
            containerColor = Color(0xFAFFFFFF),
            shape = RoundedCornerShape(28.dp),
            title = { Text("开启进阶模式？", fontWeight = FontWeight.Bold, color = ZenInk) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "开启进阶模式后将生效以下规则，请务必知晓：",
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.SemiBold,
                        color = ZenInk
                    )
                    Text(
                        text = "1. 打开 LSPosed 管理器（含寄生模式）以及 Magisk / KernelSU / APatch 均会被拦截，必须经过对方微信验证码才能进入。",
                        style = MaterialTheme.typography.bodySmall,
                        color = ZenSecondary
                    )
                    Text(
                        text = "2. 关闭「进阶模式」同样强制要求对方微信验证码。",
                        style = MaterialTheme.typography.bodySmall,
                        color = ZenSecondary
                    )
                    Text(
                        text = "3. 如联系不上对方，请使用本页下方的「紧急强制卸载」：无需密码，但会立刻向对方微信发送【紧急强制卸载警报】，同时解除全部应用锁定并直接卸载禅定。",
                        style = MaterialTheme.typography.bodySmall,
                        color = ZenCoral
                    )
                }
            },
            confirmButton = {
                LiquidGlassButton(
                    onClick = {
                        showEnableAdvancedDialog = false
                        onToggleAdvancedMode(true)
                        showToast("进阶模式已开启：LSPosed 与 Root 管理器已锁定")
                    },
                    tint = ZenEmerald,
                    height = 42.dp
                ) {
                    Text("我已知晓，确认开启", fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showEnableAdvancedDialog = false }) {
                    Text("取消", color = ZenSecondary)
                }
            }
        )
    }

    // Modal 5: Emergency Force Uninstall Confirmation Dialog
    if (showEmergencyUninstallDialog) {
        AlertDialog(
            onDismissRequest = { showEmergencyUninstallDialog = false },
            containerColor = Color(0xFAFFFFFF),
            shape = RoundedCornerShape(28.dp),
            title = { Text("确认紧急强制卸载？", fontWeight = FontWeight.Bold, color = ZenCoral) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "此功能无需对方验证码，专用于联系不上对方时紧急脱身。确认后将立刻执行：",
                        style = MaterialTheme.typography.bodySmall,
                        color = ZenSecondary
                    )
                    Text(
                        text = "• 立刻向对方微信推送【紧急强制卸载警报】\n• 彻底清空全部应用锁定名单与系统框架策略，所有被锁应用即刻恢复\n• 直接卸载「禅定」本身",
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.Medium,
                        color = ZenInk
                    )
                }
            },
            confirmButton = {
                LiquidGlassButton(
                    onClick = {
                        showEmergencyUninstallDialog = false
                        emergencyUninstalling = true
                        showToast("正在向对方微信报信并解除全部锁定…")
                        scope.launch {
                            try {
                                onEmergencyForceUninstall()
                            } finally {
                                emergencyUninstalling = false
                            }
                        }
                    },
                    tint = ZenCoral,
                    height = 42.dp
                ) {
                    Text("确认强制卸载", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showEmergencyUninstallDialog = false }) {
                    Text("取消", color = ZenSecondary)
                }
            }
        )
    }
}

@Composable
private fun EditPushConfigDialog(
    initialConfig: LockConfig,
    onCopyUrl: (PushChannel) -> Unit,
    onDismiss: () -> Unit,
    onSubmit: (
        channel: PushChannel,
        pushPlusToken: String,
        pushPlusFriendToken: String,
        serverChanSendKey: String
    ) -> Unit
) {
    val scope = rememberCoroutineScope()
    var selectedChannel by remember { mutableStateOf(initialConfig.pushChannel) }
    var serverChanKey by remember { mutableStateOf(initialConfig.serverChanSendKey) }
    var pushPlusToken by remember { mutableStateOf(initialConfig.pushPlusToken) }
    var pushPlusFriend by remember { mutableStateOf(initialConfig.pushPlusFriendToken) }
    var copiedInDialog by remember(selectedChannel) { mutableStateOf(false) }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    val dialogFieldColors = OutlinedTextFieldDefaults.colors(
        focusedBorderColor = ZenEmerald,
        unfocusedBorderColor = ZenBorder,
        focusedContainerColor = ZenSurfaceSubtle,
        unfocusedContainerColor = ZenSurfaceSubtle,
        focusedLabelColor = ZenEmerald,
        unfocusedLabelColor = ZenSecondary
    )

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Color(0xFAFFFFFF),
        shape = RoundedCornerShape(28.dp),
        title = { Text("编辑微信推送配置", fontWeight = FontWeight.Bold, color = ZenInk) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    LiquidGlassChip(
                        text = "Server酱 Turbo",
                        selected = selectedChannel == PushChannel.SERVERCHAN,
                        onClick = {
                            selectedChannel = PushChannel.SERVERCHAN
                            errorMsg = null
                        },
                        modifier = Modifier.weight(1f)
                    )
                    LiquidGlassChip(
                        text = "PushPlus",
                        selected = selectedChannel == PushChannel.PUSHPLUS,
                        onClick = {
                            selectedChannel = PushChannel.PUSHPLUS
                            errorMsg = null
                        },
                        modifier = Modifier.weight(1f)
                    )
                }

                Surface(
                    color = ZenSurfaceSubtle,
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, ZenBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 10.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = selectedChannel.siteUrl,
                            fontFamily = FontFamily.Monospace,
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.SemiBold,
                            color = ZenEmerald,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        TextButton(
                            onClick = {
                                onCopyUrl(selectedChannel)
                                copiedInDialog = true
                                scope.launch {
                                    delay(2_000L)
                                    copiedInDialog = false
                                }
                            }
                        ) {
                            Text(
                                text = if (copiedInDialog) "已复制" else "复制网址",
                                color = ZenEmerald,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }

                if (selectedChannel == PushChannel.SERVERCHAN) {
                    Text(
                        text = "让对方微信扫码登录官网（免实名，永久免费 5 条/天），复制 SCT 开头的 SendKey 填入：",
                        style = MaterialTheme.typography.bodySmall,
                        color = ZenSecondary
                    )
                    OutlinedTextField(
                        value = serverChanKey,
                        onValueChange = {
                            serverChanKey = it
                            errorMsg = null
                        },
                        label = { Text("Server酱 SendKey（SCT 开头）") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp),
                        colors = dialogFieldColors
                    )
                } else {
                    Text(
                        text = "让对方微信登录官网（实名后免费 200 条/天），复制对方 Token 填入：",
                        style = MaterialTheme.typography.bodySmall,
                        color = ZenSecondary
                    )
                    OutlinedTextField(
                        value = pushPlusToken,
                        onValueChange = {
                            pushPlusToken = it
                            errorMsg = null
                        },
                        label = { Text("PushPlus Token") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp),
                        colors = dialogFieldColors
                    )
                    OutlinedTextField(
                        value = pushPlusFriend,
                        onValueChange = { pushPlusFriend = it },
                        label = { Text("好友令牌 to（可选，单人留空）") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp),
                        colors = dialogFieldColors
                    )
                }

                if (!errorMsg.isNullOrBlank()) {
                    Text(
                        text = errorMsg!!,
                        style = MaterialTheme.typography.bodySmall,
                        color = ZenCoral
                    )
                }
            }
        },
        confirmButton = {
            LiquidGlassButton(
                onClick = {
                    val missing = when (selectedChannel) {
                        PushChannel.SERVERCHAN -> serverChanKey.isBlank()
                        PushChannel.PUSHPLUS -> pushPlusToken.isBlank()
                    }
                    if (missing) {
                        errorMsg = if (selectedChannel == PushChannel.SERVERCHAN) {
                            "请填写 Server酱 Turbo SendKey"
                        } else {
                            "请填写 PushPlus Token"
                        }
                        return@LiquidGlassButton
                    }
                    onSubmit(selectedChannel, pushPlusToken, pushPlusFriend, serverChanKey)
                },
                tint = ZenEmerald,
                height = 42.dp
            ) {
                Text("保存配置", fontWeight = FontWeight.SemiBold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("取消", color = ZenSecondary)
            }
        }
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun EditPolicyDialog(
    initialMinutes: Int,
    initialKillOnRecents: Boolean,
    onDismiss: () -> Unit,
    onSubmit: (minutes: Int, killOnRecents: Boolean) -> Unit
) {
    var minutesInput by remember { mutableStateOf(initialMinutes.toString()) }
    var killOnRecents by remember { mutableStateOf(initialKillOnRecents) }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    val dialogFieldColors = OutlinedTextFieldDefaults.colors(
        focusedBorderColor = ZenEmerald,
        unfocusedBorderColor = ZenBorder,
        focusedContainerColor = ZenSurfaceSubtle,
        unfocusedContainerColor = ZenSurfaceSubtle,
        focusedLabelColor = ZenEmerald,
        unfocusedLabelColor = ZenSecondary
    )

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Color(0xFAFFFFFF),
        shape = RoundedCornerShape(28.dp),
        title = { Text("编辑限时与强杀规则", fontWeight = FontWeight.Bold, color = ZenInk) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf(1, 15, 30, 40, 60).forEach { preset ->
                        LiquidGlassChip(
                            text = "${preset} 分钟",
                            selected = minutesInput.toIntOrNull() == preset,
                            onClick = {
                                minutesInput = preset.toString()
                                errorMsg = null
                            }
                        )
                    }
                }

                OutlinedTextField(
                    value = minutesInput,
                    onValueChange = { raw ->
                        minutesInput = raw.filter { it.isDigit() }.take(3)
                        errorMsg = null
                    },
                    label = { Text("自定义限时（${LockProtocol.MIN_SESSION_MINUTES}-${LockProtocol.MAX_SESSION_MINUTES} 分钟）") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    colors = dialogFieldColors
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("划掉最近任务卡片立即强杀", fontWeight = FontWeight.Medium, color = ZenInk)
                        Text(
                            text = "防止 ColorOS 划卡后残留保活进程",
                            style = MaterialTheme.typography.bodySmall,
                            color = ZenSecondary
                        )
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    LiquidToggle(
                        checked = killOnRecents,
                        onCheckedChange = { killOnRecents = it }
                    )
                }

                if (!errorMsg.isNullOrBlank()) {
                    Text(
                        text = errorMsg!!,
                        style = MaterialTheme.typography.bodySmall,
                        color = ZenCoral
                    )
                }
            }
        },
        confirmButton = {
            LiquidGlassButton(
                onClick = {
                    val parsed = minutesInput.toIntOrNull()
                    if (parsed == null || parsed !in LockProtocol.MIN_SESSION_MINUTES..LockProtocol.MAX_SESSION_MINUTES) {
                        errorMsg = "请输入 ${LockProtocol.MIN_SESSION_MINUTES} 到 ${LockProtocol.MAX_SESSION_MINUTES} 之间的分钟数"
                        return@LiquidGlassButton
                    }
                    onSubmit(parsed, killOnRecents)
                },
                tint = ZenEmerald,
                height = 42.dp
            ) {
                Text("保存规则", fontWeight = FontWeight.SemiBold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("取消", color = ZenSecondary)
            }
        }
    )
}

@Composable
private fun EditDeviceAliasDialog(
    initialAlias: String,
    onDismiss: () -> Unit,
    onSubmit: (String) -> Unit
) {
    var aliasInput by remember { mutableStateOf(initialAlias) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Color(0xFAFFFFFF),
        shape = RoundedCornerShape(28.dp),
        title = { Text("编辑设备备注名", fontWeight = FontWeight.Bold, color = ZenInk) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "备注名会附带在每条微信推送底部，方便对方区分设备。",
                    style = MaterialTheme.typography.bodySmall,
                    color = ZenSecondary
                )
                OutlinedTextField(
                    value = aliasInput,
                    onValueChange = { aliasInput = it },
                    label = { Text("设备备注名") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = ZenEmerald,
                        unfocusedBorderColor = ZenBorder,
                        focusedContainerColor = ZenSurfaceSubtle,
                        unfocusedContainerColor = ZenSurfaceSubtle
                    )
                )
            }
        },
        confirmButton = {
            LiquidGlassButton(
                onClick = { onSubmit(aliasInput) },
                tint = ZenEmerald,
                height = 42.dp
            ) {
                Text("保存", fontWeight = FontWeight.SemiBold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("取消", color = ZenSecondary)
            }
        }
    )
}

@Composable
private fun SendCustomMessageDialog(
    channelName: String,
    onDismiss: () -> Unit,
    onSend: suspend (title: String, content: String) -> Unit
) {
    val scope = rememberCoroutineScope()
    var titleInput by remember { mutableStateOf("") }
    var contentInput by remember { mutableStateOf("") }
    var sending by remember { mutableStateOf(false) }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    val dialogFieldColors = OutlinedTextFieldDefaults.colors(
        focusedBorderColor = ZenEmerald,
        unfocusedBorderColor = ZenBorder,
        focusedContainerColor = ZenSurfaceSubtle,
        unfocusedContainerColor = ZenSurfaceSubtle,
        focusedLabelColor = ZenEmerald,
        unfocusedLabelColor = ZenSecondary
    )

    AlertDialog(
        onDismissRequest = { if (!sending) onDismiss() },
        containerColor = Color(0xFAFFFFFF),
        shape = RoundedCornerShape(28.dp),
        title = { Text("发送自定义消息", fontWeight = FontWeight.Bold, color = ZenInk) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "通过当前通道（$channelName）直接推送到对方微信，底部将自动附带本机加密指纹。",
                    style = MaterialTheme.typography.bodySmall,
                    color = ZenSecondary
                )
                OutlinedTextField(
                    value = titleInput,
                    onValueChange = { titleInput = it.take(64) },
                    label = { Text("标题（可选，默认「禅定留言」）") },
                    singleLine = true,
                    enabled = !sending,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    colors = dialogFieldColors
                )
                OutlinedTextField(
                    value = contentInput,
                    onValueChange = {
                        contentInput = it.take(1000)
                        errorMsg = null
                    },
                    label = { Text("消息内容") },
                    placeholder = { Text("输入想发给对方微信的话…", color = ZenMuted) },
                    minLines = 3,
                    maxLines = 6,
                    enabled = !sending,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    colors = dialogFieldColors
                )
                if (!errorMsg.isNullOrBlank()) {
                    Text(
                        text = errorMsg!!,
                        style = MaterialTheme.typography.bodySmall,
                        color = ZenCoral
                    )
                }
            }
        },
        confirmButton = {
            LiquidGlassButton(
                onClick = {
                    if (contentInput.isBlank()) {
                        errorMsg = "请输入要发送的消息内容"
                        return@LiquidGlassButton
                    }
                    sending = true
                    scope.launch {
                        try {
                            onSend(titleInput, contentInput)
                        } finally {
                            sending = false
                        }
                    }
                },
                enabled = !sending,
                tint = ZenEmerald,
                height = 42.dp
            ) {
                Text(if (sending) "发送中…" else "立即发送", fontWeight = FontWeight.SemiBold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !sending) {
                Text("取消", color = ZenSecondary)
            }
        }
    )
}

@Composable
private fun StatusPill(text: String, positive: Boolean) {
    val bg = if (positive) ZenEmeraldSoft else ZenAmberSoft
    val fg = if (positive) ZenEmerald else ZenAmber
    Surface(
        color = bg,
        shape = RoundedCornerShape(50),
        border = BorderStroke(1.dp, fg.copy(alpha = 0.25f))
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            color = fg,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
        )
    }
}

private fun maskSecret(secret: String): String {
    val s = secret.trim()
    if (s.isBlank()) return "未填写"
    if (s.length <= 8) return "${s.take(2)}••••${s.takeLast(2)}"
    return "${s.take(5)}••••${s.takeLast(4)}"
}
