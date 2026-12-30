package com.stdeel.core

import android.content.Context
import android.graphics.*
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import java.io.*

fun androidBook(context:Context,uri:Uri)=Book { emit ->
    val resolver=context.contentResolver
    val name=resolver.query(uri,arrayOf(OpenableColumns.DISPLAY_NAME),null,null,null)?.use {
        if (it.moveToFirst()) it.getString(0) else null
    }.orEmpty().lowercase()
    val mime=resolver.getType(uri)
    fun source()=checkNotNull(resolver.openInputStream(uri))
    when {
        name.endsWith(".doc") -> throw UserFailure("旧版 DOC 请另存为 DOCX 或 PDF")
        name.endsWith(".pdf") || mime=="application/pdf" -> {
            // Cloud document providers may supply non-seekable descriptors.
            val file=File.createTempFile("answer-book",".pdf",context.cacheDir)
            try {
                source().use { input -> file.outputStream().use { input.copyTo(it) } }
                ParcelFileDescriptor.open(file,ParcelFileDescriptor.MODE_READ_ONLY).use { fd ->
                    PdfRenderer(fd).use { pdf ->
                        repeat(pdf.pageCount) { index ->
                            val bytes=pdf.openPage(index).use { page ->
                                val scale=1800f/maxOf(page.width,page.height)
                                val bitmap=Bitmap.createBitmap((page.width*scale).toInt().coerceAtLeast(1),
                                    (page.height*scale).toInt().coerceAtLeast(1),Bitmap.Config.ARGB_8888)
                                try {
                                    bitmap.eraseColor(Color.WHITE)
                                    page.render(bitmap,null,null,PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                                    val out=ByteArrayOutputStream()
                                    check(bitmap.compress(Bitmap.CompressFormat.JPEG,87,out))
                                    out.toByteArray()
                                } finally { bitmap.recycle() }
                            }
                            emit(BookPage(jpeg=bytes))
                        }
                    }
                }
            } finally { file.delete() }
        }
        else -> {
            val word=name.endsWith(".docx") || mime?.contains("wordprocessingml")==true
            if (!word && !name.endsWith(".txt") && mime!="text/plain") throw UserFailure("请选择 PDF、DOCX 或 TXT 文档")
            emitBookText(source().use { documentText(it,word) },emit)
        }
    }
}
