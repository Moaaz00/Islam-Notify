package com.islamnotify.athkar.data

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/** Updates saved content once, including built-in items copied into the user's own lists. */
internal object AthkarMigration1To2 : Migration(1, 2) {
    private const val COMBINED_SURAHS = "al_ikhlas_wal_muawwidhatayn"

    override fun migrate(db: SupportSQLiteDatabase) {
        // The earliest v1 builds predated custom translations.
        val hasTranslation = db.query("SELECT * FROM items LIMIT 0").use {
            it.getColumnIndex("customTranslation") >= 0
        }
        if (!hasTranslation) db.execSQL("ALTER TABLE items ADD COLUMN customTranslation TEXT")

        db.execSQL("UPDATE items SET target = 10 WHERE dhikrId = 'as_salat_ala_an_nabi' AND target = 1")
        val affectedLists = db.query(
            "SELECT DISTINCT listId FROM items WHERE dhikrId = ?", arrayOf(COMBINED_SURAHS)
        ).use { cursor -> buildList { while (cursor.moveToNext()) add(cursor.getLong(0)) } }
        for (listId in affectedLists) splitSurahs(db, listId)
    }

    private fun splitSurahs(db: SupportSQLiteDatabase, listId: Long) {
        // Snapshot the displayed order before inserting rows. Edited lists can have position ties.
        val rows = db.query(
            "SELECT id, dhikrId FROM items WHERE listId = ? ORDER BY position, id", arrayOf(listId)
        ).use { cursor ->
            buildList { while (cursor.moveToNext()) add(cursor.getLong(0) to cursor.getString(1)) }
        }
        var position = 0
        for ((itemId, dhikrId) in rows) {
            db.execSQL("UPDATE items SET position = ? WHERE id = ?", arrayOf(position++, itemId))
            if (dhikrId != COMBINED_SURAHS) continue

            db.execSQL("UPDATE items SET dhikrId = 'surah_al_ikhlas' WHERE id = ?", arrayOf(itemId))
            for (surah in listOf("surah_al_falaq", "surah_an_nas")) {
                val newId = db.compileStatement(
                    """INSERT INTO items (listId, position, sectionKey, sourceListKey, dhikrId, target)
                       SELECT listId, ?, sectionKey, sourceListKey, ?, target FROM items WHERE id = ?"""
                ).use { stmt ->
                    stmt.bindLong(1, position++.toLong())
                    stmt.bindString(2, surah)
                    stmt.bindLong(3, itemId)
                    stmt.executeInsert()
                }
                // Each count on the old card represented a recitation of all three surahs.
                db.execSQL(
                    """INSERT INTO progress (itemId, sessionKey, listId, count)
                       SELECT ?, sessionKey, listId, count FROM progress WHERE itemId = ?""",
                    arrayOf(newId, itemId)
                )
            }
        }
    }
}
