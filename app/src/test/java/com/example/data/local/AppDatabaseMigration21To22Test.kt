package com.example.data.local

import android.content.Context
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/**
 * v1.0.11 (F4): MIGRATION_21_22 had zero tests. These tests run the real
 * migration SQL against a real SQLite database file, and prove the
 * loud-failure path: a database older than v21 FAILS at open instead of
 * being silently wiped (there is deliberately no
 * fallbackToDestructiveMigration anywhere on the production path).
 *
 * The v21 schema is recreated here by hand because the repo keeps
 * exportSchema=false and no schema history is committed, so no 1..21
 * migration chain exists to run through Room itself.
 */
@RunWith(RobolectricTestRunner::class)
@Config
class AppDatabaseMigration21To22Test {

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

    /** Builds a v21 database file: notifications WITHOUT ownerUserId + a crashes row. */
    private fun createVersion21Database(file: File) {
        val helper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(file.absolutePath)
                .callback(object : SupportSQLiteOpenHelper.Callback(21) {
                    override fun onCreate(db: SupportSQLiteDatabase) {
                        db.execSQL(
                            "CREATE TABLE IF NOT EXISTS `notifications` (" +
                                "`id` TEXT NOT NULL, `projectId` TEXT NOT NULL, " +
                                "`title` TEXT NOT NULL, `message` TEXT NOT NULL, " +
                                "`type` TEXT NOT NULL, `targetCrashId` TEXT, " +
                                "`isRead` INTEGER NOT NULL, `timestamp` INTEGER NOT NULL, " +
                                "PRIMARY KEY(`id`))"
                        )
                        db.execSQL(
                            "CREATE TABLE IF NOT EXISTS `crashes` (" +
                                "`id` TEXT NOT NULL, `message` TEXT NOT NULL, " +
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
                "INSERT INTO notifications (id, projectId, title, message, type, targetCrashId, isRead, timestamp) " +
                    "VALUES ('n1', 'p1', 't', 'legacy notification', 'CRASH_ALERT', NULL, 0, 1000)"
            )
            db.execSQL(
                "INSERT INTO notifications (id, projectId, title, message, type, targetCrashId, isRead, timestamp) " +
                    "VALUES ('n2', 'p1', 't2', 'second legacy row', 'FIX_READY', NULL, 1, 2000)"
            )
            db.execSQL("INSERT INTO crashes (id, message) VALUES ('c1', 'must survive the migration')")
        }
        helper.close()
    }

    private fun openRaw(file: File): SupportSQLiteDatabase {
        val helper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(file.absolutePath)
                .callback(object : SupportSQLiteOpenHelper.Callback(21) {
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
    fun `migration 21 to 22 adds ownerUserId purges legacy notifications and preserves other tables`() {
        val file = dbFile("migration-21-22-test.db")
        createVersion21Database(file)

        openRaw(file).use { db ->
            AppDatabase.MIGRATION_21_22.migrate(db)

            // ownerUserId column exists now.
            val columns = mutableListOf<String>()
            db.query("PRAGMA table_info(notifications)").use { cursor ->
                val nameIndex = cursor.getColumnIndex("name")
                while (cursor.moveToNext()) {
                    columns += cursor.getString(nameIndex)
                }
            }
            assertTrue("ownerUserId column missing after migration: $columns", "ownerUserId" in columns)

            // Legacy notification rows are purged (no trustworthy owner).
            db.query("SELECT COUNT(*) FROM notifications").use { cursor ->
                assertTrue(cursor.moveToFirst())
                assertEquals(0, cursor.getInt(0))
            }

            // Unrelated tables are untouched by the migration.
            db.query("SELECT message FROM crashes WHERE id = 'c1'").use { cursor ->
                assertTrue(cursor.moveToFirst())
                assertEquals("must survive the migration", cursor.getString(0))
            }
        }
    }

    @Test
    fun `migration object declares the 21 to 22 path`() {
        assertEquals(21, AppDatabase.MIGRATION_21_22.startVersion)
        assertEquals(22, AppDatabase.MIGRATION_21_22.endVersion)
    }

    @Test
    fun `database older than v21 fails loudly instead of being silently wiped`() {
        val file = dbFile("migration-too-old-test.db")
        // A version-20 database with no migration path to 22.
        val helper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(file.absolutePath)
                .callback(object : SupportSQLiteOpenHelper.Callback(20) {
                    override fun onCreate(db: SupportSQLiteDatabase) = Unit
                    override fun onUpgrade(
                        db: SupportSQLiteDatabase,
                        oldVersion: Int,
                        newVersion: Int
                    ) = Unit
                })
                .build()
        )
        helper.writableDatabase.close()
        helper.close()

        // The production builder registers MIGRATION_21_22 and
        // MIGRATION_22_23 and no destructive fallback: opening a v20 DB
        // (no migration path to 23) must throw, not wipe and succeed.
        // This test builds its own builder with only MIGRATION_21_22 to
        // prove the v20 failure path itself.
        val db = Room.databaseBuilder(context, AppDatabase::class.java, file.absolutePath)
            .addMigrations(AppDatabase.MIGRATION_21_22)
            .build()
        assertThrows(IllegalStateException::class.java) {
            db.openHelper.writableDatabase
        }
        db.close()
    }
}
