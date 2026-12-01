package com.nexlock.agent.provisioning

import android.app.Activity
import android.os.Bundle
import android.util.Log
import com.nexlock.agent.service.DeviceRestrictionPolicy

/**
 * Android 10+ admin-integrated provisioning, step 2 (mandatory on Android 12+). Runs after the
 * app becomes Device Owner, while Setup Wizard is still in control.
 *
 * Applies the baseline restrictions here, so a phone is never Device Owner without them. Before
 * this, restrictions were applied only after the customer tapped "I Agree" and the handshake
 * succeeded, so a phone where that never happened could be factory reset from Settings.
 * applyBaselineRestrictions is idempotent; the handshake worker runs it again later.
 */
class PolicyComplianceActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        runCatching { ProvisioningExtras.persist(this, intent) }
            .onFailure { Log.e(TAG, "Couldn't persist provisioning extras", it) }

        val appContext = applicationContext
        Thread {
            runCatching { DeviceRestrictionPolicy.applyBaselineRestrictions(appContext) }
                .onSuccess { steps -> Log.i(TAG, "Baseline restrictions at policy compliance: $steps") }
                .onFailure { Log.e(TAG, "applyBaselineRestrictions failed at policy compliance", it) }
            runOnUiThread {
                // Always OK: a failed restriction step must not abort provisioning and leave the
                // customer facing a factory reset. Failures are re-tried after the handshake and
                // on every boot.
                setResult(RESULT_OK)
                finish()
            }
        }.start()
    }

    companion object {
        private const val TAG = "PolicyCompliance"
    }
}
