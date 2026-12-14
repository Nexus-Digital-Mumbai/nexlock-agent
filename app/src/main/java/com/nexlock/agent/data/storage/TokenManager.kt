package com.nexlock.agent.data.storage

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey

class TokenManager(context: Context) {

    // AES256-GCM-encrypted at rest via the Android Keystore-backed MasterKey — the device JWT
    // is a long-lived (365-day) credential, worth more protection than plain SharedPreferences
    // gave it. Falls back to plain prefs only if keystore init itself fails (rare, but better
    // than crashing the Agent outright over a storage-hardening feature).
    private val prefs: SharedPreferences = try {
        val masterKey = MasterKey.Builder(context)
            .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
            .build()

        EncryptedSharedPreferences.create(
            context,
            "nexlock_agent_secure_prefs",
            masterKey,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
        )
    } catch (e: Exception) {
        Log.w("TokenManager", "EncryptedSharedPreferences init failed, falling back to plain prefs", e)
        context.getSharedPreferences("nexlock_agent_prefs", Context.MODE_PRIVATE)
    }

    fun saveEnrollmentSession(deviceToken: String, deviceId: String, loanId: String?, heartbeatInterval: Long) {
        prefs.edit()
            .putString(KEY_DEVICE_TOKEN, deviceToken)
            .putString(KEY_DEVICE_ID, deviceId)
            .putString(KEY_LOAN_ID, loanId)
            .putLong(KEY_HEARTBEAT_INTERVAL, heartbeatInterval)
            .putBoolean(KEY_IS_ENROLLED, true)
            .apply()
    }

    fun getDeviceToken(): String? = prefs.getString(KEY_DEVICE_TOKEN, null)

    fun getDeviceId(): String? = prefs.getString(KEY_DEVICE_ID, null)

    fun getLoanId(): String? = prefs.getString(KEY_LOAN_ID, null)

    fun getHeartbeatInterval(): Long = prefs.getLong(KEY_HEARTBEAT_INTERVAL, 60L)

    fun isEnrolled(): Boolean = prefs.getBoolean(KEY_IS_ENROLLED, false)

    // Set locally the moment the customer taps "I Agree" on TermsAcceptanceActivity (manual
    // flow — see AgentViewModel), read back before performHandshake() sends termsAccepted to
    // the backend. The QR flow doesn't need this: it passes termsAccepted straight through
    // ProvisioningHandshakeWorker's enqueue() extras instead, since there's no gap between
    // acceptance and the handshake call in that flow.
    fun setTermsAccepted(accepted: Boolean) {
        prefs.edit().putBoolean(KEY_TERMS_ACCEPTED, accepted).apply()
    }

    fun isTermsAccepted(): Boolean = prefs.getBoolean(KEY_TERMS_ACCEPTED, false)

    // The actual enforcement point for the persistent-notification timeout — see
    // HeartbeatForegroundService.runLoop(), which checks this on its own 15-minute cycle rather
    // than relying solely on NotificationTimeoutScheduler's WorkManager job to reach in from
    // outside (that job shares the exact OEM-battery-killing unreliability this foreground
    // service itself exists to route around — see HeartbeatForegroundService's own doc comment).
    // 0L means "no deadline set" (not enrolled yet, or already stopped/cleared).
    fun saveNotificationHideAt(hideAtMillis: Long) {
        prefs.edit().putLong(KEY_NOTIFICATION_HIDE_AT, hideAtMillis).apply()
    }

    fun getNotificationHideAt(): Long = prefs.getLong(KEY_NOTIFICATION_HIDE_AT, 0L)

    fun clearNotificationHideAt() {
        prefs.edit().remove(KEY_NOTIFICATION_HIDE_AT).apply()
    }

    // Admin's per-device DISABLE_SYNC_SERVICE choice. Checked inside HeartbeatForegroundService.start()
    // so no caller (BootReceiver included) can restart the service against it. Same key as 1.0.46,
    // so phones that had it disabled keep that after updating.
    fun setSyncServiceDisabled(disabled: Boolean) {
        prefs.edit().putBoolean(KEY_SYNC_SERVICE_DISABLED, disabled).apply()
    }

    fun isSyncServiceDisabled(): Boolean = prefs.getBoolean(KEY_SYNC_SERVICE_DISABLED, false)

    // The backend host this phone enrolled against: the QR's serverUrl extra, or the manual
    // form's URL. Saved so heartbeats, commands and self-update keep using that host after a
    // process restart. NexLockApp restores it into NetworkModule before any receiver, worker or
    // service runs.
    fun saveServerUrl(url: String) {
        prefs.edit().putString(KEY_SERVER_URL, url).apply()
    }

    fun getServerUrl(): String? = prefs.getString(KEY_SERVER_URL, null)

    // QR provisioning extras (enrollmentToken/otp/serverUrl from PROVISIONING_ADMIN_EXTRAS_BUNDLE),
    // saved as soon as Android hands them over: GET_PROVISIONING_MODE / ADMIN_POLICY_COMPLIANCE
    // on Android 10+, onProfileProvisioningComplete on every version. They used to live only in
    // the consent screen's Intent, so leaving that screen before "I Agree" lost them and forced
    // the dealer to type the OTP by hand. Cleared once consent is given and the handshake worker
    // holds its own copy.
    fun savePendingProvisioning(enrollmentToken: String?, otp: String?, serverUrl: String?) {
        if (enrollmentToken.isNullOrBlank() && otp.isNullOrBlank()) return
        prefs.edit()
            .putString(KEY_PENDING_ENROLLMENT_TOKEN, enrollmentToken)
            .putString(KEY_PENDING_OTP, otp)
            .putString(KEY_PENDING_SERVER_URL, serverUrl)
            .apply()
    }

    data class PendingProvisioning(val enrollmentToken: String?, val otp: String?, val serverUrl: String?)

    fun getPendingProvisioning(): PendingProvisioning? {
        val token = prefs.getString(KEY_PENDING_ENROLLMENT_TOKEN, null)
        val otp = prefs.getString(KEY_PENDING_OTP, null)
        if (token.isNullOrBlank() && otp.isNullOrBlank()) return null
        return PendingProvisioning(token, otp, prefs.getString(KEY_PENDING_SERVER_URL, null))
    }

    fun clearPendingProvisioning() {
        prefs.edit()
            .remove(KEY_PENDING_ENROLLMENT_TOKEN)
            .remove(KEY_PENDING_OTP)
            .remove(KEY_PENDING_SERVER_URL)
            .apply()
    }

    fun clear() {
        prefs.edit().clear().apply()
    }

    companion object {
        private const val KEY_DEVICE_TOKEN = "key_device_token"
        private const val KEY_DEVICE_ID = "key_device_id"
        private const val KEY_LOAN_ID = "key_loan_id"
        private const val KEY_HEARTBEAT_INTERVAL = "key_heartbeat_interval"
        private const val KEY_IS_ENROLLED = "key_is_enrolled"
        private const val KEY_TERMS_ACCEPTED = "key_terms_accepted"
        private const val KEY_NOTIFICATION_HIDE_AT = "key_notification_hide_at"
        private const val KEY_SERVER_URL = "key_server_url"
        private const val KEY_SYNC_SERVICE_DISABLED = "key_sync_service_disabled"
        private const val KEY_PENDING_ENROLLMENT_TOKEN = "key_pending_enrollment_token"
        private const val KEY_PENDING_OTP = "key_pending_otp"
        private const val KEY_PENDING_SERVER_URL = "key_pending_server_url"
    }
}
