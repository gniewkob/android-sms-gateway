package me.capcom.smsgateway.services

import android.content.Context

internal object ProfilePushRegistration {
    fun register(context: Context) = FirebasePushReceiver.register(context)
}
