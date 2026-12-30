package com.stdeel.core

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.*
import io.ktor.http.*
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.*
import kotlin.test.*

class SyncCompatibilityTest {
    private fun fixture(test: suspend (SettingsProvider, Sql) -> Unit) = runBlocking {
        JdbcDatabase(":memory:").use { db ->
            val settings = SettingsProvider(db)
            settings.load({ mapOf("backend_url" to "https://sync.invalid/v1", "username" to "test",
                "device_id" to "device", "user_id" to "42") }) { _,_ -> error("no registration") }
            test(settings,db)
        }
    }

    private val first = """{"id":12,"question_text":"原题","answer":"答案","created_at":"2024-01-01T00:00:00Z","status":"partial"}"""
    private val stamp = "2024-02-01T00:00:00Z"

    @Test fun legacySingleAndWindowFallback() = fixture { settings,db ->
        for (id in 1..3) Records(db).save("x=$id","$id","离线计算",1)
        val client = HttpClient(MockEngine { req ->
            val p = req.url.parameters
            when {
                req.url.encodedPath.endsWith("/bulk") -> respond("",HttpStatusCode.NotFound)
                req.method==HttpMethod.Post -> {
                    val row = Json.parseToJsonElement(req.body.toByteArray().decodeToString()).jsonObject
                    assertEquals("42",row.str("user_id"))
                    assertFalse("questions" in row)
                    assertFalse("client_ref" in row)
                    when (row.long("local_id")) {
                        1L -> respond("""{"data":{"items":[{"id":21}]},"user":{"id":99}}""")
                        2L -> respond("""{"ids":[22,23]}""")
                        else -> respond("""{"user":{"id":24}}""")
                    }
                }
                p["all"]=="1" -> respond("",HttpStatusCode.BadRequest)
                else -> {
                    assertEquals("30",p["correct_days"])
                    assertEquals("90",p["wrong_days"])
                    respond("""{"items":[$first]}""")
                }
            }
        })
        client.use {
            assertEquals("上传 1 条，新增 1 条，失败 2 条",Sync(settings,client).run())
        }
        val rows = db.query("SELECT * FROM solve_records ORDER BY id")
        assertEquals(listOf(21L,0L,0L,12L),rows.map { it.long("remote_id") })
        assertEquals(listOf(1L,0L,0L,1L),rows.map { it.long("synced") })
        assertEquals("partial",rows.last().str("user_feedback"))
        assertNull(settings.kv["last_sync_at"])
        assertTrue(settings.kv["fault_logs_json"].orEmpty().contains("未返回唯一记录编号"))
    }

    @Test fun pagedPullDeduplicatesAndDeletesVerifiedRecords() = fixture { settings,db ->
        var page=0
        val client=HttpClient(MockEngine { req ->
            assertEquals(HttpMethod.Get,req.method)
            val params=req.url.parameters
            assertEquals("1",params["include_deleted"])
            when (++page) {
                1 -> {
                    assertEquals("1",params["all"])
                    respond("""{"items":[$first],"next_cursor":"p2","server_time":"$stamp"}""")
                }
                2 -> {
                    assertEquals("p2",params["cursor"])
                    respond("""{"items":[$first]}""")
                }
                else -> {
                    assertEquals(stamp,params["updated_since"])
                    assertNull(params["all"])
                    respond("""{"items":[],"deleted":[12],"server_time":"2024-03-01T00:00:00Z"}""")
                }
            }
        })
        client.use {
            val sync=Sync(settings,client)
            assertEquals("上传 0 条，新增 1 条，失败 0 条",sync.run())
            assertEquals(stamp,settings.kv["last_sync_at"])
            assertEquals(1,db.query("SELECT * FROM solve_records").size)
            assertTrue(sync.run().contains("移除 1 条"))
            assertTrue(db.query("SELECT * FROM solve_records").isEmpty())
        }
    }

