package me.capcom.smsgateway.modules.messages

import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import java.lang.reflect.Field
import java.lang.reflect.Type
import java.util.Collections
import java.util.Date
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withTimeoutOrNull
import me.capcom.smsgateway.data.entities.Message
import me.capcom.smsgateway.data.entities.MessageWithRecipients
import me.capcom.smsgateway.data.entities.RecipientState
import me.capcom.smsgateway.domain.ProcessingState
import me.capcom.smsgateway.modules.events.EventBus
import me.capcom.smsgateway.modules.health.domain.Status
import me.capcom.smsgateway.modules.logs.LogsService
import me.capcom.smsgateway.modules.logs.LogsSettings
import me.capcom.smsgateway.modules.logs.db.LogEntriesDao
import me.capcom.smsgateway.modules.logs.db.LogEntry
import me.capcom.smsgateway.modules.settings.KeyValueStorage
import me.capcom.smsgateway.modules.settings.ValueSerializer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * Persistent emergency stop and priority-independent sending limits
 * (gniewkob/android-sms-gateway fork). Synthetic numbers only; no real transport.
 */
internal class EmergencyStopAndLimitsTest {

    private class PendingAwareDao : FakeMessagesDao() {
        override fun getPendingLifo(now: Date): MessageWithRecipients? = pending()
        override fun getPendingFifo(now: Date): MessageWithRecipients? = pending()

        private fun pending(): MessageWithRecipients? {
            val message = messages.values
                .filter { it.state == ProcessingState.Pending }
                .maxByOrNull { it.priority } ?: return null
            return MessageWithRecipients(message, recipients.values.filter { it.messageId == message.id })
        }
    }

    private class FakeLogDao : LogEntriesDao {
        val entries: MutableList<LogEntry> = Collections.synchronizedList(mutableListOf())
        override fun insert(entry: LogEntry) {
            entries += entry
        }

        override suspend fun selectByPeriod(from: Long, to: Long): List<LogEntry> = entries.toList()
        override fun selectLast(): LiveData<List<LogEntry>> = MutableLiveData()
        override suspend fun truncate(until: Long) = Unit
    }

    /**
     * Stands in for SharedPreferences + PreferencesStorage: survives "process restarts" (new
     * service objects) and, like production, parses stored strings by the requested type
     * (Gson, via ValueSerializer) while primitives such as Boolean are returned as stored.
     */
    private class PersistentKv : KeyValueStorage {
        private val map = mutableMapOf<String, Any?>()
        private val serializer = ValueSerializer()

        override fun <T> set(key: String, value: T) {
            map[key] = value
        }

        @Suppress("UNCHECKED_CAST")
        override fun <T> get(key: String, typeOfT: Type): T? = when (val v = map[key]) {
            null -> null
            is String -> serializer.deserialize<T>(v, typeOfT)
            else -> v as T
        }
        override fun remove(key: String) {
            map.remove(key)
        }
    }

    private fun serviceWith(dao: FakeMessagesDao, settings: MessagesSettings, logDao: FakeLogDao = FakeLogDao()): MessagesService {
        val unsafeClass = Class.forName("sun.misc.Unsafe")
        val unsafe = unsafeClass.getDeclaredField("theUnsafe").also { it.isAccessible = true }.get(null)
        val service = unsafeClass.getMethod("allocateInstance", Class::class.java)
            .invoke(unsafe, MessagesService::class.java) as MessagesService

        fun set(field: String, value: Any?) {
            val f = MessagesService::class.java.getDeclaredField(field)
            val offset = unsafeClass.getMethod("objectFieldOffset", Field::class.java).invoke(unsafe, f)
            unsafeClass.getMethod("putObject", Any::class.java, java.lang.Long.TYPE, Any::class.java)
                .invoke(unsafe, service, offset, value)
        }

        val machine = MessageStateService(dao, EventBus())
        set("dao", dao)
        set("machine", machine)
        set("messages", MessagesRepository(dao, machine))
        set("settings", settings)
        set("logsService", LogsService(logDao, LogsSettings(PersistentKv())))
        set("sendMutex", Mutex())
        set("sendWorkerLock", Any())
        return service
    }

    private val phone = "+447700900401"

    //#region Setting
    @Test
    fun emergencyStopRoundTripsThroughSettingsAndPersists() {
        val kv = PersistentKv()
        assertEquals(false, MessagesSettings(kv).emergencyStop)

        assertTrue(MessagesSettings(kv).import(mapOf("emergency_stop" to true)))

        // a new settings object over the same storage = after process death / reboot
        val afterRestart = MessagesSettings(kv)
        assertEquals(true, afterRestart.emergencyStop)
        assertEquals(true, afterRestart.export()["emergency_stop"])
        assertTrue(afterRestart.import(mapOf("emergency_stop" to "false")))
        assertEquals(false, MessagesSettings(kv).emergencyStop)
    }

    @Test
    fun invalidEmergencyStopValueIsRejectedInsteadOfSilentlyReleasing() {
        val kv = PersistentKv()
        MessagesSettings(kv).import(mapOf("emergency_stop" to true))

        try {
            MessagesSettings(kv).import(mapOf("emergency_stop" to "maybe"))
            fail("invalid value must be rejected")
        } catch (_: IllegalArgumentException) {
        }
        assertEquals(true, MessagesSettings(kv).emergencyStop)
    }
    //#endregion

