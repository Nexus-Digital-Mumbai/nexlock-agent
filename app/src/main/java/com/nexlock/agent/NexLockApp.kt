package com.nexlock.agent

import android.app.Application
import android.util.Log
import com.nexlock.agent.data.api.NetworkModule
import com.nexlock.agent.data.storage.TokenManager

/**
 * Restores the backend host this phone enrolled against before any Activity, receiver, worker or
 * service runs. Without this, every process start fell back to NetworkModule's hardcoded default,
 * so a phone enrolled by QR against API_BASE_URL talked to a different host for everything after
 * the handshake.
 */
class NexLockApp : Application() {
    override fun onCreate() {
        super.onCreate()
        runCatching {
            val tokenManager = TokenManager(this)
            val saved = (tokenManager.getServerUrl()
                ?: tokenManager.getPendingProvisioning()?.serverUrl)
                // Render is shut down: phones enrolled against it use the AWS default instead
                // (same database and JWT secret, so their token stays valid).
                ?.takeUnless { it.contains("onrender.com") }
            if (!saved.isNullOrBlank()) NetworkModule.setBaseUrl(saved)
        }.onFailure { Log.e("NexLockApp", "Couldn't restore saved server URL", it) }
    }
}
