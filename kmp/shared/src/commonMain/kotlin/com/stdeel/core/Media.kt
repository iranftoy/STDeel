package com.stdeel.core

interface PhotoCache {
    fun save(jpeg: ByteArray): String
    fun read(path: String): ByteArray?
    fun size(): Long
    fun clear()
}

class BookPage(val text: String="",val jpeg: ByteArray?=null)
fun interface Book {
    suspend fun pages(emit: suspend (BookPage) -> Unit)
}

fun parseBook(text: String): Pair<List<Entry>,Int> {
    val rows = json(text.substringAfter('[',"").substringBeforeLast(']',"").let { "[$it]" }) as? kotlinx.serialization.json.JsonArray
        ?: throw UserFailure("模型未返回可识别的答案列表")
    val entries=rows.filterIsInstance<Row>().mapNotNull { row ->
        val question=row.str("question_text",row.str("question")).trim()
        val number=row.str("question_no",row.str("number")).toLongOrNull()?.takeIf { it>0 }
        val answer=row.str("answer").trim()
        if (answer.isBlank() || (number==null && question.isBlank())) null
        else Entry(question,answer,row.str("solution"),row.tags(),row.str("subject","未分类"),number)
    }
    return entries to (rows.size-entries.size)
}
