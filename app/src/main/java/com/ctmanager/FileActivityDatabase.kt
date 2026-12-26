package com.ctmanager

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

/**
 * Local SQLite storage for CT Manager file-operation history.
 * Records stay on-device and are not uploaded.
 */
class FileActivityDatabase(context: Context) :
    SQLiteOpenHelper(context, "ct_manager.db", null, 1) {

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """CREATE TABLE file_activity (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                action TEXT NOT NULL,
                item_name TEXT NOT NULL,
                item_uri TEXT NOT NULL,
                created_at INTEGER NOT NULL
            )""".trimIndent()
        )
        db.execSQL("CREATE INDEX idx_file_activity_created_at ON file_activity(created_at DESC)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        // Add future schema migrations here. Existing user data is preserved.
    }

    fun record(action: String, name: String, uri: String) {
        val values = ContentValues().apply {
            put("action", action)
            put("item_name", name)
            put("item_uri", uri)
            put("created_at", System.currentTimeMillis())
        }
        writableDatabase.insert("file_activity", null, values)
    }

    fun recent(limit: Int = 50): List<String> {
        val rows = mutableListOf<String>()
        readableDatabase.query(
            "file_activity",
            arrayOf("action", "item_name", "created_at"),
            null, null, null, null,
            "created_at DESC",
            limit.toString()
        ).use { cursor ->
            while (cursor.moveToNext()) {
                val action = cursor.getString(0)
                val name = cursor.getString(1)
                val time = android.text.format.DateFormat.format(
                    "yyyy-MM-dd HH:mm", cursor.getLong(2)
                )
                rows.add("$time  •  $action  •  $name")
            }
        }
        return rows
    }
}
