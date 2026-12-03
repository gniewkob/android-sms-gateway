package me.capcom.smsgateway

import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element

/** Static configuration regression coverage; no device or backup transport is used. */
class BackupPolicyTest {
    private val source = listOf(File("src/main"), File("app/src/main"))
        .first { File(it, "AndroidManifest.xml").isFile }
    private val androidNs = "http://schemas.android.com/apk/res/android"
    private val domains = setOf(
        "root", "file", "database", "sharedpref", "external",
        "device_root", "device_file", "device_database", "device_sharedpref",
    )

    private fun parse(path: String) = DocumentBuilderFactory.newInstance().apply {
        isNamespaceAware = true
        setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
    }.newDocumentBuilder().parse(File(source, path))

    @Test
    fun manifestDisablesBackupAndReferencesTransferRules() {
        val app = parse("AndroidManifest.xml").getElementsByTagName("application").item(0) as Element
        assertEquals("false", app.getAttributeNS(androidNs, "allowBackup"))
        assertEquals("false", app.getAttributeNS(androidNs, "fullBackupContent"))
        assertEquals("@xml/no_data_extraction", app.getAttributeNS(androidNs, "dataExtractionRules"))
        assertFalse(app.hasAttributeNS(androidNs, "backupAgent"))
    }

    @Test
    fun bothTransferModesExcludeAllSupportedStorageDomains() {
        val root = parse("res/xml/no_data_extraction.xml").documentElement
        assertEquals("data-extraction-rules", root.tagName)
        for (mode in listOf("cloud-backup", "device-transfer")) {
            val sections = root.getElementsByTagName(mode)
            assertEquals(mode, 1, sections.length)
            val section = sections.item(0) as Element
            assertEquals(0, section.getElementsByTagName("include").length)
            val entries = section.getElementsByTagName("exclude")
            val actual = (0 until entries.length).map {
                val entry = entries.item(it) as Element
                assertEquals(".", entry.getAttribute("path"))
                entry.getAttribute("domain")
            }
            assertEquals(domains, actual.toSet())
            assertEquals(domains.size, actual.size)
            assertTrue(actual.isNotEmpty())
        }
    }
}
