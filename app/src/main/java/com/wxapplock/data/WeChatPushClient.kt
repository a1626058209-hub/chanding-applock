package com.wxapplock.data

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

sealed class PushResult {
    data object Success : PushResult()
    data class Failure(val message: String) : PushResult()
}

data class PushMessage(
    val title: String,
    val content: String
)

object WeChatPushClient {

    private const val PUSHPLUS_ENDPOINT = "https://www.pushplus.plus/send"
    private const val SERVERCHAN_ENDPOINT_PREFIX = "https://sctapi.ftqq.com/"
    private const val TIMEOUT_MS = 10_000
    private val backgroundPushScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    fun sendAsyncInBackground(config: LockConfig, message: PushMessage) {
        if (!config.isPushConfigured) return
        backgroundPushScope.launch {
            runCatching { send(config, message) }
        }
    }

    fun buildUnlockMessage(
        appLabel: String,
        code: String,
        sessionMinutes: Int,
        meta: SignedMessageMeta? = null,
        timeText: String = currentTimeText()
    ): PushMessage {
        val title = "禅定密码 $code · 打开「$appLabel」"
        val content = buildString {
            appendLine("【禅定 · 解锁验证】")
            appendLine("请求操作：打开「$appLabel」")
            appendLine("请求时间：$timeText")
            appendLine("解锁密码：$code")
            append("有效期：5 分钟（解锁后限时 $sessionMinutes 分钟，划掉后台或到期自动强杀）")
            appendMetaFooter(meta)
        }
        return PushMessage(title = title.take(96), content = content)
    }

    fun buildRemoveLockMessage(
        appLabel: String,
        code: String,
        meta: SignedMessageMeta? = null,
        timeText: String = currentTimeText()
    ): PushMessage {
        val title = "禅定警报 $code · 关闭「$appLabel」锁"
        val content = buildString {
            appendLine("【禅定 · 安全警报】")
            appendLine("请求操作：关闭「$appLabel」的应用锁")
            appendLine("请求时间：$timeText")
            appendLine("确认密码：$code")
            append("有效期：5 分钟（如非本人同意请勿告知密码）")
            appendMetaFooter(meta)
        }
        return PushMessage(title = title.take(96), content = content)
    }

    fun buildSelfTamperMessage(
        actionLabel: String,
        code: String,
        bypassMinutes: Int = 5,
        meta: SignedMessageMeta? = null,
        timeText: String = currentTimeText()
    ): PushMessage {
        val title = "禅定高危 $code · $actionLabel"
        val content = buildString {
            appendLine("【禅定 · 高危警报】")
            appendLine("请求操作：$actionLabel")
            appendLine("请求时间：$timeText")
            appendLine("授权密码：$code")
            append("有效期：5 分钟（验证通过后 $bypassMinutes 分钟内放行，如非本人同意请勿告知密码！）")
            appendMetaFooter(meta)
        }
        return PushMessage(title = title.take(96), content = content)
    }

    fun buildOfflineAlertMessage(
        triggerSource: String,
        lockedCount: Int,
        meta: SignedMessageMeta? = null,
        timeText: String = currentTimeText()
    ): PushMessage {
        val title = "禅定掉线警报 · LSPosed 模块未激活"
        val content = buildString {
            appendLine("【禅定 · 模块掉线警报】")
            appendLine("检测到「禅定」LSPosed 模块未激活（可能已被取消勾选、停用或绕过）！")
            appendLine("触发来源：$triggerSource")
            appendLine("已锁应用数：$lockedCount 个")
            append("检测时间：$timeText")
            appendMetaFooter(meta)
        }
        return PushMessage(title = title.take(96), content = content)
    }

    fun buildTamperBlockedAlertMessage(
        actionLabel: String,
        meta: SignedMessageMeta? = null,
        timeText: String = currentTimeText()
    ): PushMessage {
        val title = "禅定拦截警报 · 企图$actionLabel"
        val content = buildString {
            appendLine("【禅定 · 篡改拦截警报】")
            appendLine("刚刚检测到有人尝试执行：$actionLabel")
            appendLine("系统框架已实时拦截该操作！")
            appendLine("拦截时间：$timeText")
            append("如非本人授权请注意；若对方后续申请密码，您将收到 6 位授权码。")
            appendMetaFooter(meta)
        }
        return PushMessage(title = title.take(96), content = content)
    }