    @Test fun unacknowledgedEditsSurviveStaleFeedbackAndDeletion() = fixture { settings,db ->
        var pulls=0
        val client=HttpClient(MockEngine { req ->
            if (req.method==HttpMethod.Post) return@MockEngine respond("""{"items":[],"failed":[{"client_ref":"device:1"}]}""")
            when (++pulls) {
                1 -> respond("""{"items":[$first],"server_time":"$stamp"}""")
                2 -> respond("""{"items":[$first]}""")
                else -> respond("""{"items":[],"deleted":[12],"server_time":"2024-03-01T00:00:00Z"}""")
            }
        })
        client.use {
            val sync=Sync(settings,client)
            sync.run()
            db.exec("UPDATE solve_records SET answer='新答案', user_feedback='correct', synced=0")
            sync.run()
            sync.run()
            val row=db.query("SELECT * FROM solve_records").single()
            assertEquals("新答案",row.str("answer"))
            assertEquals("correct",row.str("user_feedback"))
            assertEquals(0L,row.long("synced"))
            assertEquals(stamp,settings.kv["last_sync_at"])
        }
    }

    @Test fun accountChangeNeverReplaysDeletesOrReusesCursor() = fixture { settings,db ->
        var pulls=0
        val client=HttpClient(MockEngine { req ->
            assertEquals(HttpMethod.Get,req.method)
            assertEquals("1",req.url.parameters["all"])
            if (++pulls==1) respond("""{"items":[$first],"server_time":"$stamp"}""")
            else respond("""{"items":[]}""")
        })
        client.use {
            Sync(settings,client).run()
            val row=db.query("SELECT * FROM solve_records").single()
            db.transaction {
                settings.queueDelete(12,row)
                db.exec("DELETE FROM solve_records WHERE id=?",row.long("id"))
                settings.kv.set("user_id","88")
            }
            assertTrue(Sync(settings,client).run().contains("失败 1 条"))
            assertEquals(12L,db.query("SELECT remote_id FROM pending_deletes").single().long("remote_id"))
        }
    }

    @Test fun malformedSecondPageRollsBackDeletesAndCursor() = fixture { settings,db ->
        var pulls=0
        val client=HttpClient(MockEngine {
            when (++pulls) {
                1 -> respond("""{"items":[$first],"server_time":"$stamp"}""")
                2 -> respond("""{"items":[],"deleted":[12],"next_cursor":"p2","server_time":"2024-03-01T00:00:00Z"}""")
                else -> respond("""{"items":[],"next_cursor":"p2"}""")
            }
        })
        client.use {
            val sync=Sync(settings,client)
            sync.run()
            assertTrue(sync.run().contains("同步中断"))
            assertEquals(stamp,settings.kv["last_sync_at"])
            assertEquals(12L,db.query("SELECT * FROM solve_records").single().long("remote_id"))
        }
    }

    @Test fun successfulDeletionSuppressesStalePage() = fixture { settings,db ->
        var deleted = 0
        val client = HttpClient(MockEngine { req ->
            if (req.method == HttpMethod.Delete) {
                assertEquals("/v1/solve-records/12",req.url.encodedPath)
                deleted++
                respond("",HttpStatusCode.NoContent)
            } else respond("""{"items":[$first]}""")
        })
        client.use {
            val sync = Sync(settings,client)
            sync.run()
            val row = db.query("SELECT * FROM solve_records").single()
            db.transaction {
                settings.queueDelete(12,row)
                db.exec("DELETE FROM solve_records WHERE id=?",row.long("id"))
            }
            sync.run()
            assertEquals(1,deleted)
            assertTrue(db.query("SELECT * FROM solve_records").isEmpty())
            assertTrue(db.query("SELECT * FROM pending_deletes").isEmpty())
        }
    }

    @Test fun unboundDeletionDoesNotTravelToNextAccount() = fixture { settings,db ->
        val local = Records(db).save("x=5","5","离线计算",2)
        db.transaction {
            settings.kv.set("user_id","")
            db.exec("UPDATE solve_records SET remote_id=7 WHERE id=?",local.long("id"))
            settings.queueDelete(7,db.query("SELECT * FROM solve_records").single())
            db.exec("DELETE FROM solve_records WHERE id=?",local.long("id"))
            settings.kv.set("user_id","new-user")
        }
        val client = HttpClient(MockEngine { req ->
            assertEquals(HttpMethod.Get,req.method)
            respond("""{"items":[]}""")
        })
        client.use { Sync(settings,client).run() }
        assertEquals(7L,db.query("SELECT remote_id FROM pending_deletes").single().long("remote_id"))
    }
}
