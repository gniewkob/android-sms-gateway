// Modified by the gniewkob/android-sms-gateway fork (2026): disable appliance public address lookup.
// Upstream: capcom6/android-sms-gateway. Licensed under the Apache License 2.0.
package me.capcom.smsgateway.providers

import me.capcom.smsgateway.modules.gateway.GatewayService
import org.koin.java.KoinJavaComponent.inject

class PublicIPProvider: IPProvider {
    private val gatewaySvc by inject<GatewayService>(GatewayService::class.java)

    override suspend fun getIP(): String? {
        if (me.capcom.smsgateway.BuildConfig.APPLIANCE) return null
        return try {
            gatewaySvc.getPublicIP()
        } catch (e: Exception) {
            e.printStackTrace()
            null
        }
    }
}