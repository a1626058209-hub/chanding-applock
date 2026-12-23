package com.wxapplock.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class InstallIdentityTest {

    @Test
    fun fingerprintFormatAndChangesOnReinstallSecret() {
        val secret1 = InstallIdentityStore.generateSecretHex()
        val secret2 = InstallIdentityStore.generateSecretHex()
        assertEquals(64, secret1.length)
        assertFalse(secret1 == secret2)

        val fp1 = InstallIdentityStore.deriveFingerprint(secret1, "android_id_1", 1_700_000_000_000L)
        val fp2 = InstallIdentityStore.deriveFingerprint(secret2, "android_id_1", 1_700_000_001_000L)
        assertTrue(fp1.matches(Regex("\\d{4}-\\d{4}")))
        assertTrue(fp2.matches(Regex("\\d{4}-\\d{4}")))
        assertFalse(fp1 == fp2)
    }

    @Test
    fun shortHmacIsDeterministicAndTamperEvident() {
        val secret = "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef"
        val t1 = InstallIdentityStore.computeShortHmac(secret, "4829-1037|1|unlock")
        val t2 = InstallIdentityStore.computeShortHmac(secret, "4829-1037|1|unlock")
        val t3 = InstallIdentityStore.computeShortHmac(secret, "4829-1037|2|unlock")
        assertTrue(t1.matches(Regex("\\d{4}")))
        assertEquals(t1, t2)
        assertFalse(t1 == t3)
    }
}
