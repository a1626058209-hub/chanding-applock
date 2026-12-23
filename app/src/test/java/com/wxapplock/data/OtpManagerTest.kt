package com.wxapplock.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OtpManagerTest {

    @Test
    fun prepareConfirmVerifyAndBurnSingleUse() {
        val fakeNow = 1_000L
        val manager = OtpManager(
            ttlMs = 300_000L,
            cooldownMs = 60_000L,
            maxFailedAttempts = 5,
            nowProvider = { fakeNow }
        )
        val prep = manager.prepareOtp("app:com.example", nowElapsed = fakeNow)
        assertTrue(prep is OtpManager.PrepareResult.Ready)
        val code = (prep as OtpManager.PrepareResult.Ready).code
        assertEquals(6, code.length)
        assertTrue(code.all { it.isDigit() })

        manager.confirmSent("app:com.example", nowElapsed = fakeNow)
        assertEquals(60L, manager.cooldownRemainingSeconds("app:com.example", nowElapsed = fakeNow))
        assertTrue(manager.prepareOtp("app:com.example", nowElapsed = 30_000L) is OtpManager.PrepareResult.Cooldown)

        val wrong = manager.verify("app:com.example", if (code == "000000") "000001" else "000000", nowElapsed = 10_000L)
        assertEquals(OtpManager.VerifyResult.WrongCode(4), wrong)

        assertEquals(OtpManager.VerifyResult.Success, manager.verify("app:com.example", code, nowElapsed = 15_000L))
        assertEquals(OtpManager.VerifyResult.NoPendingOtp, manager.verify("app:com.example", code, nowElapsed = 16_000L))
    }

    @Test
    fun expiresAfterTtlAndOnRebootReset() {
        val manager = OtpManager(ttlMs = 5_000L, cooldownMs = 1_000L, maxFailedAttempts = 5, nowProvider = { 10_000L })
        val ready = manager.prepareOtp("app:com.example", nowElapsed = 10_000L) as OtpManager.PrepareResult.Ready
        assertEquals(OtpManager.VerifyResult.Expired, manager.verify("app:com.example", ready.code, nowElapsed = 15_000L))

        val ready2 = manager.prepareOtp("app:com.reboot", nowElapsed = 20_000L) as OtpManager.PrepareResult.Ready
        assertEquals(OtpManager.VerifyResult.Expired, manager.verify("app:com.reboot", ready2.code, nowElapsed = 2_000L))
    }

    @Test
    fun invalidatesAfterMaxWrongAttempts() {
        val manager = OtpManager(ttlMs = 300_000L, cooldownMs = 60_000L, maxFailedAttempts = 3, nowProvider = { 1_000L })
        val ready = manager.prepareOtp("settings", nowElapsed = 1_000L) as OtpManager.PrepareResult.Ready
        val bad = if (ready.code == "111111") "222222" else "111111"

        assertEquals(OtpManager.VerifyResult.WrongCode(2), manager.verify("settings", bad, nowElapsed = 2_000L))
        assertEquals(OtpManager.VerifyResult.WrongCode(1), manager.verify("settings", bad, nowElapsed = 3_000L))
        assertEquals(OtpManager.VerifyResult.TooManyAttempts, manager.verify("settings", bad, nowElapsed = 4_000L))
        assertEquals(OtpManager.VerifyResult.NoPendingOtp, manager.verify("settings", ready.code, nowElapsed = 5_000L))
    }

    @Test
    fun rollbackUnsentDoesNotTriggerCooldown() {
        val manager = OtpManager(ttlMs = 300_000L, cooldownMs = 60_000L, nowProvider = { 1_000L })
        val ready = manager.prepareOtp("app:com.test", nowElapsed = 1_000L) as OtpManager.PrepareResult.Ready
        manager.rollbackUnsent("app:com.test", ready.code)

        assertFalse(manager.hasActiveOtp("app:com.test", nowElapsed = 2_000L))
        assertEquals(0L, manager.cooldownRemainingSeconds("app:com.test", nowElapsed = 2_000L))
        assertTrue(manager.prepareOtp("app:com.test", nowElapsed = 2_000L) is OtpManager.PrepareResult.Ready)
    }
}
