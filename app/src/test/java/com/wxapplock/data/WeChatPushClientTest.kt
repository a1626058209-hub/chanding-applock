package com.wxapplock.data

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WeChatPushClientTest {

    private val sampleMeta = SignedMessageMeta(
        deviceDisplay = "OPPO PKU110",
        fingerprint = "7F3A-9C2E",
        installTimeText = "2026-12-23 16:00",
        seq = 12L,
        hmacTag = "AB34"
    )

    @Test
    fun buildsPushPlusJsonWithAndWithoutFriendToken() {
        val msg = WeChatPushClient.buildUnlockMessage(
            appLabel = "哔哩哔哩",
            code = "482910",
            sessionMinutes = 40,
            meta = sampleMeta,
            timeText = "16:35:00"
        )

        val directJson = JSONObject(WeChatPushClient.buildPushPlusJson(" tok_abc ", "   ", msg))
        assertEquals("tok_abc", directJson.getString("token"))
        assertEquals("wechat", directJson.getString("channel"))
        assertEquals("txt", directJson.getString("template"))
        assertFalse(directJson.has("to"))
        assertTrue(directJson.getString("title").contains("482910"))
        assertTrue(directJson.getString("content").contains("7F3A-9C2E"))
        assertTrue(directJson.getString("content").contains("序号 #12"))

        val friendJson = JSONObject(WeChatPushClient.buildPushPlusJson("tok_abc", " friend_xyz ", msg))
        assertEquals("friend_xyz", friendJson.getString("to"))
    }

    @Test
    fun parsesPushPlusResponsesIncludingRealNameError905() {
        assertEquals(
            PushResult.Success,
            WeChatPushClient.parsePushPlusResponse(200, """{"code":200,"msg":"请求成功","data":"seq1"}""")
        )

        val unverified = WeChatPushClient.parsePushPlusResponse(200, """{"code":905,"msg":"未实名认证"}""")
        assertTrue(unverified is PushResult.Failure)
        assertTrue((unverified as PushResult.Failure).message.contains("实名认证"))

        val err = WeChatPushClient.parsePushPlusResponse(200, """{"code":900,"msg":"无效token"}""")
        assertTrue(err is PushResult.Failure)
        assertTrue((err as PushResult.Failure).message.contains("无效token"))

        val httpErr = WeChatPushClient.parsePushPlusResponse(502, "Bad Gateway")
        assertTrue(httpErr is PushResult.Failure)
    }

    @Test
    fun buildsServerChanUrlAndFormBodyAndParsesResponses() {
        val url = WeChatPushClient.buildServerChanUrl(" SCT123456Tdemo ")
        assertEquals("https://sctapi.ftqq.com/SCT123456Tdemo.send", url)

        val msg = WeChatPushClient.buildOfflineAlertMessage(
            triggerSource = "手机重启自检",
            lockedCount = 3,
            meta = sampleMeta,
            timeText = "08:00:00"
        )
        val formBody = WeChatPushClient.buildServerChanFormBody(msg)
        assertTrue(formBody.startsWith("title="))
        assertTrue(formBody.contains("&desp="))
        assertTrue(formBody.contains("%0A%0A"))

        assertEquals(
            PushResult.Success,
            WeChatPushClient.parseServerChanResponse(
                200,
                """{"code":0,"message":"","data":{"pushid":"1","readkey":"abc","error":"SUCCESS","errno":0}}"""
            )
        )

        val err = WeChatPushClient.parseServerChanResponse(
            200,
            """{"code":40001,"message":"bad sendkey"}"""
        )
        assertTrue(err is PushResult.Failure)
        assertTrue((err as PushResult.Failure).message.contains("bad sendkey"))
    }

    @Test
    fun buildsTamperBlockedAndInitBindNotices() {
        val tamper = WeChatPushClient.buildTamperBlockedAlertMessage(
            actionLabel = "卸载「禅定」",
            meta = sampleMeta,
            timeText = "17:40:00"
        )
        assertTrue(tamper.title.contains("拦截警报"))
        assertTrue(tamper.content.contains("卸载「禅定」"))
        assertTrue(tamper.content.contains(sampleMeta.fingerprint))

        val initNotice = WeChatPushClient.buildInitBindNoticeMessage(
            channel = PushChannel.SERVERCHAN,
            isRebind = false,
            meta = sampleMeta,
            timeText = "17:41:00"
        )
        assertTrue(initNotice.title.contains("初始化通知"))
        assertTrue(initNotice.title.contains(sampleMeta.fingerprint))
        assertTrue(initNotice.content.contains("卸载重装"))

        val emergency = WeChatPushClient.buildEmergencyForceUninstallAlertMessage(
            lockedCount = 5,
            meta = sampleMeta,
            timeText = "19:20:00"
        )
        assertTrue(emergency.title.contains("强制卸载"))
        assertTrue(emergency.content.contains("5 个"))
        assertTrue(emergency.content.contains(sampleMeta.fingerprint))

        val customDefault = WeChatPushClient.buildCustomMessage(
            customTitle = "   ",
            customContent = "今天加班晚点回家",
            meta = sampleMeta,
            timeText = "17:30:00"
        )
        assertEquals("禅定留言", customDefault.title)
        assertTrue(customDefault.content.contains("今天加班晚点回家"))
        assertTrue(customDefault.content.contains(sampleMeta.fingerprint))

        val customTitled = WeChatPushClient.buildCustomMessage(
            customTitle = "报备一下",
            customContent = "需要用手机查一下资料",
            meta = sampleMeta,
            timeText = "17:31:00"
        )
        assertEquals("报备一下", customTitled.title)
        assertTrue(customTitled.content.contains("需要用手机查一下资料"))
    }

    @Test
    fun defaultLockConfigUsesServerChanTurbo() {
        val cfg = LockConfig()
        assertEquals(PushChannel.SERVERCHAN, cfg.pushChannel)
        assertFalse(cfg.isPushConfigured)
        assertTrue(cfg.copy(serverChanSendKey = "SCT123").isPushConfigured)
        assertFalse(cfg.copy(pushChannel = PushChannel.PUSHPLUS, serverChanSendKey = "SCT123").isPushConfigured)
        assertTrue(cfg.copy(pushChannel = PushChannel.PUSHPLUS, pushPlusToken = "tok_123").isPushConfigured)
    }
}
