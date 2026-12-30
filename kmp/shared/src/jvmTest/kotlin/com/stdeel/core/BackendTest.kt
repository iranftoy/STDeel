package com.stdeel.core

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.*
import io.ktor.http.*
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.*
import kotlin.test.*

class BackendTest {
    private val public = "https://public.invalid/api/v1"
    private val local = "https://local.invalid:9443/internal/v2"

    private fun fixture(test: suspend (SettingsProvider) -> Unit) = runBlocking {
        JdbcDatabase(":memory:").use { db ->
            db.openSchema()
            val settings = SettingsProvider(db)
            db.transaction {
                settings.kv.set("backend_url", public)
                settings.kv.set("backend_url_intranet", "http://old.invalid/api")
                settings.kv.set("backend_use_public", "1")
                settings.kv.set("username", "old")
                settings.kv.set("user_id", "10")
            }
            test(settings)
        }
    }

    @Test fun legacyRoutingAndSuccessfulSwitch() = fixture { settings ->
        val old = settings.backendConfig()
        assertTrue(old.usePublic)
        assertEquals(public, old.active)
        val calls = mutableListOf<String>()
        val client = HttpClient(MockEngine { request ->
            calls += request.url.toString()
            if (request.method == HttpMethod.Get) {
                assertEquals(0, request.body.toByteArray().size)
                respond("", HttpStatusCode.NotFound)
            } else {
                val body = Json.parseToJsonElement(request.body.toByteArray().decodeToString()).jsonObject
                assertEquals(setOf("username", "platform"), body.keys)
                assertEquals("new", body.str("username"))
                respond("""{"user_id":25,"username":"new"}""")
            }
        })
        client.use {
            settings.bindAccount(Network(it), " new ", BackendConfig(public, "$local/", false))
        }
        assertEquals(listOf("https://local.invalid:9443/healthz", "$local/users/register"), calls)
        assertEquals(BackendConfig(public, local, false), settings.backendConfig())
        assertEquals(local, settings.backend())
        assertEquals("new", settings.kv["username"])
        assertEquals("25", settings.kv["user_id"])
        assertEquals("old", settings.kv["username_prev"])
        assertEquals("10", settings.kv["user_id_prev"])
        assertEquals("1", settings.kv["backend_use_public_prev"])
        assertEquals("http://old.invalid/api", settings.kv["backend_url_intranet_prev"])
    }

    @Test fun inactiveLegacyAddressSurvivesButCannotBeActivated() = fixture { settings ->
        val old = settings.backendConfig()
        var count = 0
        HttpClient(MockEngine {
            count++
            respond("""{"id":"abc"}""")
        }).use { client ->
            val network = Network(client)
            settings.bindAccount(network, "old", old)
            assertEquals(old, settings.backendConfig())
            assertEquals("abc", settings.kv["user_id"])
            assertFailsWith<UserFailure> { settings.bindAccount(network, "old", old.copy(usePublic = false)) }
            for (value in listOf("http://insecure.invalid", "https://user@host.invalid",
                "https://host.invalid/?key=secret", "$local#fragment")) {
                assertFailsWith<UserFailure> { settings.bindAccount(network, "new", old.copy(publicUrl = value)) }
            }
        }
        assertEquals(2, count)
        assertEquals(old, settings.backendConfig())
    }

    @Test fun failedHealthOrInvalidIdentityPreservesAllSettings() = fixture { settings ->
        val before = settings.db.query("SELECT * FROM app_settings ORDER BY key")
        for (reply in listOf(null, "bad", """{"user_id":null}""", """{"user_id":false}""",
            """{"user_id":"  "}""", """{"user_id":42,"username":"other"}""")) {
            val calls = mutableListOf<HttpMethod>()
            HttpClient(MockEngine { request ->
                calls += request.method
                if (reply == null) respond("", HttpStatusCode.ServiceUnavailable) else respond(reply)
            }).use { client ->
                val failure = assertFailsWith<UserFailure> {
                    settings.bindAccount(Network(client), "new", BackendConfig("", local, true))
                }
                assertFalse(failure.message.orEmpty().contains("new"))
            }
            assertEquals(if (reply == null) listOf(HttpMethod.Get) else listOf(HttpMethod.Get, HttpMethod.Post), calls)
            assertEquals(before, settings.db.query("SELECT * FROM app_settings ORDER BY key"))
        }
    }

    @Test fun legacyPreferenceAndEmptyFields() = fixture { settings ->
        settings.db.transaction {
            settings.kv.set("backend_url_intranet", local)
            settings.kv.set("backend_use_public", "0")
        }
        assertEquals(local, settings.backendConfig().active)
        settings.db.transaction { settings.kv.set("backend_url_intranet", "") }
        assertEquals(public, settings.backendConfig().active)
        settings.db.transaction { settings.kv.set("backend_url", "") }
        assertEquals("https://api.stdeel.com/api/v1", settings.backendConfig().active)
    }
}
