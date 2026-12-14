package com.nexlock.agent.service

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import android.util.Log
import androidx.core.app.NotificationCompat
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import com.nexlock.agent.MainActivity
import com.nexlock.agent.R
import com.nexlock.agent.data.repository.DeviceRepository
import com.nexlock.agent.data.storage.TokenManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * Receives FCM pushes to wake the Agent for immediate command delivery, independent of the
 * app's UI/ViewModel — the app is very often not in the foreground when a push arrives. Runs
 * the same fetch -> execute -> ack flow as the periodic command check.
 */
class FcmService : FirebaseMessagingService() {

    private val repository = DeviceRepository()

    override fun onMessageReceived(message: RemoteMessage) {
        when (message.data["type"]) {
            "COMMAND_AVAILABLE" -> handleCommandAvailable()
            "PAYMENT_REMINDER" -> showReminderNotification(
                message.data["title"] ?: "Payment Reminder — NexLock",
                message.data["body"] ?: "Your EMI payment is due."
            )
            "FORCE_LOCK", "FORCE_UNLOCK", "FORCE_RELEASE" ->
                handleForceCommand(message.data["type"]!!, message.data["deviceId"], message.data["ackToken"])
            "FORCE_REENROLL" ->
                handleForceReenroll(message.data["deviceId"], message.data["ackToken"])
        }
    }

    // Emergency path for a phone whose device token is dead, so the normal fetch -> execute -> ack
    // flow can't run. Executes through the same CommandDispatcher as normal commands; only the
    // trigger and the (token-free) acknowledgement differ.
    private fun handleForceCommand(pushType: String, deviceId: String?, ackToken: String?) {
        if (deviceId.isNullOrBlank() || ackToken.isNullOrBlank()) return
        val commandType = when (pushType) {
            "FORCE_LOCK" -> "LOCK"
            "FORCE_UNLOCK" -> "UNLOCK"
            "FORCE_RELEASE" -> "RELEASE_DEVICE"
            else -> return
        }
        CoroutineScope(Dispatchers.IO).launch {
            val result = CommandDispatcher(applicationContext).executeCommand(commandType)
            repository.acknowledgeForceCommand(deviceId, ackToken, result.status, result.error)
        }
    }

    // Clears ONLY the dead enrollment token. Lock state lives in LockStateManager's separate
    // prefs file, so a locked phone stays locked. Relaunches MainActivity to show OTP entry.
    private fun handleForceReenroll(deviceId: String?, ackToken: String?) {
        TokenManager(applicationContext).clear()

        val intent = Intent(applicationContext, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
        }
        applicationContext.startActivity(intent)

        if (!deviceId.isNullOrBlank() && !ackToken.isNullOrBlank()) {
            CoroutineScope(Dispatchers.IO).launch {
                repository.acknowledgeForceCommand(deviceId, ackToken, "SUCCESS")
            }
        }
    }

    private fun handleCommandAvailable() {
        Log.i("NexLockFcm", "COMMAND_AVAILABLE received")
        CommandSyncWorker.enqueue(applicationContext)
    }

    // Dealer-initiated, fully manual (no due-date tracking behind this) — a normal-importance,
    // dismissible notification, meant to actually get the customer's attention (sound/heads-up).
    private fun showReminderNotification(title: String, body: String) {
        val channel = NotificationChannel(
            REMINDER_CHANNEL_ID,
            "Payment Reminders",
            NotificationManager.IMPORTANCE_DEFAULT
        ).apply {
            description = "Payment reminders sent by your dealer."
        }
        val manager = getSystemService(NotificationManager::class.java)
        manager?.createNotificationChannel(channel)

        val contentIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE
        )

        val notification = NotificationCompat.Builder(this, REMINDER_CHANNEL_ID)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setSmallIcon(R.drawable.ic_notification)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setContentIntent(contentIntent)
            .build()

        manager?.notify(REMINDER_NOTIFICATION_ID, notification)
    }

    override fun onNewToken(token: String) {
        val tokenManager = TokenManager(applicationContext)
        if (!tokenManager.isEnrolled()) return
        val deviceToken = tokenManager.getDeviceToken() ?: return

        // Push the refreshed token to the backend immediately via the existing heartbeat
        // pipeline, rather than waiting for the next scheduled 24h heartbeat.
        CoroutineScope(Dispatchers.IO).launch {
            repository.sendHeartbeat(deviceToken = deviceToken, fcmToken = token)
        }
    }

    companion object {
        private const val REMINDER_CHANNEL_ID = "nexlock_payment_reminders"
        private const val REMINDER_NOTIFICATION_ID = 4202
    }
}
