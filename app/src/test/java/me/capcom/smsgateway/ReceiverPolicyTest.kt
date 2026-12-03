package me.capcom.smsgateway

import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element

/** Static regression coverage for the receiver configuration. */
class ReceiverPolicyTest {
    private val source = listOf(File("src/main"), File("app/src/main"))
        .first { File(it, "AndroidManifest.xml").isFile }
    private val ns = "http://schemas.android.com/apk/res/android"
    private val kotlinRoot = File(source, "java/me/capcom/smsgateway")

    private fun receiver(name: String): Element {
        val document = DocumentBuilderFactory.newInstance().apply {
            isNamespaceAware = true
            setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
        }.newDocumentBuilder().parse(File(source, "AndroidManifest.xml"))
        val entries = document.getElementsByTagName("receiver")
        return (0 until entries.length).map { entries.item(it) as Element }
            .single { it.getAttributeNS(ns, "name") == name }
    }

    @Test
    fun callbackReceiverIsPrivateAndManifestOnly() {
        assertEquals("false", receiver(".receivers.EventsReceiver").getAttributeNS(ns, "exported"))
        assertFalse(File(kotlinRoot, "App.kt").readText().contains("EventsReceiver.register("))
        assertFalse(File(kotlinRoot, "receivers/EventsReceiver.kt").readText().contains("registerReceiver("))
    }

    @Test
    fun telephonyReceiverPoliciesMatchAcrossRegistrationModes() {
        val cases = listOf(
            Triple("MessagesReceiver", "BROADCAST_SMS", 4),
            Triple("MmsReceiver", "BROADCAST_WAP_PUSH", 2),
        )
        for ((name, permission, count) in cases) {
            val entry = receiver(".modules.receiver." + name)
            assertEquals("true", entry.getAttributeNS(ns, "exported"))
            assertEquals("android.permission." + permission, entry.getAttributeNS(ns, "permission"))
            val calls = File(kotlinRoot, "modules/receiver/" + name + ".kt")
                .readLines().filter { it.trimStart().startsWith("appContext.registerReceiver(") }
            assertEquals(count, calls.size)
            assertTrue(calls.all { it.contains("android.Manifest.permission." + permission) })
        }
    }
}
