package me.capcom.smsgateway.services

import android.content.Context
import me.capcom.smsgateway.modules.gateway.workers.RegistrationWorker

/** The appliance build has no Firebase token provider. */
internal object ProfilePushRegistration {
    fun register(context: Context) {
        RegistrationWorker.start(context, null)
    }
}
