package com.nexlock.agent.service

import android.content.Context
import com.nexlock.agent.data.repository.DeviceRepository
import com.nexlock.agent.data.storage.TokenManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Shared command queue for push, presence, boot, periodic work, and the Agent UI.
 * Serialize fetch through acknowledgement so overlapping checks cannot execute the same batch.
 */
object CommandSync {
    private val syncLock = Mutex()

    suspend fun fetchExecuteAck(
        context: Context,
        deviceToken: String,
        onLockStateChanged: (() -> Unit)? = null
    ): Boolean = syncLock.withLock {
        try {
            val tokenManager = TokenManager(context)
            if (tokenManager.getDeviceToken() != deviceToken) return@withLock true
            val repository = DeviceRepository()
            val dispatcher = CommandDispatcher(context)

            // These commands already ran locally. Retry their acknowledgements without replaying them.
            val pendingAcks = PendingAckQueue.getAll(context).mapTo(mutableSetOf()) { it.commandId }
            if (pendingAcks.isNotEmpty()) RetryWorker.scheduleOneShot(context)

            val commands = repository.fetchPendingCommands(deviceToken).getOrNull()
                ?: return@withLock false
            var lockStateChanged = false
            for (cmd in commands) {
                currentCoroutineContext().ensureActive()
                if (tokenManager.getDeviceToken() != deviceToken) break
                if (cmd.id in pendingAcks) continue

                // Release can stop the service that is running this check. Finish sending or
                // saving the result of the command already in progress before exiting.
                withContext(NonCancellable) {
                    val execResult = dispatcher.executeCommand(cmd.commandType)
                    val ackResult = repository.acknowledgeCommand(
                        deviceToken = deviceToken,
                        commandId = cmd.id,
                        status = execResult.status,
                        error = execResult.error
                    )

                    if (ackResult.isFailure) {
                        PendingAckQueue.enqueue(
                            context,
                            PendingAck(deviceToken, cmd.id, execResult.status, execResult.error)
                        )
                        RetryWorker.scheduleOneShot(context)
                    }
                }
                lockStateChanged = lockStateChanged || cmd.commandType == "LOCK" || cmd.commandType == "UNLOCK"
            }

            if (lockStateChanged && tokenManager.getDeviceToken() == deviceToken) {
                if (onLockStateChanged != null) {
                    onLockStateChanged()
                } else {
                    val telemetry = DeviceTelemetry.capture(context)
                    repository.sendHeartbeat(
                        deviceToken = deviceToken,
                        batteryLevel = telemetry.batteryLevel,
                        isCharging = telemetry.isCharging,
                        networkType = telemetry.networkType,
                        networkOperator = telemetry.networkOperator,
                        storageAvailableMb = telemetry.storageAvailableMb,
                        storageTotalMb = telemetry.storageTotalMb,
                        ramAvailableMb = telemetry.ramAvailableMb,
                        ramTotalMb = telemetry.ramTotalMb,
                        screenState = telemetry.screenState,
                        appVersion = telemetry.appVersion
                    )
                }
            }
            true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // The push worker retries failures. Other callers have their next scheduled check.
            false
        }
    }

    suspend fun retryPendingAcks(context: Context): Boolean = syncLock.withLock {
        val repository = DeviceRepository()
        var allSucceeded = true
        for (ack in PendingAckQueue.getAll(context)) {
            val result = repository.acknowledgeCommand(ack.deviceToken, ack.commandId, ack.status, ack.error)
            if (result.isSuccess) {
                PendingAckQueue.remove(context, ack.commandId)
            } else {
                allSucceeded = false
            }
        }
        allSucceeded
    }
}
