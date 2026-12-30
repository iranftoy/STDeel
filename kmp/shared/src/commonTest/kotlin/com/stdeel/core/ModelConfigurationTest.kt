package com.stdeel.core

import kotlinx.serialization.json.*
import kotlin.test.*

class ModelConfigurationTest {
    private val first = json("""{
        "id":"p", "name":"第一家", "baseUrl":"https://example.invalid/v1/", "apiKey":"fixture",
        "extra":{"keep":true},
        "models":[
            {"id":"m","modelId":"one","solveOrder":1,"splitOrder":0,"custom":"unchanged"},
            {"id":"m","modelId":"two","solveOrder":2,"splitOrder":1,"multimodal":true},
            "unrecognized sibling"
        ]
    }""")!!.jsonObject
    private val second = json("""{
        "id":"p", "name":"第二家", "models":[
            {"id":"m","modelId":"three","solveOrder":0,"splitOrder":2}
        ]
    }""")!!.jsonObject
    private val old = listOf(first, second)

    @Test fun editingPreservesOtherModelsAndUnknownFields() {
        val siblings = first.getValue("models").jsonArray
        val updated = providerEdit(first, "新名称", first.str("baseUrl"), "",
            siblings + listOf(defaultModel(old, siblings, "four")))
        val saved = old.replaceProvider(first, updated)
        assertSame(second, saved.last())
        assertEquals(first["extra"], updated["extra"])
        assertEquals(first["baseUrl"], updated["baseUrl"])
        assertEquals(first["apiKey"], updated["apiKey"])
        val newModels = updated.getValue("models").jsonArray
        assertEquals(siblings.toList(), newModels.take(siblings.size))
        assertEquals(3L, newModels.last().jsonObject.long("solveOrder"))
        assertEquals(3L, newModels.last().jsonObject.long("splitOrder"))
    }

    @Test fun noSavedCredentialForwardingToChangedHost() {
        assertFailsWith<UserFailure> {
            providerEdit(first, "新名称", "https://different.invalid/v1", "", emptyList())
        }
        val migrated = providerEdit(first, "新名称", "https://different.invalid/v1", "replacement", emptyList())
        assertEquals("replacement", migrated.str("apiKey"))
        assertFailsWith<UserFailure> { providerEdit(null, "新供应商", "", "", emptyList()) }
    }

    @Test fun solveAndBookOrderRemainIndependent() {
        val changed = ModelPhase.Solve.change(old, 0, 2)
        assertEquals(listOf("one","two","three"), changed.models().map { it.name })
        assertEquals(listOf("one","two","three"), ModelPhase.Book.sorted(changed).map { it.name })
        val books = ModelPhase.Book.change(changed, 2, 0)
        assertEquals(listOf("three","one","two"), ModelPhase.Book.sorted(books).map { it.name })
        assertEquals(listOf("one","two","three"), books.models().map { it.name })
        val toggled = ModelPhase.Book.change(books, 1, toggle = true)
        assertEquals("false", toggled.models().first().config.str("splitEnabled"))
        assertTrue(toggled.models().all { it.enabled })
        assertEquals("unchanged", toggled.models().first().config.str("custom"))
        assertEquals(first.getValue("models").jsonArray.last(), toggled.first().getValue("models").jsonArray.last())
        assertEquals(listOf("three","one","two"), old.models().map { it.name })
    }

    @Test fun staleDeletionAndLastProviderAreRejected() {
        assertEquals(listOf(second), old.replaceProvider(first, null))
        assertFailsWith<UserFailure> { listOf(first).replaceProvider(first, null) }
        assertFailsWith<UserFailure> { old.replaceProvider(JsonObject(first.toMap()), null) }
    }
}
