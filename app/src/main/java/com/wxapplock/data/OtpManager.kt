package com.wxapplock.data

import android.content.Context
import android.content.SharedPreferences
import android.os.SystemClock
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.concurrent.ConcurrentHashMap

/**
 * Stores pending OTPs as salted SHA-256 hashes (never plaintext) using monotonic elapsedRealtime
 * so clock tampering cannot extend expiry/cooldown, and optional SharedPreferences backing survives
 * background process death while waiting for the supervisor's WeChat reply.
 */
class OtpManager(
    private val random: SecureRandom = SecureRandom(),
    private val ttlMs: Long = DEFAULT_TTL_MS,
    private val cooldownMs: Long = DEFAULT_COOLDOWN_MS,
    private val maxFailedAttempts: Int = DEFAULT_MAX_ATTEMPTS,
    private val nowProvider: () -> Long = { SystemClock.elapsedRealtime() }
) {
    data class PendingOtpRecord(
        val salt: String,
        val codeHash: String,
        val createdAtElapsed: Long,
        val expiresAtElapsed: Long,
        val failedAttempts: Int = 0
    )

    sealed class PrepareResult {
        data class Ready(val code: String, val expiresAtElapsed: Long) : PrepareResult()
        data class Cooldown(val remainingSeconds: Long) : PrepareResult()
    }

    sealed class VerifyResult {
        data object Success : VerifyResult()
        data object NoPendingOtp : VerifyResult()
        data object Expired : VerifyResult()
        data object TooManyAttempts : VerifyResult()
        data class WrongCode(val attemptsLeft: Int) : VerifyResult()
    }

    private val pendingByScope = ConcurrentHashMap<String, PendingOtpRecord>()
    private val lastSentByScope = ConcurrentHashMap<String, Long>()
    private val lastAlertByKey = ConcurrentHashMap<String, Long>()
    @Volatile private var prefs: SharedPreferences? = null

    @Synchronized
    fun attachStorage(context: Context) {
        if (prefs != null) return
        val sp = context.applicationContext.getSharedPreferences(PREFS_OTP, Context.MODE_PRIVATE)
        prefs = sp
        restoreFromPrefs(sp)
    }

    @Synchronized
    fun prepareOtp(scopeKey: String, nowElapsed: Long = nowProvider()): PrepareResult {
        val lastSent = lastSentByScope[scopeKey]
        if (lastSent != null) {
            val elapsed = nowElapsed - lastSent
            if (elapsed in 0 until cooldownMs) {
                val remaining = ((cooldownMs - elapsed) + 999L) / 1000L
                return PrepareResult.Cooldown(remaining)
            }
        }
        val code = "%06d".format(random.nextInt(1_000_000))
        val salt = generateSaltHex(random)
        val record = PendingOtpRecord(
            salt = salt,
            codeHash = hashOtp(code, salt),
            createdAtElapsed = nowElapsed,
            expiresAtElapsed = nowElapsed + ttlMs,
            failedAttempts = 0
        )
        pendingByScope[scopeKey] = record
        persistRecord(scopeKey, record)
        return PrepareResult.Ready(code = code, expiresAtElapsed = record.expiresAtElapsed)
    }

    @Synchronized
    fun confirmSent(scopeKey: String, nowElapsed: Long = nowProvider()) {
        lastSentByScope[scopeKey] = nowElapsed
        prefs?.edit()?.putLong(lastSentPrefKey(scopeKey), nowElapsed)?.commit()
    }

    @Synchronized
    fun rollbackUnsent(scopeKey: String, code: String) {
        val current = pendingByScope[scopeKey] ?: return
        if (matchesHash(code, current)) {
            pendingByScope.remove(scopeKey)
            clearPersistedRecord(scopeKey)
        }
    }

    @Synchronized
    fun cooldownRemainingSeconds(scopeKey: String, nowElapsed: Long = nowProvider()): Long {
        val lastSent = lastSentByScope[scopeKey] ?: return 0L
        val elapsed = nowElapsed - lastSent
        if (elapsed < 0L || elapsed >= cooldownMs) return 0L
        return ((cooldownMs - elapsed) + 999L) / 1000L
    }

    @Synchronized
    fun tryConsumeAlertCooldown(
        alertKey: String,
        cooldownMs: Long = DEFAULT_COOLDOWN_MS,
        nowElapsed: Long = nowProvider()
    ): Boolean {
        val prev = lastAlertByKey[alertKey]
        if (prev != null) {
            val elapsed = nowElapsed - prev
            if (elapsed in 0 until cooldownMs) {
                return false
            }
        }
        lastAlertByKey[alertKey] = nowElapsed
        return true
    }

    @Synchronized
    fun hasActiveOtp(scopeKey: String, nowElapsed: Long = nowProvider()): Boolean {
        val pending = pendingByScope[scopeKey] ?: return false
        return nowElapsed >= pending.createdAtElapsed && nowElapsed < pending.expiresAtElapsed
    }

    @Synchronized
    fun verify(
        scopeKey: String,
        input: String,
        nowElapsed: Long = nowProvider()
    ): VerifyResult {
        val pending = pendingByScope[scopeKey] ?: return VerifyResult.NoPendingOtp
        // If phone rebooted, elapsedRealtime resets below createdAtElapsed -> treat as expired
        if (nowElapsed < pending.createdAtElapsed || nowElapsed >= pending.expiresAtElapsed) {
            pendingByScope.remove(scopeKey)
            clearPersistedRecord(scopeKey)
            return VerifyResult.Expired
        }

        val normalized = input.trim()
        if (matchesHash(normalized, pending)) {
            pendingByScope.remove(scopeKey)
            clearPersistedRecord(scopeKey)
            return VerifyResult.Success
        }

        val nextFailed = pending.failedAttempts + 1
        if (nextFailed >= maxFailedAttempts) {
            pendingByScope.remove(scopeKey)
            clearPersistedRecord(scopeKey)
            return VerifyResult.TooManyAttempts
        }

        val updated = pending.copy(failedAttempts = nextFailed)
        pendingByScope[scopeKey] = updated
        persistRecord(scopeKey, updated)
        return VerifyResult.WrongCode(attemptsLeft = maxFailedAttempts - nextFailed)
    }

    private fun restoreFromPrefs(sp: SharedPreferences) {
        val now = nowProvider()
        val editor = sp.edit()
        var dirty = false

        for ((key, value) in sp.all) {
            if (key.startsWith(PREFIX_REC) && value is String) {
                val scopeKey = key.removePrefix(PREFIX_REC)
                val parts = value.split('|')
                if (parts.size == 5) {
                    val salt = parts[0]
                    val hash = parts[1]
                    val created = parts[2].toLongOrNull() ?: 0L
                    val expires = parts[3].toLongOrNull() ?: 0L
                    val failed = parts[4].toIntOrNull() ?: 0
                    if (now in created until expires) {
                        pendingByScope[scopeKey] = PendingOtpRecord(salt, hash, created, expires, failed)
                    } else {
                        editor.remove(key)
                        dirty = true
                    }
                } else {
                    editor.remove(key)
                    dirty = true
                }
            } else if (key.startsWith(PREFIX_SENT) && value is Long) {
                val scopeKey = key.removePrefix(PREFIX_SENT)
                val elapsed = now - value
                if (elapsed in 0 until cooldownMs) {
                    lastSentByScope[scopeKey] = value
                } else {
                    editor.remove(key)
                    dirty = true
                }
            }
        }
        if (dirty) editor.apply()
    }

    private fun persistRecord(scopeKey: String, record: PendingOtpRecord) {
        val sp = prefs ?: return
        val packed = "${record.salt}|${record.codeHash}|${record.createdAtElapsed}|${record.expiresAtElapsed}|${record.failedAttempts}"
        sp.edit().putString(recordPrefKey(scopeKey), packed).commit()
    }

    private fun clearPersistedRecord(scopeKey: String) {
        prefs?.edit()?.remove(recordPrefKey(scopeKey))?.commit()
    }

    private fun recordPrefKey(scopeKey: String) = "$PREFIX_REC$scopeKey"
    private fun lastSentPrefKey(scopeKey: String) = "$PREFIX_SENT$scopeKey"

    private fun matchesHash(candidate: String, record: PendingOtpRecord): Boolean {
        val candidateHash = hashOtp(candidate, record.salt)
        return MessageDigest.isEqual(
            record.codeHash.toByteArray(Charsets.UTF_8),
            candidateHash.toByteArray(Charsets.UTF_8)
        )
    }

    companion object {
        const val DEFAULT_TTL_MS = 5 * 60_000L
        const val DEFAULT_COOLDOWN_MS = 60_000L
        const val DEFAULT_MAX_ATTEMPTS = 5

        private const val PREFS_OTP = "otp_state_hashed"
        private const val PREFIX_REC = "rec:"
        private const val PREFIX_SENT = "sent:"

        val shared: OtpManager = OtpManager()

        private fun generateSaltHex(random: SecureRandom): String {
            val bytes = ByteArray(12)
            random.nextBytes(bytes)
            return bytes.joinToString("") { "%02x".format(it) }
        }

        private fun hashOtp(code: String, salt: String): String {
            val digest = MessageDigest.getInstance("SHA-256")
            val bytes = digest.digest("$salt:$code".toByteArray(Charsets.UTF_8))
            return bytes.joinToString("") { "%02x".format(it) }
        }
    }
}