    //#region Emergency stop
    @Test
    fun workerSendsNothingWhileStoppedEvenAfterRestart() = runBlocking {
        val kv = PersistentKv()
        MessagesSettings(kv).import(mapOf("emergency_stop" to true))
        val dao = PendingAwareDao()
        dao.seed("m1", seedRecipients = listOf(phone to ProcessingState.Pending))

        repeat(2) { // two "processes" over the same persisted data and settings
            val logs = FakeLogDao()
            serviceWith(dao, MessagesSettings(kv), logs).sendPendingMessages()
            assertTrue(logs.entries.any { it.message.startsWith("Emergency stop is active") })
        }

        assertEquals(ProcessingState.Pending, dao.recipientState("m1", phone))
        assertEquals(ProcessingState.Pending, dao.storedState("m1"))
        assertTrue("nothing written", dao.recipientHistory.isEmpty())
    }

    @Test
    fun dispatcherGateHoldsWithoutAnyWriteOrHandOff() = runBlocking {
        val dao = FakeMessagesDao()
        dao.seed("m1", seedRecipients = listOf(phone to ProcessingState.Pending))
        var handOffs = 0
        val dispatcher = RecipientDispatcher(MessageStateService(dao, EventBus())) {
            RecipientDispatcher.Hold.EmergencyStop
        }

        val single = dispatcher.dispatch("m1", phone) { handOffs++ }
        val all = dispatcher.dispatchAll("m1") { handOffs++ }

        assertEquals(RecipientDispatcher.Outcome.Held(RecipientDispatcher.Hold.EmergencyStop), single)
        assertEquals(RecipientDispatcher.Outcome.Held(RecipientDispatcher.Hold.EmergencyStop), all)
        assertEquals(0, handOffs)
        assertEquals(ProcessingState.Pending, dao.recipientState("m1", phone))
        assertEquals(0, dao.recipientStateWrites + dao.recipientsBulkWrites)
    }

    @Test
    fun serviceGateReportsEmergencyStopAndHealthWarns() {
        val kv = PersistentKv()
        val service = serviceWith(FakeMessagesDao(), MessagesSettings(kv))
        assertNull(service.holdReason())
        assertEquals(Status.PASS, service.healthCheck().getValue("emergency_stop").status)

        MessagesSettings(kv).import(mapOf("emergency_stop" to true))

        assertEquals(RecipientDispatcher.Hold.EmergencyStop, service.holdReason())
        assertEquals(Status.WARN, service.healthCheck().getValue("emergency_stop").status)
        assertEquals(1L, service.healthCheck().getValue("emergency_stop").observedValue)
    }
    //#endregion

    //#region Limits
    private fun limitedSettings(perMinute: Int): MessagesSettings {
        val settings = MessagesSettings(PersistentKv())
        settings.import(mapOf("limit_period" to "PerMinute", "limit_value" to perMinute))
        return settings
    }

    private fun FakeMessagesDao.recordDispatches(id: String, phones: List<String>, at: Long) {
        phones.forEach { recipientHistory += RecipientState(id, it, ProcessingState.Dispatching, at) }
    }

    @Test
    fun limitCountsHandOffsPerRecipientNotPerMessage() {
        val dao = FakeMessagesDao()
        // ONE message to three recipients, all handed off just now
        dao.recordDispatches("bulk", listOf("+447700900411", "+447700900412", "+447700900413"), System.currentTimeMillis())
        val service = serviceWith(dao, limitedSettings(perMinute = 3))

        assertNotNull("3 hand-offs exhaust a limit of 3 per minute", service.quotaWaitMs())
        assertEquals(RecipientDispatcher.Hold.Quota, service.holdReason())
    }

    @Test
    fun limitHasRoomBelowTheConfiguredValueAndAfterThePeriod() {
        val dao = FakeMessagesDao()
        val now = System.currentTimeMillis()
        dao.recordDispatches("a", listOf("+447700900421", "+447700900422"), now)
        dao.recordDispatches("old", listOf("+447700900423", "+447700900424"), now - 120_000)
        val service = serviceWith(dao, limitedSettings(perMinute = 3))

        assertNull(service.quotaWaitMs())
        assertNull(service.holdReason())
    }

    @Test
    fun expeditedPriorityDoesNotBypassAnExhaustedLimit() = runBlocking {
        val dao = PendingAwareDao()
        dao.recordDispatches("earlier", listOf("+447700900431"), System.currentTimeMillis())
        dao.seed("urgent", seedRecipients = listOf(phone to ProcessingState.Pending))
        dao.messages["urgent"] = dao.messages.getValue("urgent").copy(priority = Message.PRIORITY_EXPEDITED)
        val service = serviceWith(dao, limitedSettings(perMinute = 1))

        // Upstream exempted the first expedited message from the limit and went straight
        // to sending. Now the worker must wait for the limit window instead.
        val finished = withTimeoutOrNull(700) { service.sendPendingMessages() }

        assertNull("worker must still be waiting for the limit", finished)
        assertEquals(ProcessingState.Pending, dao.recipientState("urgent", phone))
        assertTrue("nothing dispatched", dao.recipientHistory.none { it.messageId == "urgent" })
    }
    //#endregion
}
