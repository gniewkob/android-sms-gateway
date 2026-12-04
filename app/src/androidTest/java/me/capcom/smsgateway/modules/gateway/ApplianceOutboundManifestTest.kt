package me.capcom.smsgateway.modules.gateway

import android.content.ComponentName
import android.content.pm.PackageManager
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import me.capcom.smsgateway.BuildConfig
import me.capcom.smsgateway.modules.ping.services.PingForegroundService
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ApplianceOutboundManifestTest {
    @Suppress("DEPRECATION")
    @Test fun pingComponentMatchesBuildProfile() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val info = context.packageManager.getServiceInfo(
            ComponentName(context, PingForegroundService::class.java),
            PackageManager.GET_DISABLED_COMPONENTS
        )
        assertEquals(!BuildConfig.APPLIANCE, info.enabled)
        assertFalse(info.exported)
    }
}
