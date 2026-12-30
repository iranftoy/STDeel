package com.stdeel.core

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.*
import io.ktor.http.HttpHeaders
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.*
import kotlin.test.*

class ModelPersistenceTest {
    @Test fun discoveryUsesProviderRoot() = runBlocking {
        val provider = providerEdit(null, "本地测试", "https://example.invalid/v1/chat/completions", "fixture", emptyList())
        val client = HttpClient(MockEngine { request ->
            assertEquals("/v1/models", request.url.encodedPath)
            assertEquals("Bearer fixture", request.headers[HttpHeaders.Authorization])
            respond("""{"data":[{"id":"text"},{"id":"image"},{"id":"text"},{}]}""")
        })
        Network(client).use { network ->
            assertEquals(listOf("image","text"), network.listModelIds(provider))
        }
    }

    @Test fun modelEditRotatesPreviousAndRoundTrips() {
        JdbcDatabase(":memory:").use { db ->
            db.openSchema()
            val settings = SettingsProvider(db)
            val model = defaultModel(emptyList(), emptyList(), "first")
            val first = providerEdit(null, "测试", "https://example.invalid/v1", "fixture", listOf(model))
            settings.saveModels(listOf(first))
            val previous = settings.kv[MODELS]
            val second = defaultModel(listOf(first), listOf(model), "second")
            val withSecond = providerEdit(first, "测试", first.str("baseUrl"), "", listOf(model, second))
            settings.saveModels(listOf(withSecond))
            assertEquals(previous, settings.kv["ai_combos_json_prev"])
            val restored = providers(json(settings.kv[MODELS]!!))
            assertEquals("fixture", restored.single().str("apiKey"))
            assertEquals(listOf("first","second"), restored.models().map { it.name })
            assertEquals(first["id"], restored.single()["id"])
            assertEquals(model["id"], restored.models().first().config["id"])
        }
    }
}
