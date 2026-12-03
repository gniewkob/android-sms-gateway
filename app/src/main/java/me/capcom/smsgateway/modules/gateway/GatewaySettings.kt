// Modified by the gniewkob/android-sms-gateway fork (2026): scope appliance settings to the approved transport.
// Upstream: capcom6/android-sms-gateway. Licensed under the Apache License 2.0.
package me.capcom.smsgateway.modules.gateway

import me.capcom.smsgateway.BuildConfig
import me.capcom.smsgateway.modules.settings.Exporter
import me.capcom.smsgateway.modules.settings.Importer
import me.capcom.smsgateway.modules.settings.KeyValueStorage
import me.capcom.smsgateway.modules.settings.get

class GatewaySettings(
    private val storage: KeyValueStorage,
) : Exporter, Importer {
    enum class NotificationChannel {
        AUTO,
        SSE_ONLY,
    }

    // Keep appliance credentials separate from upstream and other approved hosts.
    private fun scoped(key: String) = if (BuildConfig.APPLIANCE) "appliance:${BuildConfig.APPLIANCE_HOST}:$key" else key

    var enabled: Boolean
        get() = storage.get<Boolean>(scoped(ENABLED)) ?: false
        set(value) = storage.set(scoped(ENABLED), value)

    val deviceId: String?
        get() = registrationInfo?.id

    var registrationInfo: GatewayApi.DeviceRegisterResponse?
        get() = storage.get(scoped(REGISTRATION_INFO))
        set(value) = storage.set(scoped(REGISTRATION_INFO), value)

    var fcmToken: String?
        get() = if (BuildConfig.APPLIANCE) null else storage.get(FCM_TOKEN)
        set(value) { if (!BuildConfig.APPLIANCE) storage.set(FCM_TOKEN, value) }

    val username: String?
        get() = registrationInfo?.login
    val password: String?
        get() = registrationInfo?.password
    val hasPassword: Boolean
        get() = registrationInfo?.password != null

    fun clearPassword() {
        registrationInfo = registrationInfo?.copy(password = null)
    }

    val serverUrl: String
        get() = if (BuildConfig.APPLIANCE) ApplianceTransportPolicy.baseUrl else storage.get<String?>(CLOUD_URL) ?: PUBLIC_URL
    val privateToken: String?
        get() = storage.get<String>(scoped(PRIVATE_TOKEN))

    val notificationChannel: NotificationChannel
        get() = if (BuildConfig.APPLIANCE) NotificationChannel.SSE_ONLY else storage.get<NotificationChannel>(NOTIFICATION_CHANNEL) ?: NotificationChannel.AUTO

    companion object {
        private const val REGISTRATION_INFO = "REGISTRATION_INFO"
        private const val ENABLED = "ENABLED"
        private const val FCM_TOKEN = "fcm_token"

        private const val CLOUD_URL = "cloud_url"
        private const val PRIVATE_TOKEN = "private_token"
        private const val NOTIFICATION_CHANNEL = "notification_channel"

        const val PUBLIC_URL = "https://api.sms-gate.app/mobile/v1"
    }

    override fun export(): Map<String, *> {
        return mapOf(
            CLOUD_URL to serverUrl,
            NOTIFICATION_CHANNEL to notificationChannel.name,
        )
    }

    override fun import(data: Map<String, *>): Boolean {
        if (BuildConfig.APPLIANCE && data.containsKey(CLOUD_URL)) {
            ApplianceTransportPolicy.requireBase(data[CLOUD_URL]?.toString().orEmpty())
        }
        return data.map {
            when (it.key) {
                CLOUD_URL -> {
                    val url = if (BuildConfig.APPLIANCE) ApplianceTransportPolicy.requireBase(it.value?.toString().orEmpty()) else it.value?.toString() ?: PUBLIC_URL
                    if (url != null && !url.startsWith("https://")) {
                        throw IllegalArgumentException("url must start with https://")
                    }

                    val changed = serverUrl != url

                    if (!BuildConfig.APPLIANCE) storage.set(it.key, url)

                    changed
                }

                PRIVATE_TOKEN -> {
                    val newValue = it.value?.toString()
                    val changed = privateToken != newValue

                    storage.set(scoped(PRIVATE_TOKEN), newValue)

                    changed
                }

                NOTIFICATION_CHANNEL -> {
                    val newValue = if (BuildConfig.APPLIANCE) NotificationChannel.SSE_ONLY else it.value?.let { NotificationChannel.valueOf(it.toString()) }
                        ?: NotificationChannel.AUTO
                    val changed = notificationChannel != newValue

                    if (!BuildConfig.APPLIANCE) storage.set(it.key, newValue.name)

                    changed
                }

                else -> false
            }
        }.any { it }
    }
}