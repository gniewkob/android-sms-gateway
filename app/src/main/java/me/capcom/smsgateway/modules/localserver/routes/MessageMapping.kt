// Modified by the gniewkob/android-sms-gateway fork (2026): extract common message mapping.
// Upstream: capcom6/android-sms-gateway. Licensed under the Apache License 2.0.
package me.capcom.smsgateway.modules.localserver.routes

import me.capcom.smsgateway.data.entities.MessageWithRecipients
import me.capcom.smsgateway.domain.ProcessingState
import me.capcom.smsgateway.domain.ProcessingStateCompat
import me.capcom.smsgateway.modules.localserver.domain.messages.DataMessage
import me.capcom.smsgateway.modules.localserver.domain.messages.MmsMessage
import me.capcom.smsgateway.modules.localserver.domain.messages.TextMessage
import java.util.Date

internal fun MessageWithRecipients.toDomain(
        deviceId: String,
        includeContent: Boolean = false,
        extendedStates: Boolean = false,
    ): me.capcom.smsgateway.modules.localserver.domain.messages.Message {
        // Fork: fork-only states mapped for API compatibility (ProcessingStateCompat).
        val mapState = { s: ProcessingState -> ProcessingStateCompat.forLocalApi(s, extendedStates) }
        return me.capcom.smsgateway.modules.localserver.domain.messages.Message(
            id = message.id,
            deviceId = deviceId,
            state = mapState(message.state),
            createdAt = Date(message.createdAt),
            isHashed = false,
            isEncrypted = message.isEncrypted,
            textMessage = when (includeContent) {
                true -> message.textContent?.let {
                    TextMessage(it.text)
                }

                else -> null
            },
            dataMessage = when (includeContent) {
                true -> message.dataContent?.let {
                    DataMessage(
                        data = it.data,
                        port = it.port.toInt()
                    )
                }

                else -> null
            },
            mmsMessage = when (includeContent) {
                true -> message.mmsContent?.let { mms ->
                    MmsMessage(
                        subject = mms.subject,
                        text = mms.text,
                        attachments = mms.attachments.map {
                            MmsMessage.Attachment(
                                contentType = it.contentType,
                                name = it.name,
                                data = it.data,
                            )
                        }
                    )
                }

                else -> null
            },
            hashedMessage = null,
            recipients = recipients.map {
                me.capcom.smsgateway.modules.localserver.domain.messages.Message.Recipient(
                    it.phoneNumber,
                    mapState(it.state),
                    it.error
                )
            },
            states = ProcessingStateCompat.mapHistory(
                states.associate { it.state to Date(it.updatedAt) },
                mapState,
            ),
            scheduleAt = message.scheduleAt,
        )
    }
