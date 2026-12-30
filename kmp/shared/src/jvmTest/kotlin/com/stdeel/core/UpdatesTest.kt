package com.stdeel.core

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.*
import io.ktor.http.*
import kotlinx.coroutines.runBlocking
import kotlin.test.*

class UpdatesTest {
    @Test fun numericOrderingAndBuildSuffix() {
        assertEquals(1, compareReleaseVersions("v0.9.12", "0.9.9"))
        assertEquals(-1, compareReleaseVersions("0.9.99+103", "0.10.0"))
        assertEquals(0, compareReleaseVersions("v0.11.1", "0.11.1+48"))
    }

    @Test fun previewsDraftsAndOfficialLinks() {
        val body = """[
            {"tag_name":"v0.9.9","prerelease":false},
            {"tag_name":"v0.9.10","prerelease":true,"body":"更新说明","assets":[
                {"name":"app-0.9.10.apk","browser_download_url":"https://github.com/IFFCheckPass/STDeel/releases/download/v0.9.10/app-0.9.10.apk"}]},
            {"tag_name":"v1.0.0","draft":true},
            {"tag_name":"v9.0.0/../../bad"}
        ]"""
        val found = assertNotNull(latestRelease(body, true))
        assertEquals("v0.9.10", found.tag)
        assertTrue(found.preview)
        assertEquals("更新说明", found.summary)
        assertEquals("https://github.com/IFFCheckPass/STDeel/releases/tag/v0.9.10", found.details)
        assertEquals("https://github.com/IFFCheckPass/STDeel/releases/download/v0.9.10/app-0.9.10.apk", found.apk)
        assertEquals("v0.9.9", latestRelease(body, false)?.tag)
    }

    @Test fun rejectExternalOrUnrelatedAssets() {
        val result = latestRelease("""[{"tag_name":"v1.2.3","html_url":"https://example.invalid","assets":[
            {"name":"app-1.2.3.apk","browser_download_url":"https://example.invalid/app-1.2.3.apk"},
            {"name":"other.apk","browser_download_url":"https://github.com/IFFCheckPass/STDeel/releases/download/v1.2.3/other.apk"}
        ]}]""", true)
        assertNull(assertNotNull(result).apk)
        assertEquals("https://github.com/IFFCheckPass/STDeel/releases/tag/v1.2.3", result.details)
        assertNull(latestRelease("[]", true))
        assertFailsWith<UserFailure> { latestRelease("not-json", true) }
    }

    @Test fun repositoryRequestAndRateLimit() = runBlocking {
        val client = HttpClient(MockEngine { request ->
            assertEquals("api.github.com", request.url.host)
            assertEquals("/repos/IFFCheckPass/STDeel/releases", request.url.encodedPath)
            assertEquals(URLProtocol.HTTPS, request.url.protocol)
            assertNull(request.headers[HttpHeaders.Authorization])
            respond("{}", status = HttpStatusCode.TooManyRequests)
        })
        client.use {
            val error = assertFailsWith<UserFailure> { checkReleases(it, true) }
            assertTrue(error.message.orEmpty().contains("访问受限"))
        }
    }
}
