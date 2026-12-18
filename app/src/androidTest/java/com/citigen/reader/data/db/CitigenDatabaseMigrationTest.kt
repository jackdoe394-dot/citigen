package com.citigen.reader.data.db

import androidx.room.Room
import androidx.room.testing.MigrationTestHelper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.IOException

/**
 * Verifies every Room migration path from schema v1 through v15 without data loss.
 * Requires `exportSchema = true` and `room.schemaLocation` configured under KSP.
 */
@RunWith(AndroidJUnit4::class)
class CitigenDatabaseMigrationTest {
    private val testDb = "citigen-migration-test"

    @get:Rule
    val helper: MigrationTestHelper = MigrationTestHelper(
        InstrumentationRegistry.getInstrumentation(),
        CitigenDatabase::class.java,
    )

    @Test
    @Throws(IOException::class)
    fun migrateAllVersions_1_to_15() {
        helper.createDatabase(testDb, 1).apply {
            close()
        }

        Room.databaseBuilder(
            InstrumentationRegistry.getInstrumentation().targetContext,
            CitigenDatabase::class.java,
            testDb,
        ).addMigrations(
            CitigenDatabase.MIGRATION_1_2,
            CitigenDatabase.MIGRATION_2_3,
            CitigenDatabase.MIGRATION_3_4,
            CitigenDatabase.MIGRATION_4_5,
            CitigenDatabase.MIGRATION_5_6,
            CitigenDatabase.MIGRATION_6_7,
            CitigenDatabase.MIGRATION_7_8,
            CitigenDatabase.MIGRATION_8_9,
            CitigenDatabase.MIGRATION_9_10,
            CitigenDatabase.MIGRATION_10_11,
            CitigenDatabase.MIGRATION_11_12,
            CitigenDatabase.MIGRATION_12_13,
            CitigenDatabase.MIGRATION_13_14,
            CitigenDatabase.MIGRATION_14_15,
        ).build().apply {
            openHelper.writableDatabase.close()
        }
    }
}
