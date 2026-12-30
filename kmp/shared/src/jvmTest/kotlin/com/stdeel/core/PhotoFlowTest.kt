package com.stdeel.core

import androidx.compose.ui.graphics.ImageBitmap
import io.ktor.client.*
import io.ktor.client.engine.mock.*
import io.ktor.http.*
import kotlinx.coroutines.*
import kotlinx.serialization.json.*
import kotlin.test.*

class PhotoFlowTest {
    @Test fun editToAnswerAndReturnToHistory() = runBlocking {
        val payload = """{"questions":[{"content":"第一题","answer":"答案 A","subject":"生物","knowledge_points":["细胞"]},{"content":"第二题","answer":"答案 B","solution":"步骤"}]}"""
        val http = HttpClient(MockEngine { req ->
            val request = req.body.toByteArray().decodeToString()
            assertTrue(request.contains("data:image/jpeg;base64,AQID"))
            val response = buildJsonObject {
                putJsonArray("choices") { addJsonObject { putJsonObject("message") { put("content",payload) } } }
            }
            respond(response.toString(),headers=headersOf("Content-Type","application/json"))
        })
        val platform = object : Platform {
            override val version = "test"
            override fun open() = JdbcDatabase(":memory:")
            override val cache = object : PhotoCache {
                override fun save(jpeg: ByteArray) = "question.jpg"
                override fun read(path: String): ByteArray? = null
                override fun clear() {}
                override fun size() = 0L
            }
        }
        val w = Workspace(this,platform,Network(http))
        suspend fun settle() = withTimeout(10000) {
            yield()
            while (w.loading || w.busy || w.running) delay(10)
        }
        try {
            settle()
            val cropped = Photo(ImageBitmap(4,4), byteArrayOf(1,2,3))
            w.submitPhoto(cropped)
            assertEquals(Page.Answer,w.page)
            assertSame(cropped,w.photo)
            assertTrue(w.solveError.contains("配置"))
            w.go(Page.Models)
            w.persistProviders(providers(json("""[{"baseUrl":"https://example.invalid/v1","apiKey":"fixture","modelId":"vision","multimodal":true}]""")), "ok")
            settle()
            w.back()
            w.retrySolve()
            settle()
            assertEquals("",w.solveError)
            assertEquals(listOf("第一题","第二题"),w.results.map { it.str("question_text") })
            assertEquals("步骤",w.results.last().str("solution"))
            assertNull(w.photo)
            w.go(Page.History)
            withTimeout(5000) { while(w.rows(Page.History).size!=2) delay(10) }
            w.back()
            assertEquals(Page.Answer,w.page)
            w.back()
            assertEquals(Page.Home,w.page)
        } finally { w.close() }
    }
}
