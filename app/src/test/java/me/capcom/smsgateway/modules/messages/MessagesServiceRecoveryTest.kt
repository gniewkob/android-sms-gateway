// Modified by the gniewkob/android-sms-gateway fork (2026): settings wake scheduling regression coverage.
// Upstream: capcom6/android-sms-gateway. Licensed under the Apache License 2.0.
package me.capcom.smsgateway.modules.messages

import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import java.lang.reflect.Field
import java.lang.reflect.Type
import java.util.Collections
import java.util.Date
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import me.capcom.smsgateway.data.entities.MessageWithRecipients
import me.capcom.smsgateway.domain.ProcessingState
import me.capcom.smsgateway.modules.events.EventBus
import me.capcom.smsgateway.modules.logs.LogsService
import me.capcom.smsgateway.modules.logs.LogsSettings
import me.capcom.smsgateway.modules.logs.db.LogEntriesDao
import me.capcom.smsgateway.modules.logs.db.LogEntry
import me.capcom.smsgateway.modules.settings.KeyValueStorage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The worker entry point [MessagesService.sendPendingMessages] resolves interrupted
 * dispatches to Unknown before it sends anything, and a held send mutex (another worker
 * of this process dispatching) suppresses recovery (gniewkob/android-sms-gateway fork).
 */
internal class MessagesServiceRecoveryTest {

    private class PendingAwareDao : FakeMessagesDao() {
        override fun getPendingLifo(now: Date): MessageWithRecipients? = pending()
        override fun getPendingFifo(now: Date): MessageWithRecipients? = pending()

        private fun pending(): MessageWithRecipients? {
            val message = messages.values.firstOrNull { it.state == ProcessingState.Pending } ?: return null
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

    private class InMemoryKv : KeyValueStorage {
        private val map = mutableMapOf<String, Any?>()
        override fun <T> set(key: String, value: T) {
            map[key] = value
        }

        @Suppress("UNCHECKED_CAST")
        override fun <T> get(key: String, typeOfT: Type): T? = map[key] as T?
        override fun remove(key: String) {
            map.remove(key)
        }
    }

    /** Same Unsafe allocation as MessagesServiceSendRaceTest (constructor touches Android APIs). */
    private fun serviceWith(dao: FakeMessagesDao, logDao: FakeLogDao, mutex: Mutex): MessagesService {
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
        set("settings", MessagesSettings(InMemoryKv()))
        set("logsService", LogsService(logDao, LogsSettings(InMemoryKv())))
        set("sendMutex", mutex)
        set("sendWorkerLock", Any())
        return service
    }

    @Test
    fun workerResolvesInterruptedDispatchToUnknownBeforeSending() = runBlocking {
        val dao = PendingAwareDao()
        // leftover of a process death between the dispatch marker and the Processed write
        dao.seed("m1", ProcessingState.Dispatching, listOf("+447700900201" to ProcessingState.Dispatching))
        val logs = FakeLogDao()

        serviceWith(dao, logs, Mutex()).sendPendingMessages()

        assertEquals(ProcessingState.Unknown, dao.recipientState("m1", "+447700900201"))
        assertEquals(ProcessingState.Unknown, dao.storedState("m1"))
        assertFalse("never reset to Pending", dao.recipientHistory.any { it.state == ProcessingState.Pending })
        assertTrue(logs.entries.any { it.message == "Recipients resolved to Unknown (not resent)" })
    }

    @Test
    fun workerSchedulesAWakeUpForTheConfirmationWindowWithoutNewTraffic() {
        val dao = PendingAwareDao()
        val service = serviceWith(dao, FakeLogDao(), Mutex())
        val now = System.currentTimeMillis()
        assertEquals(null, service.nextWakeUpAt(now))

        dao.seed("m1", ProcessingState.Processed, listOf("+447700900203" to ProcessingState.Processed), processedAt = now)

        assertEquals(now + DispatchRecovery.DEFAULT_CONFIRMATION_WINDOW_MS + 1_000L, service.nextWakeUpAt(now))
    }

    @Test
    fun settingsWakeRequestsImmediateReplacementAndKeepsCurrentExpiry() {
        val dao = PendingAwareDao()
        val mutex = Mutex()
        val service = serviceWith(dao, FakeLogDao(), mutex)
        val now = System.currentTimeMillis()
        dao.seed("m1", ProcessingState.Processed, listOf("+447700900204" to ProcessingState.Processed), processedAt = now)
        val oldGeneration = service.currentSettingsWakeGeneration()
        val requests = mutableListOf<Pair<Boolean, Long>>()

        // Even when another dispatch is in flight, the wake request does not
        // change its state. The replacement worker uses the existing send mutex.
        check(mutex.tryLock())
        try {
            service.requestSettingsWake { force, at -> requests.add(force to at) }
            assertEquals(listOf(true to 0L), requests)
            assertEquals(ProcessingState.Processed, dao.storedState("m1"))
        } finally {
            mutex.unlock()
        }

        // A superseded worker must not replace the immediate request with
        // its stale delayed wake-up, even if cancellation has not arrived yet.
        val wakeUps = mutableListOf<Long>()
        service.scheduleNextWakeUp(oldGeneration, { true }) { wakeUps.add(it) }
        assertTrue(wakeUps.isEmpty())

        // The current worker still reconciles unconfirmed messages on schedule.
        service.scheduleNextWakeUp(service.currentSettingsWakeGeneration(), { true }) { wakeUps.add(it) }
        assertEquals(listOf(now + DispatchRecovery.DEFAULT_CONFIRMATION_WINDOW_MS + 1_000L), wakeUps)
    }

    @Test
    fun cancelledPassDoesNotScheduleAnotherWakeUp() {
        val dao = PendingAwareDao()
        val service = serviceWith(dao, FakeLogDao(), Mutex())
        val now = System.currentTimeMillis()
        dao.seed("m1", ProcessingState.Processed, listOf("+447700900205" to ProcessingState.Processed), processedAt = now)
        val wakeUps = mutableListOf<Long>()
        service.scheduleNextWakeUp(service.currentSettingsWakeGeneration(), { false }) { wakeUps.add(it) }
        assertTrue(wakeUps.isEmpty())
    }

    @Test
    fun recoveryIsSkippedWhileAnotherWorkerOfThisProcessHoldsTheSendMutex() = runBlocking {
        val dao = PendingAwareDao()
        // an IN-FLIGHT dispatch of another worker in this process
        dao.seed("m1", ProcessingState.Dispatching, listOf("+447700900202" to ProcessingState.Dispatching))
        val mutex = Mutex()
        mutex.lock()

        serviceWith(dao, FakeLogDao(), mutex).sendPendingMessages()

        assertEquals(ProcessingState.Dispatching, dao.recipientState("m1", "+447700900202"))
        mutex.unlock()
    }
}
