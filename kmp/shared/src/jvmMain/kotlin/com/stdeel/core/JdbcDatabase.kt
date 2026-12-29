package com.stdeel.core

import java.sql.DriverManager
import kotlinx.serialization.json.*

class JdbcDatabase(path: String) : Sql {
    private val db = DriverManager.getConnection("jdbc:sqlite:$path")
    override fun query(sql: String, vararg args: String) = db.prepareStatement(sql).use { stmt ->
        args.forEachIndexed { i, arg -> stmt.setString(i+1, arg) }
        stmt.executeQuery().use { rs ->
            val meta = rs.metaData
            buildList {
                while (rs.next()) add(buildJsonObject {
                    for (i in 1..meta.columnCount) {
                        val name = meta.getColumnLabel(i)
                        when (val v = rs.getObject(i)) {
                            is Number -> put(name, v)
                            null -> put(name, JsonNull)
                            else -> put(name, v.toString())
                        }
                    }
                })
            }
        }
    }
    override fun exec(sql: String, vararg args: Any?) {
        db.prepareStatement(sql).use { stmt ->
            args.forEachIndexed { i, arg -> stmt.setObject(i+1, arg) }
            stmt.execute()
        }
    }
    override fun <T> transaction(block: () -> T): T {
        db.autoCommit = false
        try {
            val result = block()
            db.commit()
            return result
        } catch (t: Throwable) {
            db.rollback()
            throw t
        } finally { db.autoCommit = true }
    }
    override fun close() = db.close()
}
