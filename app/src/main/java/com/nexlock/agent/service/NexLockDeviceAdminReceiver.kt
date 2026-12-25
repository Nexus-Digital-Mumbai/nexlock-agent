package com.nexlock.agent.service

import android.app.admin.DeviceAdminReceiver
import android.content.Context
import android.content.Intent
import android.os.PersistableBundle
import android.util.Log
import com.nexlock.agent.data.storage.TokenManager
import com.nexlock.agent.provisioning.ProvisioningExtras
import com.nexlock.agent.provisioning.TermsAcceptanceActivity

/**
 * The DeviceAdminReceiver that becomes NexLock's Device Owner once a dealer's QR is scanned
 * during Setup Wizard on a factory-reset device. onProfileProvisioningComplete is the real
 * entry point — everything before that (onEnabled) fires for the plain-Device-Admin case too,
 * which this app doesn't otherwise use.
 */
class NexLockDeviceAdminReceiver : DeviceAdminReceiver() {

    override fun onEnabled(context: Context, intent: Intent) {
        super.onEnabled(context, intent)
        Log.i(TAG, "Device Admin enabled")
    }

    override fun onDisabled(context: Context, intent: Intent) {
        super.onDisabled(context, intent)
        // Device Owner apps cannot normally be deactivated via the standard "deactivate admin"
        // UI (setUninstallBlocked/DISALLOW_FACTORY_RESET see to that) — this only logs in case
        // it's reached via an adb/debug path on a test device.
        Log.w(TAG, "Device Admin disabled")
    }

    override fun onProfileProvisioningComplete(context: Context, intent: Intent) {
        super.onProfileProvisioningComplete(context, intent)
        Log.i(TAG, "Device Owner provisioning complete — showing consent screen before handshake")

        // Saved, not just passed in the Intent: if the customer leaves the consent screen, the
        // extras survive and MainActivity re-opens the QR consent flow instead of the manual OTP
        // form. On Android 10+ GetProvisioningModeActivity/PolicyComplianceActivity usually
        // saved them already; persist() falls back to those values if this Intent has none.
        val pending = runCatching { ProvisioningExtras.persist(context, intent) }
            .onFailure { Log.e(TAG, "Couldn't persist provisioning extras", it) }
            .getOrNull()

        // Apply baseline restrictions now, not only after consent + handshake: a Device Owner
        // phone whose customer never taps "I Agree" must still block factory reset etc.
        // Covers Android 8–9 and the legacy (non admin-integrated) flow; on Android 10+
        // PolicyComplianceActivity already did this. Idempotent.
        val appContext = context.applicationContext
        val pendingResult = goAsync()
        Thread {
            try {
                DeviceRestrictionPolicy.applyBaselineRestrictions(appContext)
            } catch (t: Throwable) {
                Log.e(TAG, "applyBaselineRestrictions failed at provisioning complete", t)
            } finally {
                pendingResult.finish()
            }
        }.start()

        if (TokenManager(context).isEnrolled()) {
            Log.i(TAG, "Already enrolled — not relaunching consent")
            return
        }

        // The handshake only fires once the customer taps "I Agree"; see
        // TermsAcceptanceActivity.onAccept. Setup Wizard does not return to this app's launcher
        // Activity after this callback, so this is also the "setting up your device" screen.
        TermsAcceptanceActivity.launchForAutoFlow(
            context,
            pending?.enrollmentToken,
            pending?.otp,
            pending?.serverUrl
        )
    }

    /**
     * Redmi/Poco bootstrap path: Google's TestDPC was the temporary Device Owner and transferred
     * ownership to us, so onProfileProvisioningComplete never fires. TestDPC's bundle is a fixed
     * placeholder without our enrollmentToken/otp, so claim those from the backend by IMEI.
     */
    override fun onTransferOwnershipComplete(context: Context, bundle: PersistableBundle?) {
        super.onTransferOwnershipComplete(context, bundle)
        Log.i(TAG, "Device Owner received via ownership transfer — starting bootstrap enrollment claim")
        BootstrapClaimWorker.enqueue(context)
    }

    companion object {
        private const val TAG = "NexLockDeviceAdmin"
    }
}
