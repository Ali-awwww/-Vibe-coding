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

@RunWith(RobolectricTestRunner::class)
@Config
class AppDatabaseMigration23To24Test {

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

    private fun databaseFile(name: String): File =
        File(context.filesDir, name).also { filesToDelete += it }

    private fun createVersion23Database(file: File) {
        val helper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(file.absolutePath)
                .callback(object : SupportSQLiteOpenHelper.Callback(23) {
                    override fun onCreate(db: SupportSQLiteDatabase) {
                        db.execSQL(
                            """
                            CREATE TABLE IF NOT EXISTS issues (
                                id TEXT NOT NULL PRIMARY KEY,
                                projectId TEXT NOT NULL,
                                applicationId TEXT NOT NULL,
                                title TEXT NOT NULL,
                                subtitle TEXT NOT NULL,
                                fingerprint TEXT NOT NULL,
                                severity TEXT NOT NULL,
                                status TEXT NOT NULL,
                                occurrenceCount INTEGER NOT NULL,
                                affectedUsers INTEGER NOT NULL,
                                firstSeen INTEGER NOT NULL,
                                lastOccurrence INTEGER NOT NULL,
                                affectedVersions TEXT NOT NULL,
                                source TEXT,
                                diagnosisResult TEXT,
                                trend REAL NOT NULL,
                                mostAffectedOs TEXT NOT NULL,
                                mostAffectedDevice TEXT NOT NULL
                            )
                            """.trimIndent()
                        )
                        db.execSQL(
                            """
                            INSERT INTO issues (
                                id, projectId, applicationId, title, subtitle, fingerprint,
                                severity, status, occurrenceCount, affectedUsers, firstSeen,
                                lastOccurrence, affectedVersions, source, diagnosisResult,
                                trend, mostAffectedOs, mostAffectedDevice
                            ) VALUES (
                                'shared-issue', 'project-a', '', 'Existing issue', '', '',
                                'HIGH', 'NEW', 3, 2, 100, 200, '', 'SENTRY', NULL,
                                0.0, '', ''
                            )
                            """.trimIndent()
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
        helper.writableDatabase
        helper.close()
    }

    private fun openRaw(file: File): SupportSQLiteDatabase {
        val helper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(file.absolutePath)
                .callback(object : SupportSQLiteOpenHelper.Callback(23) {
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
    fun migrationPreservesExistingIssuesAndAllowsDuplicateDocumentIdsAcrossProjects() {
        val file = databaseFile("migration-23-24-test.db")
        createVersion23Database(file)

        openRaw(file).use { db ->
            AppDatabase.MIGRATION_23_24.migrate(db)

            val primaryKeyOrder = mutableMapOf<String, Int>()
            db.query("PRAGMA table_info(issues)").use { cursor ->
                val nameIndex = cursor.getColumnIndexOrThrow("name")
                val primaryKeyIndex = cursor.getColumnIndexOrThrow("pk")
                while (cursor.moveToNext()) {
                    primaryKeyOrder[cursor.getString(nameIndex)] = cursor.getInt(primaryKeyIndex)
                }
            }
            assertEquals(1, primaryKeyOrder["id"])
            assertEquals(2, primaryKeyOrder["projectId"])

            db.query(
                "SELECT title, status, occurrenceCount FROM issues WHERE projectId = 'project-a' AND id = 'shared-issue'"
            ).use { cursor ->
                assertTrue(cursor.moveToFirst())
                assertEquals("Existing issue", cursor.getString(0))
                assertEquals("NEW", cursor.getString(1))
                assertEquals(3, cursor.getInt(2))
            }

            db.execSQL(
                """
                INSERT INTO issues (
                    id, projectId, applicationId, title, subtitle, fingerprint,
                    severity, status, occurrenceCount, affectedUsers, firstSeen,
                    lastOccurrence, affectedVersions, source, diagnosisResult,
                    trend, mostAffectedOs, mostAffectedDevice
                ) VALUES (
                    'shared-issue', 'project-b', '', 'Second project issue', '', '',
                    'LOW', 'INVESTIGATING', 1, 1, 300, 400, '', 'BUGSNAG', NULL,
                    0.0, '', ''
                )
                """.trimIndent()
            )
            db.query("SELECT COUNT(*) FROM issues WHERE id = 'shared-issue'").use { cursor ->
                assertTrue(cursor.moveToFirst())
                assertEquals(2, cursor.getInt(0))
            }
        }
    }

    @Test
    fun migrationObjectDeclaresThe23To24Path() {
        assertEquals(23, AppDatabase.MIGRATION_23_24.startVersion)
        assertEquals(24, AppDatabase.MIGRATION_23_24.endVersion)
    }
}
