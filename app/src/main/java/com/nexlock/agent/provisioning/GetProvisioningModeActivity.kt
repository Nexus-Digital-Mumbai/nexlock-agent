package com.nexlock.agent.provisioning

import android.app.Activity
import android.app.admin.DevicePolicyManager
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.util.Log

/**
 * Android 10+ admin-integrated provisioning, step 1 (mandatory on Android 12+). After Setup
 * Wizard installs the APK from the QR, it asks the DPC which mode to provision. Without this
 * Activity, Android 12+ aborts QR setup with "Can't set up device".
 *
 * NexLock only supports fully managed (Device Owner). No UI is shown.
 */
class GetProvisioningModeActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // The admin extras bundle is delivered here too. Save it now, in case later callbacks
        // arrive without it.
        runCatching { ProvisioningExtras.persist(this, intent) }
            .onFailure { Log.e(TAG, "Couldn't persist provisioning extras", it) }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val allowed = intent.getIntegerArrayListExtra(
                DevicePolicyManager.EXTRA_PROVISIONING_ALLOWED_PROVISIONING_MODES
            )
            if (allowed != null && !allowed.contains(DevicePolicyManager.PROVISIONING_MODE_FULLY_MANAGED_DEVICE)) {
                // e.g. a personally-owned device offering only a work profile: NexLock can't
                // manage that. Cancel instead of returning a mode the platform will reject.
                Log.e(TAG, "Fully managed mode not offered (allowed=$allowed); cancelling provisioning")
                setResult(RESULT_CANCELED)
                finish()
                return
            }
        }

        val result = Intent().putExtra(
            DevicePolicyManager.EXTRA_PROVISIONING_MODE,
            DevicePolicyManager.PROVISIONING_MODE_FULLY_MANAGED_DEVICE
        )
        setResult(RESULT_OK, result)
        finish()
    }

    companion object {
        private const val TAG = "GetProvisioningMode"
    }
}
