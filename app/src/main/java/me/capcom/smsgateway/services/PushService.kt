// Modified by the gniewkob/android-sms-gateway fork (2026): profile-neutral registration facade.
// Upstream: capcom6/android-sms-gateway. Licensed under the Apache License 2.0.
package me.capcom.smsgateway.services

import android.content.Context

object PushService {
    fun register(context: Context) = ProfilePushRegistration.register(context)
}
