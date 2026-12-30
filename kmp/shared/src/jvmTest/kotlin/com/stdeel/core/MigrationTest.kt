package com.stdeel.core

import kotlin.test.*
import java.util.zip.*
import java.io.*

class MigrationTest {
    private fun database(action:(Sql,Records)->Unit)=JdbcDatabase(":memory:").use {
        it.openSchema()
        action(it,Records(it))
    }

    @Test fun partialAndRevision()=database { db,records ->
        val row=records.saveBatch(listOf(Entry("x=1","1",points=listOf("一元一次方程"),subject="数学") to null), "测试模型",25,"original.jpg",null,"solve").single()
        val id=row.str("id")
        fun counts()=db.query("SELECT * FROM knowledge_mastery").single().let { it.long("correct_count") to it.long("wrong_count") }
        repeat(2) { records.feedback(id,"partial") }
        assertEquals(1L to 1L,counts())
        records.categorize("一元一次方程","数学","代数")
        records.feedback(id,"correct")
        assertEquals(1L to 0L,counts())
        val detail=records.save("x=1","新答案","模型",30,revisit=row,action="detail")
        assertEquals("correct",detail.str("user_feedback"))
        assertEquals("original.jpg",detail.str("image_path"))
        assertEquals("新答案",detail.str("answer"))
        assertEquals(row.str("created_at"),detail.str("created_at"))
        assertEquals(id,detail.str("id"))
        records.feedback(id,"wrong")
        assertEquals(0L to 1L,counts())
        assertEquals(1,records.list(Page.History,"",40,mistakes=true).size)
        records.feedback(id,"none")
        assertEquals(0L to 0L,counts())
        assertEquals(0,records.list(Page.History,"",40,mistakes=true).size)
    }

    @Test fun multipleQuestionsSharePhotoButKeepIndependentAnswers()=database { db,records ->
        val first=Entry("（1）题","甲","原解",listOf("动能"),"物理")
        val second=Entry("（2）题","乙","过程",listOf("能量"),"物理")
        val saved=records.saveBatch(listOf(first to null,second to null),"图文模型",15,"shared.jpg",null,"solve")
        val initial=records.feedback(saved.first().str("id"),"partial")
        records.saveBatch(listOf(first.copy(solution="详细解法") to null),"模型",20,"",initial,"detail")
        val rows=db.query("SELECT * FROM solve_records ORDER BY id")
        assertEquals(listOf("详细解法","过程"),rows.map { it.str("solution") })
        assertTrue(rows.all { it.str("image_path")=="shared.jpg" })
        assertEquals(listOf("partial","none"),rows.map { it.str("user_feedback") })
        assertEquals(2, records.mastery("物理").size)
    }

    @Test fun explicitDeleteQueuesRemote()=database { db,records ->
        SettingsProvider(db).load({ mapOf("user_id" to "42", "username" to "fixture") }) { _,_ -> error("bound") }
        val row=records.save("x=2","2","测试模型",15)
        db.exec("UPDATE solve_records SET remote_id=35")
        records.delete(row)
        assertTrue(records.list(Page.History,"",40).isEmpty())
        assertEquals(35L,db.query("SELECT remote_id FROM pending_deletes").single().long("remote_id"))
    }

    @Test fun restoreDoesNotInheritAnotherAccountsRemoteIds()=database { db, records ->
        val settings=SettingsProvider(db)
        settings.load({ mapOf("user_id" to "42", "username" to "fixture") }) { _,_ -> error("bound") }
        val backup=BackupService(settings)
        backup.restore("""{"username":"other","solve_records":[{"questionText":"Q","answer":"A","synced":true,"remoteId":33}]}""")
        val row=records.list(Page.History,"",10).single()
        assertEquals(0L,row.long("synced"))
        assertEquals("",row.str("remote_id"))
        records.delete(row)
        assertTrue(db.query("SELECT * FROM pending_deletes").isEmpty())
    }

    @Test fun answersWithOrWithoutQuestion()=database { db,records ->
        val (entries,bad)=parseBook("""前文 [{"question_no":1,"answer":"A"},{"question_text":"a b","answer":"B","knowledge_points":["测试"]},{},5]""")
        assertEquals(2,bad)
        entries.forEach { assertTrue(records.add(it,"第一卷")); assertFalse(records.add(it,"第一卷")) }
        assertTrue(records.add(entries[0],"第二卷"))
        assertNull(records.match(""))
        assertEquals("B",records.match(" a  b ")?.str("answer"))
        assertEquals(listOf("测试"),records.match("a b")?.tags())
        assertEquals(2,records.list(Page.Library,"第一卷",40).size)
        assertEquals(2,db.query("SELECT id FROM answer_papers").size)
    }

    @Test fun captureCacheAndDocx() {
        val bytes=ByteArrayOutputStream()
        ZipOutputStream(bytes).use {
            it.putNextEntry(ZipEntry("word/document.xml"))
            it.write("<w:p><w:t>题目 &amp; 答案</w:t></w:p>".toByteArray())
        }
        assertEquals("题目 & 答案",documentText(bytes.toByteArray().inputStream(),true).trim())
        val tmp=kotlin.io.path.createTempDirectory().toFile()
        try {
            val cache=ImageFiles(File(tmp,"question_cache"))
            val path=cache.save(byteArrayOf(1,2))
            val external=File(tmp,"test.jpg").also { it.writeText("outside") }
            assertNull(cache.read(external.path))
            assertContentEquals(byteArrayOf(1,2),cache.read(path))
            cache.clear()
            assertEquals(0L,cache.size())
            assertTrue(external.exists())
        } finally { tmp.deleteRecursively() }
    }
}
