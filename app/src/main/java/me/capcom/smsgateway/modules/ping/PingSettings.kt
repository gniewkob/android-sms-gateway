// Modified by the gniewkob/android-sms-gateway fork (2026): disable ancillary ping in appliance profile.
// Upstream: capcom6/android-sms-gateway. Licensed under the Apache License 2.0.
package me.capcom.smsgateway.modules.ping

import me.capcom.smsgateway.BuildConfig
import me.capcom.smsgateway.modules.settings.Exporter
import me.capcom.smsgateway.modules.settings.Importer
import me.capcom.smsgateway.modules.settings.KeyValueStorage
import me.capcom.smsgateway.modules.settings.get

class PingSettings(
    private val storage: KeyValueStorage,
) : Exporter, Importer {
    val enabled: Boolean
        get() = intervalSeconds != null

    var intervalSeconds: Int?
        get() = if (BuildConfig.APPLIANCE) null else storage.get<Int>(INTERVAL_SECONDS)?.takeIf { it > 0 }
        set(value) { if (!BuildConfig.APPLIANCE) storage.set(INTERVAL_SECONDS, value) }

    companion object {
        private const val INTERVAL_SECONDS = "interval_seconds"
    }

    override fun export(): Map<String, *> {
        return mapOf(
            INTERVAL_SECONDS to intervalSeconds,
        )
    }

    override fun import(data: Map<String, *>): Boolean {
        if (BuildConfig.APPLIANCE) return false
        return data.map { (key, value) ->
            when (key) {
                INTERVAL_SECONDS -> {
                    val newValue = value?.toString()?.toFloat()?.toInt()?.takeIf { it > 0 }
                    val changed = this.intervalSeconds != newValue

                    storage.set(
                        key,
                        newValue?.toString()
                    )

                    changed
                }

                else -> false
            }
        }.any { it }
    }
}