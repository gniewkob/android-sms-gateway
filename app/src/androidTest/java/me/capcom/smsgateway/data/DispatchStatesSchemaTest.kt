package me.capcom.smsgateway.data

import androidx.room.Room
import androidx.room.testing.MigrationTestHelper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import me.capcom.smsgateway.domain.ProcessingState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Emulator test (gniewkob/android-sms-gateway fork): durable dispatch tracking adds the
 * Dispatching and Unknown enum values without a schema change (states are TEXT), so a
 * database created at the current upstream schema version 25, with rows written by the
 * previous app version, must open unchanged, keep its data, and support the new values
 * and the recovery queries.
 *
 * Runs on the emulator harness (fork-emulator-tests.yml). Synthetic data only.
 */
@RunWith(AndroidJUnit4::class)
class DispatchStatesSchemaTest {

    private val dbName = "dispatch-states-schema-test"

    @get:Rule
    val helper = MigrationTestHelper(
        InstrumentationRegistry.getInstrumentation(),
        AppDatabase::class.java,
    )

    @Test
    fun version25DatabaseWithExistingRowsOpensAndSupportsNewStates() {
        val processedAt = 1_700_000_000_000L
        helper.createDatabase(dbName, 25).apply {
            // rows as written by the previous app version
            execSQL(
                "INSERT INTO Message (id, content, state, createdAt, processedAt) VALUES " +
                        "('old-sent', '{\"text\":\"synthetic\"}', 'Sent', 1000, $processedAt), " +
                        "('old-processed', '{\"text\":\"synthetic\"}', 'Processed', 1000, $processedAt), " +
                        "('old-pending', '{\"text\":\"synthetic\"}', 'Pending', 1000, NULL)"
            )
            execSQL(
                "INSERT INTO MessageRecipient (messageId, phoneNumber, state, error) VALUES " +
                        "('old-sent', '+447700900301', 'Sent', NULL), " +
                        "('old-processed', '+447700900302', 'Processed', NULL), " +
                        "('old-pending', '+447700900303', 'Pending', NULL)"
            )
            execSQL(
                "INSERT INTO RecipientState (messageId, phoneNumber, state, updatedAt) VALUES " +
                        "('old-processed', '+447700900302', 'Processed', $processedAt)"
            )
            close()
        }

        // Open with the current app's database definition and migrations (no migration needed).
        val db = Room.databaseBuilder(
            InstrumentationRegistry.getInstrumentation().targetContext,
            AppDatabase::class.java,
            dbName,
        ).addMigrations(MIGRATION_7_8, MIGRATION_13_14, MIGRATION_21_22)
            .allowMainThreadQueries()
            .build()

        try {
            val dao = db.messagesDao()

            // existing data intact
            assertEquals(ProcessingState.Sent, dao.get("old-sent")?.message?.state)
            assertEquals(ProcessingState.Pending, dao.get("old-pending")?.recipients?.single()?.state)

            // new values round-trip through the TEXT column
            dao.updateRecipientState("old-pending", "+447700900303", ProcessingState.Dispatching, null)
            assertEquals(
                listOf("+447700900303"),
                dao.selectRecipientsInState(ProcessingState.Dispatching.name).map { it.phoneNumber }
            )
            dao.updateRecipientState("old-pending", "+447700900303", ProcessingState.Unknown, "synthetic")
            assertEquals(ProcessingState.Unknown, dao.get("old-pending")?.recipients?.single()?.state)

            // recovery query sees the legacy Processed row by its history timestamp
            val stale = dao.selectProcessedRecipientsBefore(processedAt + 1)
            assertEquals(listOf("+447700900302"), stale.map { it.phoneNumber })
            assertTrue(dao.selectProcessedRecipientsBefore(processedAt).isEmpty())
        } finally {
            db.close()
        }
    }
}
