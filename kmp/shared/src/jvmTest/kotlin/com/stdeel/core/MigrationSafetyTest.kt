package com.stdeel.core

import kotlin.test.*

class MigrationSafetyTest {
    private val models = """[
        {"baseUrl":"https://example.invalid/v1","apiKey":"  ","modelId":"template"},
        {"baseUrl":"https://example.invalid/v1","apiKey":"fixture","models":[
            {"modelId":"split","solveEnabled":false,"splitEnabled":true},
            {"modelId":"solve"}
        ]}
    ]"""

    @Test fun incompleteTemplatesStayEditableButCannotReceiveQuestions() {
        val items = providers(json(models)).models()
        assertEquals(listOf("template","split","solve"), items.map { it.name })
        assertEquals(listOf("split","solve"), items.filter { it.configured }.map { it.name })
        assertEquals(listOf("solve"), items.filter { it.ready }.map { it.name })
    }

    @Test fun unavailableLegacySourceCanBeRetried() = JdbcDatabase(":memory:").use { db ->
        val settings = SettingsProvider(db)
        val flag = "_kv_migrated_from_prefs_v1"
        settings.load({ null }) { _, _ -> error("no account yet") }
        assertNull(settings.kv[flag])
        db.transaction { settings.kv.set("think_timeout_seconds", "70") }
        settings.load({ mapOf(MODELS to models, "username" to "fixture", "think_timeout_seconds" to "25") }) { _, name ->
            assertEquals("fixture", name)
            "42"
        }
        settings.load({ error("already migrated") }) { _, _ -> error("already bound") }
        assertEquals("1", settings.kv[flag])
        assertEquals(models, settings.kv[MODELS])
        assertEquals("42", settings.kv["user_id"])
        assertEquals("70", settings.kv["think_timeout_seconds"])
    }

    @Test fun sameSecondAnswerVariantsSurviveRepeatedRestore() = JdbcDatabase(":memory:").use { db ->
        db.openSchema()
        val backup = BackupService(SettingsProvider(db))
        val input = """{"answer_papers":[{"id":77,"name":"模拟卷","created_at":10}],
            "answer_library":[
                {"paper_id":77,"question_no":1,"answer":"A","solution":"甲","created_at":11},
                {"paper_id":77,"question_no":1,"answer":"A","solution":"乙","created_at":11},
                {"paper_id":77,"question_no":1,"answer":"A","solution":"乙","knowledge_points":["方程"],"created_at":11},
                {"question_text":"题目","answer":"B","source":"local","created_at":11},
                {"question_text":"题目","answer":"B","source":"cloud","created_at":11}
            ]}"""
        repeat(2) { backup.restore(input) }
        backup.restore(backup.export())
        val answers = db.query("SELECT * FROM answer_library ORDER BY id")
        assertEquals(5, answers.size)
        assertEquals(listOf("甲","乙","乙"), answers.take(3).map { it.str("solution") })
        assertEquals(listOf("方程"), answers[2].tags())
        assertEquals(listOf("local","cloud"), answers.takeLast(2).map { it.str("source") })
        val paper = db.query("SELECT id FROM answer_papers").single().long("id")
        assertTrue(answers.take(3).all { it.long("paper_id") == paper })
    }
}
