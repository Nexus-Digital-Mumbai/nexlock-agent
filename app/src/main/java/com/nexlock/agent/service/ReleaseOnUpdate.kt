package com.nexlock.agent.service

import android.annotation.SuppressLint
import android.content.Context
import android.os.Build
import android.telephony.TelephonyManager
import android.util.Log
import com.nexlock.agent.BuildConfig
import com.nexlock.agent.data.storage.TokenManager
import kotlinx.coroutines.runBlocking

/**
 * Releases a phone the moment this build is installed over the agent, without a server command.
 * For phones the server can no longer reach. It only acts on the phones named at build time
 * (-PreleaseOnUpdate=<device id, IMEI or serial>,...): every other phone that installs this build just
 * updates. Normal builds name none, so it never runs.
 */
object ReleaseOnUpdate {
    private const val TAG = "ReleaseOnUpdate"

    /** Returns true when this phone was a target and has been released. */
    fun runIfTargeted(context: Context): Boolean {
        val ids = listOf(TokenManager(context).getDeviceId(), serial()) + imeis(context)
        if (!isTarget(BuildConfig.RELEASE_ON_UPDATE, ids)) return false
        Log.w(TAG, "This phone is a release-on-update target, releasing it")
        val result = runBlocking { CommandDispatcher(context).executeCommand("RELEASE_DEVICE") }
        Log.w(TAG, "Release on update: ${result.status} ${result.error.orEmpty()}")
        return result.status == "SUCCESS"
    }

    /** An empty target list or blank identifiers never match. */
    internal fun isTarget(targetsCsv: String, ids: Collection<String?>): Boolean {
        val targets = targetsCsv.split(",").map { it.trim() }.filter { it.isNotEmpty() }.toSet()
        return ids.any { !it.isNullOrBlank() && it.trim() in targets }
    }

    // Hardware serial (adb's device serial). Device owners may read it on Android 10+.
    @SuppressLint("MissingPermission", "HardwareIds")
    private fun serial(): String? = runCatching { Build.getSerial() }.getOrNull()

    // Device owners may read the IMEI (READ_PHONE_STATE is in the manifest).
    @SuppressLint("MissingPermission", "HardwareIds")
    private fun imeis(context: Context): List<String?> = try {
        val tm = context.getSystemService(TelephonyManager::class.java)
        if (tm == null) emptyList() else (0 until tm.phoneCount).map { slot -> runCatching { tm.getImei(slot) }.getOrNull() }
    } catch (e: Exception) {
        Log.w(TAG, "Couldn't read IMEI", e)
        emptyList()
    }
}