    fun buildInitBindNoticeMessage(
        channel: PushChannel,
        isRebind: Boolean,
        meta: SignedMessageMeta,
        timeText: String = currentTimeText()
    ): PushMessage {
        val title = if (isRebind) {
            "禅定换绑通知 · 指纹 ${meta.fingerprint}"
        } else {
            "禅定初始化通知 · 指纹 ${meta.fingerprint}"
        }
        val content = buildString {
            appendLine(if (isRebind) "【禅定 · 推送配置变更通知】" else "【禅定 · 新安装初始化通知】")
            appendLine("当前通道：${channel.displayName}")
            appendLine("配置时间：$timeText")
            append(
                if (isRebind) {
                    "推送通道或密钥已更新，请核对下方安装指纹是否与之前一致。"
                } else {
                    "本机已完成首次推送配置；若您此前已绑定过此设备且下方指纹/首次安装时间发生变化，说明软件曾被卸载重装！"
                }
            )
            appendMetaFooter(meta)
        }
        return PushMessage(title = title.take(96), content = content)
    }

    fun buildEmergencyForceUninstallAlertMessage(
        lockedCount: Int,
        meta: SignedMessageMeta? = null,
        timeText: String = currentTimeText()
    ): PushMessage {
        val title = "禅定紧急警报 · 已触发强制卸载！"
        val content = buildString {
            appendLine("【禅定 · 紧急强制卸载警报】")
            appendLine("设备主动触发了进阶模式的「紧急强制卸载」（无需对方验证码）！")
            appendLine("全部已锁应用（共 $lockedCount 个）已解除锁定并恢复正常，即将卸载「禅定」。")
            appendLine("触发时间：$timeText")
            append("如非您知情同意的紧急脱身，请及时联系对方确认情况！")
            appendMetaFooter(meta)
        }
        return PushMessage(title = title.take(96), content = content)
    }

    fun buildCustomMessage(
        customTitle: String,
        customContent: String,
        meta: SignedMessageMeta? = null,
        timeText: String = currentTimeText()
    ): PushMessage {
        val cleanedTitle = customTitle.trim().ifBlank { "禅定留言" }
        val cleanedContent = customContent.trim()
        val content = buildString {
            appendLine("【$cleanedTitle】")
            appendLine(cleanedContent)
            appendLine()
            append("发送时间：$timeText")
            appendMetaFooter(meta)
        }
        return PushMessage(title = cleanedTitle.take(96), content = content)
    }

    fun buildTestMessage(
        channel: PushChannel,
        meta: SignedMessageMeta? = null,
        timeText: String = currentTimeText()
    ): PushMessage {
        val title = "禅定测试成功 · ${channel.displayName}"
        val content = buildString {
            appendLine("【禅定 · 推送测试】")
            appendLine("当前通道：${channel.displayName}")
            appendLine("推送通道连接正常！")
            appendLine("测试时间：$timeText")
            append("后续解锁密码、防卸载警报与掉线报信都将通过此渠道发送到您的微信。")
            appendMetaFooter(meta)
        }
        return PushMessage(title = title.take(96), content = content)
    }

    private fun StringBuilder.appendMetaFooter(meta: SignedMessageMeta?) {
        if (meta == null) return
        appendLine()
        appendLine("──────────")
        appendLine("设备：${meta.deviceDisplay}")
        appendLine("安装指纹：${meta.fingerprint} · 序号 #${meta.seq} · 校验 ${meta.hmacTag}")
        append("首次安装：${meta.installTimeText}（指纹变化或序号归 1 即曾卸载重装）")
    }

    suspend fun send(config: LockConfig, message: PushMessage): PushResult {
        return when (config.pushChannel) {
            PushChannel.PUSHPLUS -> sendViaPushPlus(
                token = config.pushPlusToken,
                friendToken = config.pushPlusFriendToken,
                message = message
            )

            PushChannel.SERVERCHAN -> sendViaServerChan(
                sendKey = config.serverChanSendKey,
                message = message
            )
        }
    }

    internal fun buildPushPlusJson(
        token: String,
        friendToken: String,
        message: PushMessage
    ): String {
        val root = JSONObject()
        root.put("token", token.trim())
        root.put("title", message.title.take(100))
        root.put("content", message.content)
        root.put("template", "txt")
        root.put("channel", "wechat")
        val cleanedTo = friendToken.trim()
        if (cleanedTo.isNotBlank()) {
            root.put("to", cleanedTo)
        }
        return root.toString()
    }

    internal fun parsePushPlusResponse(httpCode: Int, responseBody: String): PushResult {
        if (httpCode !in 200..299) {
            return PushResult.Failure("PushPlus HTTP $httpCode：推送服务返回异常")
        }
        return runCatching {
            val json = JSONObject(responseBody)
            val code = json.optInt("code", -1)
            val msg = json.optString("msg", "未知错误")
            when (code) {
                200 -> PushResult.Success
                905 -> PushResult.Failure("PushPlus 未实名认证(905)：请让账号持有人先在 pushplus.plus 完成实名认证")
                else -> PushResult.Failure("PushPlus 错误($code)：$msg")
            }
        }.getOrElse {
            PushResult.Failure("解析 PushPlus 响应失败：${it.message}")
        }
    }

