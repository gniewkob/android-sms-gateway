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
    @Test
    fun localServerClassesMatchSelectedBuildProfile() {
        for (name in listOf(
            "io.netty.handler.codec.http.HttpRequest",
            "com.fasterxml.jackson.databind.ObjectMapper",
            "com.google.common.collect.ImmutableList",
            "com.auth0.jwt.JWT",
            "me.capcom.smsgateway.modules.localserver.auth.JwtService",
            "me.capcom.smsgateway.modules.localserver.routes.MessagesRoutes"
        )) {
            assertEquals(name, !BuildConfig.APPLIANCE, classAvailable(name))
        }
        assertEquals(true, classAvailable("com.google.common.util.concurrent.ListenableFuture"))
    }
}
