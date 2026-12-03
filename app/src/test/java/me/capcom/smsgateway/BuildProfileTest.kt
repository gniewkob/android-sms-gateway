package me.capcom.smsgateway

import org.junit.Assert.assertEquals
import org.junit.Test

/** Check the selected build's JVM runtime classpath without initializing Firebase. */
class BuildProfileTest {
    private fun classAvailable(name: String): Boolean = try {
        Class.forName(name, false, javaClass.classLoader)
        true
    } catch (_: ClassNotFoundException) {
        false
    }

    @Test
    fun firebaseClassesMatchSelectedBuildProfile() {
        assertEquals(!BuildConfig.APPLIANCE,
            classAvailable("com.google.firebase.messaging.FirebaseMessaging"))
        assertEquals(!BuildConfig.APPLIANCE,
            classAvailable("me.capcom.smsgateway.services.FirebasePushReceiver"))
    }
}
