package com.nexlock.agent.provisioning

import android.app.admin.DevicePolicyManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.PersistableBundle
import com.nexlock.agent.data.storage.TokenManager

/**
 * Reads the QR's PROVISIONING_ADMIN_EXTRAS_BUNDLE (enrollmentToken/otp/serverUrl) from any of the
 * Intents Android delivers it on, and saves it so it survives the consent screen being left.
 */
object ProvisioningExtras {

    @Suppress("DEPRECATION")
    fun read(intent: Intent?): PersistableBundle? {
        if (intent == null) return null
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(
                DevicePolicyManager.EXTRA_PROVISIONING_ADMIN_EXTRAS_BUNDLE,
                PersistableBundle::class.java
            )
        } else {
            intent.getParcelableExtra(DevicePolicyManager.EXTRA_PROVISIONING_ADMIN_EXTRAS_BUNDLE)
        }
    }

    /** Saves the extras if present; returns the saved (or previously saved) values. */
    fun persist(context: Context, intent: Intent?): TokenManager.PendingProvisioning? {
        val tokenManager = TokenManager(context)
        val bundle = read(intent)
        if (bundle != null) {
            tokenManager.savePendingProvisioning(
                enrollmentToken = bundle.getString("enrollmentToken"),
                otp = bundle.getString("otp"),
                serverUrl = bundle.getString("serverUrl")
            )
        }
        return tokenManager.getPendingProvisioning()
    }
}
