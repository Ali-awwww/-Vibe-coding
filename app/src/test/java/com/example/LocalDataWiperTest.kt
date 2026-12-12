package com.example

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.AppDatabase
import com.example.data.local.LocalDataWiper
import com.example.domain.model.Project
import java.io.File
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config
class LocalDataWiperTest {

    @Test
    fun wipeClearsRoomPreferencesAndCache() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val database = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            database.crashDao().insertProject(Project(id = "p1", name = "مشروع", ownerId = "u1"))
            assertEquals(1, database.crashDao().getProjects().first().size)

            val knownPrefs = context.getSharedPreferences("app_update_check", Context.MODE_PRIVATE)
            knownPrefs.edit().putString("k", "v").commit()
            val customPrefs = context.getSharedPreferences("custom_prefs", Context.MODE_PRIVATE)
            customPrefs.edit().putString("k", "v").commit()

            val cacheFile = File(context.cacheDir, "reports/report.txt").apply {
                parentFile?.mkdirs()
                writeText("تقرير")
            }
            assertTrue(cacheFile.exists())

            assertTrue(LocalDataWiper.wipe(context, database))

            assertTrue(database.crashDao().getProjects().first().isEmpty())
            assertNull(knownPrefs.getString("k", null))
            assertNull(customPrefs.getString("k", null))
            assertFalse(cacheFile.exists())
        } finally {
            database.close()
        }
    }
}
