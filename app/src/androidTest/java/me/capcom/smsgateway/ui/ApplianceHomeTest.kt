package me.capcom.smsgateway.ui

import android.content.Context
import android.view.WindowManager
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.assertion.ViewAssertions.doesNotExist
import androidx.test.espresso.assertion.ViewAssertions.matches
import androidx.test.espresso.matcher.ViewMatchers.withText
import androidx.test.espresso.matcher.ViewMatchers.withEffectiveVisibility
import androidx.test.espresso.matcher.ViewMatchers.Visibility
import androidx.test.platform.app.InstrumentationRegistry
import me.capcom.smsgateway.BuildConfig
import me.capcom.smsgateway.MainActivity
import me.capcom.smsgateway.R
import me.capcom.smsgateway.modules.messages.MessagesSettings
import me.capcom.smsgateway.modules.settings.PreferencesStorage
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class ApplianceHomeTest {
    @Test fun localSetupScreenHasNoActivationAction() {
        assumeTrue(BuildConfig.APPLIANCE)
        val scenario = ActivityScenario.launch(MainActivity::class.java)
        try {
            onView(withText(R.string.appliance_backend_unverified))
                .check(matches(withEffectiveVisibility(Visibility.VISIBLE)))
            onView(withText(R.string.appliance_stop))
                .check(matches(withEffectiveVisibility(Visibility.VISIBLE)))
            onView(withText(R.string.button_start_service)).check(doesNotExist())
            scenario.onActivity {
                assertTrue(it.window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE != 0)
            }
        } finally {
            scenario.close()
        }
    }

    @Test fun stopPersistsInIsolatedPreferences() {
        assumeTrue(BuildConfig.APPLIANCE)
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "fixture-stop-" + UUID.randomUUID()
        val preferences = context.getSharedPreferences(name, Context.MODE_PRIVATE)
        try {
            val settings = MessagesSettings(PreferencesStorage(preferences, "messages"))
            settings.import(mapOf("emergency_stop" to true))
            assertTrue(MessagesSettings(PreferencesStorage(preferences, "messages")).emergencyStop)
            assertTrue(preferences.getBoolean("messages.emergency_stop", false))
        } finally {
            check(preferences.edit().clear().commit())
        }
    }
}
