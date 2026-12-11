package com.islamnotify.athkar.data

import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class AthkarMigrationTest {
    @Test
    fun upgradesTargetsAndSplitsSurahsWithoutLosingEditsOrProgress() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "athkar-migration-${UUID.randomUUID()}.db"
        suspend fun withDatabase(block: suspend (AthkarDatabase) -> Unit) {
            val room = Room.databaseBuilder(context, AthkarDatabase::class.java, name)
                .addMigrations(AthkarMigration1To2)
                .build()
            try {
                block(room)
            } finally {
                room.close()
            }
        }

        try {
            withDatabase { room ->
                val db = room.openHelper.writableDatabase
                db.execSQL("INSERT INTO lists VALUES (1, NULL, 'My list', 0), (2, 'morning', NULL, 1)")
                db.execSQL(
                    """INSERT INTO items (id, listId, position, sectionKey, sourceListKey, dhikrId, target) VALUES
                       (11, 1, 0, NULL, 'morning', 'as_salat_ala_an_nabi', 1),
                       (12, 1, 0, 'other', 'sleep', 'al_ikhlas_wal_muawwidhatayn', 7),
                       (13, 1, 0, NULL, 'tasabih.all', 'as_salat_ala_an_nabi', 100),
                       (14, 1, 4, NULL, 'morning', 'as_salat_ala_an_nabi', 5),
                       (15, 1, 7, NULL, NULL, NULL, 1),
                       (16, 2, 0, 'other', 'morning', 'as_salat_ala_an_nabi', 1)"""
                )
                db.execSQL("UPDATE items SET customText = 'my text', customTranslation = 'my translation' WHERE id = 15")
                db.execSQL("INSERT INTO progress VALUES (11, 'day', 1, 1), (12, 'day', 1, 2), (12, 'other-day', 1, 3)")
            }
            // v1 and v2 have the same tables. Reopen this saved fixture as a v1 installation.
            SQLiteDatabase.openDatabase(context.getDatabasePath(name).path, null, SQLiteDatabase.OPEN_READWRITE)
                .use { it.version = 1 }

            withDatabase { room ->
                val dao = room.dao()
                val rows = dao.getItems(1)
                assertEquals(listOf(10, 7, 7, 7, 100, 5, 1), rows.map { it.target })
                assertEquals(listOf(11L, 12L, 13L, 14L, 15L), rows.filter { it.id <= 16 }.map { it.id })
                assertEquals(10, dao.getItems(2).single().target)
                assertEquals("my translation", rows.last().customTranslation)
                val surahs = rows.subList(1, 4)
                assertEquals(listOf("surah_al_ikhlas", "surah_al_falaq", "surah_an_nas"), surahs.map { it.dhikrId })
                for (row in surahs) {
                    assertEquals("other", row.sectionKey)
                    assertEquals("sleep", row.sourceListKey)
                    assertEquals(mapOf("day" to 2, "other-day" to 3),
                        dao.getProgressOfItem(row.id).associate { it.sessionKey to it.count })
                }
                assertEquals(1, dao.getProgressOfItem(11).single().count)
                dao.updateTarget(11, 1)
            }
            withDatabase { room -> assertEquals(1, room.dao().getItem(11)!!.target) }
        } finally {
            context.deleteDatabase(name)
        }
        Unit
    }
}
