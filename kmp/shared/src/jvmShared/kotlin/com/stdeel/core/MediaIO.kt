package com.stdeel.core

import java.io.*
import java.util.zip.ZipInputStream

class ImageFiles(private val dir: File): PhotoCache {
    private fun files()=dir.listFiles()?.filter { it.isFile && it.canonicalFile.parentFile==dir.canonicalFile &&
        it.extension.lowercase() in setOf("jpeg","jpg","png","webp") }.orEmpty()
    override fun save(jpeg: ByteArray): String {
        require(jpeg.isNotEmpty())
        dir.mkdirs()
        val file=File(dir,newId()+".jpg")
        file.outputStream().use { it.write(jpeg); it.fd.sync() }
        check(file.length()==jpeg.size.toLong())
        return file.absolutePath
    }
    override fun read(path: String): ByteArray? {
        if (path.isBlank()) return null
        val file=File(path).canonicalFile
        if (file.parentFile!=dir.canonicalFile || !file.isFile || file.length() !in 1..16_000_000) return null
        if (file.extension.lowercase() !in setOf("jpeg","jpg","png","webp")) return null
        return file.readBytes()
    }
    override fun size()=files().sumOf { it.length() }
    override fun clear() { for (file in files()) check(file.delete()) }
}

// Extract only the document text, without loading external XML entities or
// expanding attachments. Refuse oversized inputs before allocating more memory.
private fun InputStream.readBounded(): ByteArray {
    val out=ByteArrayOutputStream()
    val buffer=ByteArray(8192)
    while (true) {
        val count=read(buffer)
        if (count<0) break
        if (out.size()+count>8*1024*1024) throw UserFailure("文档文字过多，请分卷导入")
        out.write(buffer,0,count)
    }
    return out.toByteArray()
}

fun documentText(stream: InputStream, word: Boolean): String {
    if (!word) return stream.readBounded().decodeToString().removePrefix("\uFEFF")
    ZipInputStream(stream).use { zip ->
        while (true) {
            val item=zip.nextEntry ?: break
            if (item.name!="word/document.xml") continue
            return zip.readBounded().decodeToString()
                .replace("</w:p>","\n").replace("</w:tc>","\t")
                .replace(Regex("<[^>]+>"),"")
                .replace("&lt;","<").replace("&gt;",">").replace("&quot;","\"")
                .replace("&apos;","'").replace("&amp;","&")
        }
    }
    throw UserFailure("找不到 Word 正文，请另存为 DOCX 或 PDF")
}

suspend fun emitBookText(text: String,emit: suspend (BookPage)->Unit) {
    if (text.isBlank()) throw UserFailure("未提取到正文，扫描件请另存为 PDF")
    var start=0
    while (start<text.length) {
        val end=if (text.length-start<=9000) text.length else {
            val line=text.lastIndexOf('\n',start+8999)
            if (line>start+4000) line+1 else start+9000
        }
        emit(BookPage(text=text.substring(start,end)))
        start=end
    }
}
