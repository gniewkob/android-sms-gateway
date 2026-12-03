// Modified by the gniewkob/android-sms-gateway fork (2026): fork-only states mapped to the
// server vocabulary.
// Upstream: capcom6/android-sms-gateway. Licensed under the Apache License 2.0.
package me.capcom.smsgateway.modules.gateway.workers

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkRequest
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import me.capcom.smsgateway.domain.ProcessingStateCompat
import me.capcom.smsgateway.modules.gateway.GatewayApi
import me.capcom.smsgateway.modules.gateway.GatewayService
import me.capcom.smsgateway.modules.messages.MessagesService
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject
import java.util.Date
import java.util.concurrent.TimeUnit

class SendStateWorker(appContext: Context, params: WorkerParameters) :
    CoroutineWorker(appContext, params), KoinComponent {
    private val messagesService: MessagesService by inject()
    private val gatewayService: GatewayService by inject()
    override suspend fun doWork(): Result {
        try {
            val messageId = inputData.getString(MESSAGE_ID) ?: return Result.failure()
            val message = messagesService.getMessage(messageId) ?: return Result.failure()

            withContext(Dispatchers.IO) {
                gatewayService.sendState(
                    // Fork: Dispatching/Unknown are reported as Processed - the server's
                    // fixed vocabulary (see ProcessingStateCompat).
                    GatewayApi.MessagePatchRequest(
                        message.message.id,
                        ProcessingStateCompat.forServer(message.message.state),
                        message.recipients.map {
                            GatewayApi.RecipientState(
                                it.phoneNumber,
                                ProcessingStateCompat.forServer(it.state),
                                it.error
                            )
                        },
                        ProcessingStateCompat.mapHistory(
                            message.states.associate { it.state to Date(it.updatedAt) },
                            ProcessingStateCompat::forServer,
                        ),
                    )
                )
            }
            return Result.success()
        } catch (th: Throwable) {
            th.printStackTrace()
            return when {
                this.runAttemptCount < RETRY_COUNT -> Result.retry()
                else -> Result.failure()
            }
        }
    }

    companion object {
        private const val RETRY_COUNT = 10

        private const val MESSAGE_ID = "messageId"

        fun start(context: Context, messageId: String) {
            val work = OneTimeWorkRequestBuilder<SendStateWorker>()
                .setInputData(workDataOf(MESSAGE_ID to messageId))
                .setBackoffCriteria(
                    BackoffPolicy.EXPONENTIAL,
                    WorkRequest.MIN_BACKOFF_MILLIS,
                    TimeUnit.MILLISECONDS
                )
                .setConstraints(
                    Constraints.Builder()
                        .setRequiredNetworkType(NetworkType.CONNECTED)
                        .build()
                )
                .build()

            WorkManager.getInstance(context)
                .enqueue(work)
        }
    }
}