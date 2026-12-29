package com.stdeel.core

import kotlinx.serialization.json.*
import kotlin.test.*

class DataTest {
    private fun memory(test: (SettingsProvider) -> Unit) = JdbcDatabase(":memory:").use {
        it.openSchema()
        test(SettingsProvider(it))
    }
    private val model = """[{"baseUrl":"https://example.invalid/v1","apiKey":"fixture","modelId":"math"}]"""

    @Test fun migrationAndStartup() = memory { s ->
        s.load({ mapOf(MODELS to model,"username" to "测试") }) { _, user -> assertEquals("测试",user); "42" }
        val snapshot = s.kv["integrity_snapshot_json"]
        s.load({ error("migration repeated") }) { _, _ -> error("already bound") }
        assertEquals("42",s.kv["user_id"])
        assertEquals(snapshot,s.kv["integrity_snapshot_prev_json"])
        assertEquals(model,s.kv[MODELS])
        assertEquals("math",providers(json(model)).models().single().name)
        assertTrue(s.kv["fault_logs_json"]!!.contains("核查通过"))
    }

    @Test fun corruptPreserved() = memory { s ->
        s.load({ mapOf(MODELS to "{broken") }) { _, _ -> "" }
        assertEquals("{broken",s.kv["ai_combos_json_corrupt"])
        assertEquals("{broken",s.kv[MODELS])
        s.saveModels(providers(json(model)))
        assertEquals("{broken",s.kv["ai_combos_json_prev"])
        assertEquals("math", providers(json("""{"unknown":{"providers":$model}}""")).models().single().name)
    }

    @Test fun restoreAndRoundTrip() = memory { s ->
        val backup = BackupService(s)
        val result = backup.restore("\uFEFF" + """{"ai_providers":$model,"username":"测试",
            "solve_records":[{"questionText":"题","answer":"解","createdAtEpochMs":123000},42],
            "knowledge":[{"knowledgePoint":"方程","correctCount":3}],
            "answer_papers":[{"name":"A","id":45,"created_at":2}],
            "answer_library":[{"paper_id":45,"question_no":1,"answer":"对","created_at":3}]}""")
        assertTrue(result.contains("跳过 1"))
        val out = backup.export()
        memory { other ->
            val db = other.db
            repeat(2) { BackupService(other).restore(out) }
            assertEquals("fixture",providers(json(other.kv[MODELS]!!)).single().str("apiKey"))
            assertEquals("测试",other.kv["username"])
            assertEquals(123L,db.query("SELECT * FROM solve_records").single().long("created_at"))
            assertEquals(3L,db.query("SELECT * FROM knowledge_mastery").single().long("correct_count"))
            assertEquals("A",db.query("SELECT name FROM answer_papers JOIN answer_library ON paper_id=answer_papers.id").single().str("name"))
        }
    }

    @Test fun rejectNewerDatabase() = memory { s ->
        s.db.exec("PRAGMA user_version=9")
        assertFails { s.db.openSchema() }
        assertEquals(9L,s.db.query("PRAGMA user_version").single().long("user_version"))
    }

    @Test fun v1Upgrade() = JdbcDatabase(":memory:").use { db ->
        db.exec("CREATE TABLE solve_records(id INTEGER,user_feedback TEXT,question_text TEXT)")
        db.exec("INSERT INTO solve_records VALUES(1,'none','历史题')")
        db.exec("CREATE TABLE knowledge_mastery(id INTEGER)")
        db.exec("CREATE TABLE answer_library(id INTEGER,question_hash TEXT)")
        db.exec("PRAGMA user_version=1")
        db.openSchema()
        val row = db.query("SELECT * FROM solve_records").single()
        assertEquals("历史题",row.str("question_text"))
        assertEquals("solve",row.str("action_type"))
        assertEquals("未分类",row.str("subject"))
        assertEquals(8L,db.query("PRAGMA user_version").single().long("user_version"))
    }
    @Test fun responses() {
        assertEquals("你好",content("""{"choices":[{"delta":{"content":"你好"}}]}"""))
        assertEquals("结果",content("""{"choices":[{"message":{"content":"结果"}}]}"""))
        assertFailsWith<UserFailure> { content("""{"error":{"message":"failed"}}""") }
    }
}
