package com.wxapplock.data

import android.content.Context
import android.os.Build
import android.provider.Settings
import java.security.MessageDigest
import java.security.SecureRandom
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

data class InstallIdentity(
    val fingerprint: String,
    val installTimeText: String,
    val deviceAlias: String,
    val messageSeq: Long,
    val bindingVerified: Boolean,
    val boundTargetUid: String
)

data class SignedMessageMeta(
    val deviceDisplay: String,
    val fingerprint: String,
    val installTimeText: String,
    val seq: Long,
    val hmacTag: String
)

class InstallIdentityStore(context: Context) {

    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences(PREFS_IDENTITY, Context.MODE_PRIVATE)

    @Synchronized
    fun getOrCreateIdentity(): InstallIdentity {
        var secret = prefs.getString(KEY_INSTALL_SECRET, null)
        var fingerprint = prefs.getString(KEY_INSTALL_FINGERPRINT, null)
        var installTime = prefs.getString(KEY_INSTALL_TIME, null)

        if (secret.isNullOrBlank() || fingerprint.isNullOrBlank() || installTime.isNullOrBlank()) {
            secret = generateSecretHex()
            val androidId = runCatching {
                Settings.Secure.getString(appContext.contentResolver, Settings.Secure.ANDROID_ID)
            }.getOrDefault("")
            val nowMs = System.currentTimeMillis()
            installTime = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.CHINA).format(Date(nowMs))
            fingerprint = deriveFingerprint(secret, androidId, nowMs)

            prefs.edit()
                .putString(KEY_INSTALL_SECRET, secret)
                .putString(KEY_INSTALL_FINGERPRINT, fingerprint)
                .putString(KEY_INSTALL_TIME, installTime)
                .putLong(KEY_MESSAGE_SEQ, 0L)
                .putBoolean(KEY_BINDING_VERIFIED, false)
                .commit()
        }

        val defaultAlias = "${Build.MANUFACTURER} ${Build.MODEL}".trim()
        val alias = prefs.getString(KEY_DEVICE_ALIAS, null)?.takeIf { it.isNotBlank() } ?: defaultAlias
        val seq = prefs.getLong(KEY_MESSAGE_SEQ, 0L)
        val boundUid = prefs.getString(KEY_BOUND_UID, "") ?: ""
        val verified = prefs.getBoolean(KEY_BINDING_VERIFIED, false)

        return InstallIdentity(
            fingerprint = fingerprint,
            installTimeText = installTime,
            deviceAlias = alias,
            messageSeq = seq,
            bindingVerified = verified,
            boundTargetUid = boundUid
        )
    }

    @Synchronized
    fun nextSignedMeta(payloadContext: String): SignedMessageMeta {
        val identity = getOrCreateIdentity()
        val secret = prefs.getString(KEY_INSTALL_SECRET, "") ?: ""
        val nextSeq = identity.messageSeq + 1L
        prefs.edit().putLong(KEY_MESSAGE_SEQ, nextSeq).commit()

        val tag = computeShortHmac(
            secretHex = secret,
            message = "${identity.fingerprint}|$nextSeq|$payloadContext"
        )
        return SignedMessageMeta(
            deviceDisplay = identity.deviceAlias,
            fingerprint = identity.fingerprint,
            installTimeText = identity.installTimeText,
            seq = nextSeq,
            hmacTag = tag
        )
    }

    @Synchronized
    fun saveDeviceAlias(alias: String) {
        prefs.edit().putString(KEY_DEVICE_ALIAS, alias.trim()).commit()
    }

    @Synchronized
    fun markBindingVerified(targetUid: String) {
        prefs.edit()
            .putBoolean(KEY_BINDING_VERIFIED, true)
            .putString(KEY_BOUND_UID, targetUid.trim())
            .commit()
    }

    @Synchronized
    fun clearBindingIfUidChanged(newTargetUid: String) {
        val boundUid = prefs.getString(KEY_BOUND_UID, "") ?: ""
        if (boundUid != newTargetUid.trim()) {
            prefs.edit()
                .putBoolean(KEY_BINDING_VERIFIED, false)
                .putString(KEY_BOUND_UID, "")
                .commit()
        }
    }

    @Synchronized
    fun markModuleEverActive() {
        if (!prefs.getBoolean(KEY_MODULE_EVER_ACTIVE, false)) {
            prefs.edit().putBoolean(KEY_MODULE_EVER_ACTIVE, true).commit()
        }
    }

    @Synchronized
    fun wasModuleEverActive(): Boolean {
        return prefs.getBoolean(KEY_MODULE_EVER_ACTIVE, false)
    }

    @Synchronized
    fun shouldSendOfflineAlertForBoot(bootCount: Int): Boolean {
        val lastAlertedBoot = prefs.getInt(KEY_LAST_ALERTED_BOOT_COUNT, -1)
        return lastAlertedBoot != bootCount
    }

    @Synchronized
    fun recordOfflineAlertSent(bootCount: Int, timeText: String) {
        prefs.edit()
            .putInt(KEY_LAST_ALERTED_BOOT_COUNT, bootCount)
            .putString(KEY_LAST_OFFLINE_ALERT_TIME, timeText)
            .apply()
    }

    @Synchronized
    fun getLastOfflineAlertTime(): String {
        return prefs.getString(KEY_LAST_OFFLINE_ALERT_TIME, "") ?: ""
    }

    companion object {
        private const val PREFS_IDENTITY = "install_identity"
        private const val KEY_INSTALL_SECRET = "install_secret"
        private const val KEY_INSTALL_FINGERPRINT = "install_fingerprint"
        private const val KEY_INSTALL_TIME = "install_time"
        private const val KEY_DEVICE_ALIAS = "device_alias"
        private const val KEY_MESSAGE_SEQ = "message_seq"
        private const val KEY_BINDING_VERIFIED = "binding_verified"
        private const val KEY_BOUND_UID = "bound_uid"
        private const val KEY_MODULE_EVER_ACTIVE = "module_ever_active"
        private const val KEY_LAST_ALERTED_BOOT_COUNT = "last_alerted_boot_count"
        private const val KEY_LAST_OFFLINE_ALERT_TIME = "last_offline_alert_time"

        internal fun generateSecretHex(random: SecureRandom = SecureRandom()): String {
            val bytes = ByteArray(32)
            random.nextBytes(bytes)
            return bytes.joinToString("") { "%02x".format(it) }
        }

        internal fun deriveFingerprint(secretHex: String, androidId: String, installTimeMs: Long): String {
            val digest = MessageDigest.getInstance("SHA-256")
            val raw = digest.digest("$secretHex|$androidId|$installTimeMs".toByteArray(Charsets.UTF_8))
            val part1 = (((raw[0].toInt() and 0xFF) shl 8) or (raw[1].toInt() and 0xFF)) % 10_000
            val part2 = (((raw[2].toInt() and 0xFF) shl 8) or (raw[3].toInt() and 0xFF)) % 10_000
            return "%04d-%04d".format(part1, part2)
        }

        internal fun computeShortHmac(secretHex: String, message: String): String {
            val mac = Mac.getInstance("HmacSHA256")
            mac.init(SecretKeySpec(secretHex.toByteArray(Charsets.UTF_8), "HmacSHA256"))
            val raw = mac.doFinal(message.toByteArray(Charsets.UTF_8))
            val num = (((raw[0].toInt() and 0xFF) shl 8) or (raw[1].toInt() and 0xFF)) % 10_000
            return "%04d".format(num)
        }
    }
}
