package com.stdeel.core

import io.ktor.client.*
import io.ktor.client.engine.mock.*
import io.ktor.http.*
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.*
import kotlin.test.*

class IntegrationTest {
    @Test fun stream() = runBlocking {
        val client = HttpClient(MockEngine { request ->
            assertEquals("/v1/chat/completions",request.url.encodedPath)
            assertEquals("Bearer fixture",request.headers[HttpHeaders.Authorization])
            val payload = request.body.toByteArray().decodeToString()
            assertTrue(payload.contains("data:image/jpeg;base64,AQID"))
            respond("""data: {"choices":[{"delta":{"content":"思"}}]}

                data: {"choices":[{"delta":{"content":"谛"}}]}

                data: [DONE]

            """.replace("                ",""),headers=headersOf("Content-Type","text/event-stream"))
        })
        val m = providers(json("""[{"baseUrl":"https://example.invalid/v1","modelId":"math","apiKey":"fixture"}]""")).models().single()
        val parts = mutableListOf<String>()
        Network(client).use { it.stream(m,"请解答","AQID") { token -> parts.add(token) } }
        assertEquals(listOf("思","谛"),parts)
    }

    @Test fun truncatedAnswerFails() = runBlocking {
        val client = HttpClient(MockEngine { respond("""data: {"choices":[{"delta":{"content":"一半"}}]}""") })
        val m = providers(json("""[{"baseUrl":"https://example.invalid/v1","modelId":"math"}]""")).models().single()
        Network(client).use { n ->
            assertFailsWith<UserFailure> { n.stream(m,"题目",null) {} }
        }
        Unit
    }

    @Test fun syncRecordsAndFeedback() = runBlocking {
        JdbcDatabase(":memory:").use { db ->
            val settings = SettingsProvider(db)
            settings.load({ mapOf("username" to "fixture", "user_id" to "42","device_id" to "dev") }) { _,_ -> "" }
            val records = Records(db)
            val record = records.saveBatch(listOf(Entry("题目","答案",points=listOf("函数")) to null),"测试模型",9,"",null,"solve").single()
            records.feedback(record.str("id"),"wrong")
            records.feedback(record.str("id"),"correct")
            val knowledge = db.query("SELECT * FROM knowledge_mastery").single()
            assertEquals(1L,knowledge.long("correct_count"))
            assertEquals(0L,knowledge.long("wrong_count"))
            db.exec("INSERT INTO pending_deletes(remote_id) VALUES(38)")
            val client = HttpClient(MockEngine { request ->
                if (request.method==HttpMethod.Delete) return@MockEngine respond("",HttpStatusCode.ServiceUnavailable)
                if (request.method == HttpMethod.Post) {
                    val body = Json.parseToJsonElement(request.body.toByteArray().decodeToString()).jsonObject
                    assertEquals("dev:1",body.getValue("records").jsonArray.single().jsonObject.str("client_ref"))
                    respond("""{"items":[{"client_ref":"dev:1","id":12}]}""")
                } else {
                    respond("""{"items":[{"id":38,"question_text":"已删"},
                        {"id":40,"question_text":"云端","answer":"结果","created_at":"2024-05-01T00:00:00Z"}]}""")
                }
            })
            client.use {
                val sync = Sync(settings,client)
                assertEquals("上传 1 条，新增 1 条，失败 1 条",sync.run())
                assertEquals("上传 0 条，新增 0 条，失败 1 条",sync.run())
            }
            assertEquals(2,db.query("SELECT * FROM solve_records").size)
            assertEquals("correct",db.query("SELECT * FROM solve_records WHERE remote_id=12").single().str("user_feedback"))
        }
    }
}