    internal fun buildServerChanUrl(sendKey: String): String {
        val cleaned = sendKey.trim()
        val encoded = URLEncoder.encode(cleaned, "UTF-8")
        return "$SERVERCHAN_ENDPOINT_PREFIX$encoded.send"
    }

    internal fun buildServerChanFormBody(message: PushMessage): String {
        val title = URLEncoder.encode(message.title.take(32), "UTF-8")
        // ServerChan Turbo renders desp as Markdown, so double-newlines preserve line breaks cleanly
        val markdownDesp = message.content.replace("\r\n", "\n").replace("\n", "\n\n")
        val desp = URLEncoder.encode(markdownDesp, "UTF-8")
        return "title=$title&desp=$desp"
    }

    internal fun parseServerChanResponse(httpCode: Int, responseBody: String): PushResult {
        if (httpCode !in 200..299) {
            val detail = runCatching {
                val json = JSONObject(responseBody)
                json.optString("message", "").ifBlank { json.optString("info", "") }
            }.getOrDefault("")
            val suffix = if (detail.isNotBlank()) "：$detail" else ""
            return PushResult.Failure("Server酱 HTTP $httpCode$suffix")
        }
        return runCatching {
            val json = JSONObject(responseBody)
            val code = json.optInt("code", -1)
            val msg = json.optString("message", "").ifBlank { json.optString("info", "未知错误") }
            if (code == 0) {
                PushResult.Success
            } else {
                PushResult.Failure("Server酱 错误($code)：$msg")
            }
        }.getOrElse {
            PushResult.Failure("解析 Server酱 响应失败：${it.message}")
        }
    }

    suspend fun sendViaPushPlus(
        token: String,
        friendToken: String,
        message: PushMessage
    ): PushResult = withContext(Dispatchers.IO) {
        val cleanedToken = token.trim()
        if (cleanedToken.isBlank()) {
            return@withContext PushResult.Failure("请先填写 PushPlus Token")
        }
        val payloadJson = buildPushPlusJson(cleanedToken, friendToken, message)
        var connection: HttpURLConnection? = null
        try {
            connection = (URL(PUSHPLUS_ENDPOINT).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = TIMEOUT_MS
                readTimeout = TIMEOUT_MS
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=UTF-8")
            }
            connection.outputStream.use { os ->
                os.write(payloadJson.toByteArray(Charsets.UTF_8))
                os.flush()
            }
            val httpCode = connection.responseCode
            val stream = if (httpCode in 200..299) connection.inputStream else connection.errorStream
            val body = stream?.use { input ->
                BufferedReader(InputStreamReader(input, Charsets.UTF_8)).readText()
            }.orEmpty()
            parsePushPlusResponse(httpCode, body)
        } catch (t: Throwable) {
            PushResult.Failure("PushPlus 网络异常：${t.message ?: t.javaClass.simpleName}")
        } finally {
            connection?.disconnect()
        }
    }

    suspend fun sendViaServerChan(
        sendKey: String,
        message: PushMessage
    ): PushResult = withContext(Dispatchers.IO) {
        val cleanedKey = sendKey.trim()
        if (cleanedKey.isBlank()) {
            return@withContext PushResult.Failure("请先填写 Server酱 Turbo SendKey")
        }
        val endpoint = buildServerChanUrl(cleanedKey)
        val formBody = buildServerChanFormBody(message)
        var connection: HttpURLConnection? = null
        try {
            connection = (URL(endpoint).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = TIMEOUT_MS
                readTimeout = TIMEOUT_MS
                doOutput = true
                setRequestProperty("Content-Type", "application/x-www-form-urlencoded; charset=UTF-8")
            }
            connection.outputStream.use { os ->
                os.write(formBody.toByteArray(Charsets.UTF_8))
                os.flush()
            }
            val httpCode = connection.responseCode
            val stream = if (httpCode in 200..299) connection.inputStream else connection.errorStream
            val body = stream?.use { input ->
                BufferedReader(InputStreamReader(input, Charsets.UTF_8)).readText()
            }.orEmpty()
            parseServerChanResponse(httpCode, body)
        } catch (t: Throwable) {
            PushResult.Failure("Server酱 网络异常：${t.message ?: t.javaClass.simpleName}")
        } finally {
            connection?.disconnect()
        }
    }

    private fun currentTimeText(): String {
        return SimpleDateFormat("HH:mm:ss", Locale.CHINA).format(Date())
    }
}
