package com.wxapplock.ui

import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.drawable.toBitmap
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.blur
import com.kyant.backdrop.effects.lens
import com.kyant.backdrop.effects.vibrancy
import com.kyant.backdrop.highlight.Highlight
import com.kyant.backdrop.shadow.Shadow
import com.wxapplock.common.LockProtocol
import com.wxapplock.data.InstallIdentityStore
import com.wxapplock.data.InstalledAppsRepository
import com.wxapplock.data.LockConfigStore
import com.wxapplock.data.OtpManager
import com.wxapplock.data.PushResult
import com.wxapplock.data.SystemBridgeClient
import com.wxapplock.data.WeChatPushClient
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class UnlockActivity : ComponentActivity() {

    private var unlockModeState = mutableStateOf(LockProtocol.MODE_UNLOCK_APP)
    private var selfActionLabelState = mutableStateOf("卸载/清除数据/停用禅定")
    private var targetPackageState = mutableStateOf("")
    private var userIdState = mutableStateOf(0)
    private var originalIntentState = mutableStateOf<Intent?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        OtpManager.shared.attachStorage(this)
        readLaunchIntent(intent)

        setContent {
            WxAppLockTheme {
                UnlockScreen(
                    unlockMode = unlockModeState.value,
                    selfActionLabel = selfActionLabelState.value,
                    targetPackage = targetPackageState.value,
                    userId = userIdState.value,
                    onCancel = {
                        if (unlockModeState.value == LockProtocol.MODE_SELF_PROTECT) {
                            finishAndRemoveTask()
                        } else {
                            goHomeAndFinish()
                        }
                    },
                    onUnlocked = { launchedBySystem ->
                        if (unlockModeState.value == LockProtocol.MODE_SELF_PROTECT) {
                            Toast.makeText(
                                this,
                                "验证通过！${LockProtocol.SELF_BYPASS_DEFAULT_MINUTES} 分钟内允许执行「${selfActionLabelState.value}」",
                                Toast.LENGTH_LONG
                            ).show()
                            finishAndRemoveTask()
                        } else {
                            launchTargetAndFinish(launchedBySystem)
                        }
                    }
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        readLaunchIntent(intent)
    }

    private fun readLaunchIntent(intent: Intent?) {
        val mode = intent?.getStringExtra(LockProtocol.EXTRA_UNLOCK_MODE) ?: LockProtocol.MODE_UNLOCK_APP
        unlockModeState.value = mode
        selfActionLabelState.value =
            intent?.getStringExtra(LockProtocol.EXTRA_SELF_ACTION_LABEL) ?: "卸载/清除数据/停用禅定"

        val pkg = intent?.getStringExtra(LockProtocol.EXTRA_TARGET_PACKAGE).orEmpty()
        if (mode != LockProtocol.MODE_SELF_PROTECT && pkg.isBlank()) {
            finishAndRemoveTask()
            return
        }
        targetPackageState.value = pkg
        userIdState.value = intent?.getIntExtra(LockProtocol.EXTRA_USER_ID, 0) ?: 0
        originalIntentState.value = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent?.getParcelableExtra(LockProtocol.EXTRA_ORIGINAL_INTENT, Intent::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent?.getParcelableExtra(LockProtocol.EXTRA_ORIGINAL_INTENT)
        }
    }

    private fun goHomeAndFinish() {
        val home = Intent(Intent.ACTION_MAIN).apply {
            addCategory(Intent.CATEGORY_HOME)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { startActivity(home) }
        finishAndRemoveTask()
    }

    private fun launchTargetAndFinish(launchedBySystem: Boolean) {
        if (launchedBySystem) {
            // system_server already launched the target app (works across ColorOS restrictions & App Cloner)
            finishAndRemoveTask()
            return
        }
        val pkg = targetPackageState.value
        val uid = userIdState.value
        if (uid != 0) {
            Toast.makeText(this, "分身应用已解锁，请再次点击图标进入", Toast.LENGTH_SHORT).show()
            finishAndRemoveTask()
            return
        }
        // Prefer clean launcher intent first so non-exported/trampoline originalIntent never throws SecurityException
        val launcherIntent = packageManager.getLaunchIntentForPackage(pkg)?.apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
        }
        val origIntent = originalIntentState.value?.let { orig ->
            Intent(orig).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
            }
        }
        val started = (launcherIntent != null && runCatching { startActivity(launcherIntent); true }.getOrDefault(false)) ||
            (origIntent != null && runCatching { startActivity(origIntent); true }.getOrDefault(false))
        if (!started) {
            Toast.makeText(this, "已解锁，请点击图标进入", Toast.LENGTH_SHORT).show()
        }
        finishAndRemoveTask()
    }
}

@Composable
private fun UnlockScreen(
    unlockMode: String,
    selfActionLabel: String,
    targetPackage: String,
    userId: Int,
    onCancel: () -> Unit,
    onUnlocked: (launchedBySystem: Boolean) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val configStore = remember { LockConfigStore(context) }
    val identityStore = remember { InstallIdentityStore(context) }
    val isSelfProtect = unlockMode == LockProtocol.MODE_SELF_PROTECT
    val screenKey = if (isSelfProtect) "self:$selfActionLabel" else "app:$targetPackage"
    val config = remember(screenKey) { configStore.load() }
    val isVirtualLsposed = targetPackage == LockProtocol.VIRTUAL_PKG_LSPOSED
    val appLabel = remember(targetPackage, isSelfProtect, isVirtualLsposed) {
        when {
            isSelfProtect -> "禅定"
            isVirtualLsposed -> "LSPosed 管理器"
            else -> InstalledAppsRepository.getAppLabel(context, targetPackage)
        }
    }
    val appIconBitmap = remember(targetPackage, isSelfProtect, isVirtualLsposed) {
        if (isSelfProtect || isVirtualLsposed) {
            null
        } else {
            runCatching {
                context.packageManager.getApplicationIcon(targetPackage)
                    .toBitmap(width = 144, height = 144)
                    .asImageBitmap()
            }.getOrNull()
        }
    }

    val otpScope = if (isSelfProtect) "self_protect" else "app:$targetPackage"
    var codeInput by remember(screenKey) { mutableStateOf("") }
    var isSending by remember(screenKey) { mutableStateOf(false) }
    var isUnlocking by remember(screenKey) { mutableStateOf(false) }
    var cooldownSeconds by remember(screenKey) {
        mutableLongStateOf(OtpManager.shared.cooldownRemainingSeconds(otpScope))
    }

    fun showToast(text: String, long: Boolean = false) {
        Toast.makeText(context, text, if (long) Toast.LENGTH_LONG else Toast.LENGTH_SHORT).show()
    }

    BackHandler(enabled = true) {
        onCancel()
    }

    // Auto-alert supervisor immediately whenever uninstall / clear-data / disable is intercepted
    // (runs on an app-scoped IO scope so pressing Back immediately cannot cancel delivery)
    LaunchedEffect(screenKey, isSelfProtect) {
        if (isSelfProtect && config.isPushConfigured) {
            if (OtpManager.shared.tryConsumeAlertCooldown("tamper_blocked:$selfActionLabel", 60_000L)) {
                val meta = identityStore.nextSignedMeta("tamper_blocked:$selfActionLabel")
                val alert = WeChatPushClient.buildTamperBlockedAlertMessage(
                    actionLabel = selfActionLabel,
                    meta = meta
                )
                WeChatPushClient.sendAsyncInBackground(config, alert)
            }
        }
    }

    LaunchedEffect(otpScope, cooldownSeconds) {
        if (cooldownSeconds > 0L) {
            delay(1000L)
            cooldownSeconds = OtpManager.shared.cooldownRemainingSeconds(otpScope)
        }
    }

    fun grantAndFinish() {
        isUnlocking = true
        scope.launch {
            if (isSelfProtect) {
                val ok = SystemBridgeClient.grantSelfTamperBypass(
                    context = context,
                    minutes = LockProtocol.SELF_BYPASS_DEFAULT_MINUTES
                )
                isUnlocking = false
                if (ok) {
                    onUnlocked(false)
                } else {
                    showToast("通知系统框架失败，请确认 LSPosed 模块已激活", long = true)
                }
            } else {
                val result = SystemBridgeClient.grantUnlock(
                    context = context,
                    packageName = targetPackage,
                    userId = userId,
                    durationMinutes = config.sessionMinutes
                )
                if (result.ok) {
                    if (result.launchedBySystem) {
                        // Brief handoff so the target app animates cleanly over UnlockActivity with no Home flash
                        delay(220L)
                    }
                    isUnlocking = false
                    onUnlocked(result.launchedBySystem)
                } else {
                    isUnlocking = false
                    showToast("通知系统框架失败，请确认 LSPosed 模块已激活", long = true)
                }
            }
        }
    }

    fun submitVerify() {
        when (val res = OtpManager.shared.verify(otpScope, codeInput)) {
            OtpManager.VerifyResult.Success -> {
                grantAndFinish()
            }

            OtpManager.VerifyResult.NoPendingOtp -> {
                showToast("请先点击「向对方微信请求密码」")
            }

            OtpManager.VerifyResult.Expired -> {
                showToast("验证码已过期，请重新发送")
            }

            OtpManager.VerifyResult.TooManyAttempts -> {
                codeInput = ""
                showToast("连续输错次数过多，验证码已作废，请重新发送", long = true)
            }

            is OtpManager.VerifyResult.WrongCode -> {
                showToast("密码错误，剩余 ${res.attemptsLeft} 次机会")
            }
        }
    }

    val accentColor = if (isSelfProtect) ZenCoral else ZenEmerald
    val accentSoft = if (isSelfProtect) ZenCoralSoft else ZenEmeraldSoft
    val unlockBackdrop = rememberLayerBackdrop {
        drawRect(ZenPageBg)
        drawContent()
    }

    Box(modifier = Modifier.fillMaxSize()) {
        // Light refractive background recorded for Kyant0 AGSL lens on the floating unlock card
        Box(
            modifier = Modifier
                .fillMaxSize()
                .layerBackdrop(unlockBackdrop)
                .background(ZenPageBg)
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val w = size.width
                val h = size.height
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(Color(0x5510A36C), Color.Transparent),
                        center = Offset(w * 0.18f, h * 0.24f),
                        radius = w * 0.58f
                    ),
                    radius = w * 0.58f,
                    center = Offset(w * 0.18f, h * 0.24f)
                )
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(Color(0x45007AFF), Color.Transparent),
                        center = Offset(w * 0.85f, h * 0.72f),
                        radius = w * 0.62f
                    ),
                    radius = w * 0.62f,
                    center = Offset(w * 0.85f, h * 0.72f)
                )
            }
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 24.dp, vertical = 32.dp),
            contentAlignment = Alignment.Center
        ) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center,
                    modifier = Modifier.padding(bottom = 18.dp)
                ) {
                    ZenLogoMark(size = 24.dp, accentColor = accentColor)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = if (isSelfProtect) "禅定 · 高危拦截" else "禅定 · 静心片刻",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = if (isSelfProtect) ZenCoral else ZenInk
                    )
                }

                val cardShape = RoundedCornerShape(30.dp)
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .drawBackdrop(
                            backdrop = unlockBackdrop,
                            shape = { cardShape },
                            effects = {
                                vibrancy()
                                blur(8.dp.toPx())
                                lens(
                                    refractionHeight = 18.dp.toPx(),
                                    refractionAmount = 28.dp.toPx(),
                                    depthEffect = true,
                                    chromaticAberration = true
                                )
                            },
                            highlight = { Highlight.Default },
                            shadow = { Shadow.Default },
                            onDrawSurface = {
                                drawRect(Color(0xFFFAFAFA).copy(alpha = 0.62f))
                            }
                        )
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 24.dp, vertical = 26.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Box(
                            modifier = Modifier
                                .size(80.dp)
                                .clip(CircleShape)
                                .background(accentSoft)
                                .border(1.dp, accentColor.copy(alpha = 0.25f), CircleShape),
                            contentAlignment = Alignment.Center
                        ) {
                            if (appIconBitmap != null) {
                                Image(
                                    bitmap = appIconBitmap,
                                    contentDescription = appLabel,
                                    modifier = Modifier
                                        .size(56.dp)
                                        .clip(RoundedCornerShape(16.dp))
                                )
                            } else {
                                ZenLogoMark(size = 46.dp, accentColor = accentColor)
                            }
                        }

                        Spacer(modifier = Modifier.height(16.dp))

                        Text(
                            text = if (isSelfProtect) "已拦截：$selfActionLabel" else appLabel,
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.Bold,
                            color = ZenInk,
                            textAlign = TextAlign.Center
                        )

                        Spacer(modifier = Modifier.height(8.dp))

                        Surface(
                            color = accentSoft,
                            shape = RoundedCornerShape(50)
                        ) {
                            Text(
                                text = if (isSelfProtect) {
                                    "验证通过后 ${LockProtocol.SELF_BYPASS_DEFAULT_MINUTES} 分钟内临时放行"
                                } else {
                                    "限时 ${config.sessionMinutes} 分钟 · 划卡或到期自动强杀"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = accentColor,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp)
                            )
                        }

                        Spacer(modifier = Modifier.height(22.dp))

                        if (!config.isPushConfigured) {
                            Text(
                                text = "尚未配置微信推送，请先打开「禅定」填写 PushPlus 或 Server酱密钥。",
                                style = MaterialTheme.typography.bodySmall,
                                color = ZenAmber,
                                textAlign = TextAlign.Center
                            )
                            Spacer(modifier = Modifier.height(12.dp))
                        }

                        LiquidGlassButton(
                            onClick = {
                                if (!config.isPushConfigured) {
                                    showToast("请先在「禅定」配置页填写对方推送密钥")
                                    return@LiquidGlassButton
                                }
                                when (val prep = OtpManager.shared.prepareOtp(otpScope)) {
                                    is OtpManager.PrepareResult.Cooldown -> {
                                        cooldownSeconds = prep.remainingSeconds
                                        showToast("请求太频繁，请 ${prep.remainingSeconds} 秒后再试")
                                    }

                                    is OtpManager.PrepareResult.Ready -> {
                                        isSending = true
                                        scope.launch {
                                            val meta = identityStore.nextSignedMeta("$otpScope:${prep.code}")
                                            val message = if (isSelfProtect) {
                                                WeChatPushClient.buildSelfTamperMessage(
                                                    actionLabel = selfActionLabel,
                                                    code = prep.code,
                                                    bypassMinutes = LockProtocol.SELF_BYPASS_DEFAULT_MINUTES,
                                                    meta = meta
                                                )
                                            } else {
                                                WeChatPushClient.buildUnlockMessage(
                                                    appLabel = appLabel,
                                                    code = prep.code,
                                                    sessionMinutes = config.sessionMinutes,
                                                    meta = meta
                                                )
                                            }
                                            val result = WeChatPushClient.send(config, message)
                                            isSending = false
                                            when (result) {
                                                PushResult.Success -> {
                                                    OtpManager.shared.confirmSent(otpScope)
                                                    cooldownSeconds = OtpManager.shared.cooldownRemainingSeconds(otpScope)
                                                    showToast("验证码已送达对方微信（5 分钟内有效）")
                                                }

                                                is PushResult.Failure -> {
                                                    OtpManager.shared.rollbackUnsent(otpScope, prep.code)
                                                    showToast(result.message, long = true)
                                                }
                                            }
                                        }
                                    }
                                }
                            },
                            backdrop = unlockBackdrop,
                            enabled = !isSending && !isUnlocking && cooldownSeconds == 0L && config.isPushConfigured,
                            contentColor = ZenEmerald,
                            modifier = Modifier.fillMaxWidth(),
                            height = 50.dp
                        ) {
                            if (isSending) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.dp,
                                    color = ZenEmerald
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("发送中…", fontWeight = FontWeight.SemiBold)
                            } else if (cooldownSeconds > 0L) {
                                Text("重新发送（${cooldownSeconds}s）", fontWeight = FontWeight.Medium)
                            } else {
                                Text("向对方微信请求密码", fontWeight = FontWeight.SemiBold)
                            }
                        }

                        Spacer(modifier = Modifier.height(14.dp))

                        OutlinedTextField(
                            value = codeInput,
                            onValueChange = { raw ->
                                codeInput = raw.filter { it.isDigit() }.take(6)
                            },
                            placeholder = {
                                Text(
                                    text = "输入 6 位数字密码",
                                    modifier = Modifier.fillMaxWidth(),
                                    textAlign = TextAlign.Center,
                                    color = ZenMuted
                                )
                            },
                            textStyle = TextStyle(
                                color = ZenInk,
                                fontSize = 22.sp,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = 8.sp,
                                textAlign = TextAlign.Center
                            ),
                            singleLine = true,
                            visualTransformation = VisualTransformation.None,
                            keyboardOptions = KeyboardOptions(
                                keyboardType = KeyboardType.NumberPassword,
                                imeAction = ImeAction.Done
                            ),
                            keyboardActions = KeyboardActions(
                                onDone = {
                                    if (codeInput.length == 6 && !isUnlocking) {
                                        submitVerify()
                                    }
                                }
                            ),
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(16.dp),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = accentColor,
                                unfocusedBorderColor = Color(0xCCFFFFFF),
                                focusedContainerColor = Color(0xE0FFFFFF),
                                unfocusedContainerColor = Color(0xA6FFFFFF)
                            )
                        )

                        Spacer(modifier = Modifier.height(14.dp))

                        LiquidGlassButton(
                            onClick = { submitVerify() },
                            backdrop = unlockBackdrop,
                            enabled = codeInput.length == 6 && !isUnlocking,
                            tint = accentColor,
                            modifier = Modifier.fillMaxWidth(),
                            height = 50.dp
                        ) {
                            Text(
                                if (isUnlocking) "验证中…" else if (isSelfProtect) "验证并临时放行" else "验证并解锁",
                                fontWeight = FontWeight.Bold
                            )
                        }

                        Spacer(modifier = Modifier.height(6.dp))

                        TextButton(onClick = onCancel) {
                            Text(
                                text = if (isSelfProtect) "取消" else "返回桌面",
                                color = ZenSecondary
                            )
                        }
                    }
                }
            }
        }
    }
}
