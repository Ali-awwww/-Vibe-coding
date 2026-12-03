package com.example.data.local

import android.content.Context
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/**
 * v1.0.12 (D10): MIGRATION_22_23 adds the firstAidStepsTried column to
 * the crashes table so the first-aid steps tried before a crash survive
 * with the stored CrashReport. Same direct-migrate pattern as the 21→22
 * test: the real migration SQL runs against a real SQLite file built by
 * hand at v22 (exportSchema=false, no schema history is committed).
 */
@RunWith(RobolectricTestRunner::class)
@Config
class AppDatabaseMigration22To23Test {

    private lateinit var context: Context
    private val filesToDelete = mutableListOf<File>()

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
    }

    @After
    fun tearDown() {
        filesToDelete.forEach { runCatching { it.delete() } }
    }

    private fun dbFile(name: String): File {
        val file = File(context.filesDir, name)
        filesToDelete += file
        return file
    }

    /** Builds a v22 database file: crashes table WITHOUT firstAidStepsTried + one row. */
    private fun createVersion22Database(file: File) {
        val helper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(file.absolutePath)
                .callback(object : SupportSQLiteOpenHelper.Callback(22) {
                    override fun onCreate(db: SupportSQLiteDatabase) {
                        db.execSQL(
                            "CREATE TABLE IF NOT EXISTS `crashes` (" +
                                "`id` TEXT NOT NULL, `applicationId` TEXT NOT NULL, " +
                                "`projectId` TEXT NOT NULL, `exceptionType` TEXT NOT NULL, " +
                                "`message` TEXT NOT NULL, `stackTrace` TEXT NOT NULL, " +
                                "`deviceModel` TEXT NOT NULL, `osVersion` TEXT NOT NULL, " +
                                "`appVersion` TEXT NOT NULL, `timestamp` INTEGER NOT NULL, " +
                                "`isResolved` INTEGER NOT NULL, `severity` TEXT NOT NULL, " +
                                "`userId` TEXT NOT NULL, `source` TEXT, " +
                                "`isSimulatedQaReport` INTEGER NOT NULL, " +
                                "PRIMARY KEY(`id`))"
                        )
                    }

                    override fun onUpgrade(
                        db: SupportSQLiteDatabase,
                        oldVersion: Int,
                        newVersion: Int
                    ) = Unit
                })
                .build()
        )
        helper.writableDatabase.use { db ->
            db.execSQL(
                "INSERT INTO crashes (id, applicationId, projectId, exceptionType, message, " +
                    "stackTrace, deviceModel, osVersion, appVersion, timestamp, isResolved, " +
                    "severity, userId, source, isSimulatedQaReport) VALUES " +
                    "('c1', 'com.example.target', '', 'java.lang.NullPointerException', 'boom', " +
                    "'trace', 'Pixel', 'Android 14', '1.0', 1000, 0, 'HIGH', 'u1', NULL, 0)"
            )
        }
        helper.close()
    }

    private fun openRaw(file: File): SupportSQLiteDatabase {
        val helper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(file.absolutePath)
                .callback(object : SupportSQLiteOpenHelper.Callback(22) {
                    override fun onCreate(db: SupportSQLiteDatabase) = Unit
                    override fun onUpgrade(
                        db: SupportSQLiteDatabase,
                        oldVersion: Int,
                        newVersion: Int
                    ) = Unit
                })
                .build()
        )
        return helper.writableDatabase
    }

    @Test
    fun `migration 22 to 23 adds firstAidStepsTried and preserves crash rows`() {
        val file = dbFile("migration-22-23-test.db")
        createVersion22Database(file)

        openRaw(file).use { db ->
            AppDatabase.MIGRATION_22_23.migrate(db)

            // firstAidStepsTried column exists now.
            val columns = mutableListOf<String>()
            db.query("PRAGMA table_info(crashes)").use { cursor ->
                val nameIndex = cursor.getColumnIndex("name")
                while (cursor.moveToNext()) {
                    columns += cursor.getString(nameIndex)
                }
            }
            assertTrue("firstAidStepsTried column missing after migration: $columns", "firstAidStepsTried" in columns)

            // The pre-existing crash row survives, with an empty default.
            db.query("SELECT message, firstAidStepsTried FROM crashes WHERE id = 'c1'").use { cursor ->
                assertTrue(cursor.moveToFirst())
                assertEquals("boom", cursor.getString(0))
                assertEquals("", cursor.getString(1))
            }

            // A row can now store the tried steps.
            db.execSQL("UPDATE crashes SET firstAidStepsTried = 'FORCE_STOP,CLEAR_CACHE' WHERE id = 'c1'")
            db.query("SELECT firstAidStepsTried FROM crashes WHERE id = 'c1'").use { cursor ->
                assertTrue(cursor.moveToFirst())
                assertEquals("FORCE_STOP,CLEAR_CACHE", cursor.getString(0))
            }
        }
    }

    @Test
    fun `migration object declares the 22 to 23 path`() {
        assertEquals(22, AppDatabase.MIGRATION_22_23.startVersion)
        assertEquals(23, AppDatabase.MIGRATION_22_23.endVersion)
    }
}
