package com.stdeel.core

import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import kotlinx.serialization.json.*
import java.io.File

class AndroidDatabase(context: Context) : Sql {
    // path_provider's getApplicationDocumentsDirectory() resolves to app_flutter.
    private val db = SQLiteDatabase.openDatabase(
        File(context.getDir("flutter", Context.MODE_PRIVATE), "stdeel.sqlite").absolutePath,
        null, SQLiteDatabase.CREATE_IF_NECESSARY
    ) { error("数据库损坏，已停止写入并保留原文件") }

    override fun query(sql: String, vararg args: String) = db.rawQuery(sql, args).use { c ->
        val names = c.columnNames
        buildList {
            while (c.moveToNext()) add(buildJsonObject {
                names.forEachIndexed { i, name ->
                    when (c.getType(i)) {
                        Cursor.FIELD_TYPE_INTEGER -> put(name, c.getLong(i))
                        Cursor.FIELD_TYPE_NULL -> put(name, JsonNull)
                        else -> put(name, c.getString(i))
                    }
                }
            })
        }
    }
    override fun exec(sql: String, vararg args: Any?) = db.execSQL(sql, args)
    override fun <T> transaction(block: () -> T): T {
        db.beginTransaction()
        try {
            val result = block()
            db.setTransactionSuccessful()
            return result
        } finally { db.endTransaction() }
    }
    override fun close() = db.close()
}

fun readOldSettings(context: Context) = context.getSharedPreferences("FlutterSharedPreferences", Context.MODE_PRIVATE)
    .all.filterKeys { it.startsWith("flutter.") }.mapKeys { it.key.removePrefix("flutter.") }.mapValues { it.value.toString() }
