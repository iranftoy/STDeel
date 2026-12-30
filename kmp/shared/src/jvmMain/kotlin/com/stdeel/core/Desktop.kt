package com.stdeel.core

import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.window.*
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.*
import kotlinx.coroutines.*
import java.awt.FileDialog
import java.awt.Frame
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.io.File
import java.io.ByteArrayOutputStream
import javax.imageio.ImageIO
import javax.swing.filechooser.FileSystemView
import org.jetbrains.skia.Image

private object Desktop : Platform {
    override val version = Desktop::class.java.getResource("/stdeel-version.txt")!!.readText().trim()
    private val dir by lazy { System.getProperty("stdeel.documents")?.let { File(it) }
            ?: FileSystemView.getFileSystemView().defaultDirectory }
    override val cache by lazy { ImageFiles(File(dir,"question_cache")) }
    override fun preview(bytes: ByteArray) = Image.makeFromEncoded(bytes).use {
        if (it.width.toLong()*it.height > 8_000_000) null else it.toComposeImageBitmap()
    }
    override fun open()=JdbcDatabase(File(dir,"stdeel.sqlite").absolutePath)
}

private fun select(frame: Frame, save: Boolean = false): File? {
    val dialog = FileDialog(frame,if (save) "导出备份" else "选择文件",if (save) FileDialog.SAVE else FileDialog.LOAD)
    if (save) dialog.file="stdeel-backup.json"
    return try { dialog.isVisible=true; dialog.files.firstOrNull() } finally { dialog.dispose() }
}

private fun jpeg(original: BufferedImage, edit: CropEdit = CropEdit()): Photo {
    val bounds = edit.sourcePixels(original.width, original.height)
    val width = if (edit.swapped) bounds.height else bounds.width
    val height = if (edit.swapped) bounds.width else bounds.height
    val scale = minOf(1.0,1920.0/maxOf(width,height))
    val image = BufferedImage((width*scale).toInt().coerceAtLeast(1),(height*scale).toInt().coerceAtLeast(1),BufferedImage.TYPE_INT_RGB)
    val g = image.createGraphics()
    try {
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION,RenderingHints.VALUE_INTERPOLATION_BICUBIC)
        when (edit.turns) {
            1 -> g.translate(image.width, 0)
            2 -> g.translate(image.width, image.height)
            3 -> g.translate(0, image.height)
        }
        g.rotate(edit.turns * Math.PI / 2)
        val destWidth = if (edit.swapped) image.height else image.width
        val destHeight = if (edit.swapped) image.width else image.height
        g.drawImage(original, 0, 0, destWidth, destHeight, bounds.left, bounds.top, bounds.right, bounds.bottom, null)
    } finally { g.dispose() }
    val data = ByteArrayOutputStream()
    check(ImageIO.write(image,"jpg",data))
    val bytes = data.toByteArray()
    return Photo(Image.makeFromEncoded(bytes).toComposeImageBitmap(),bytes)
}

fun main() = application {
    Window(onCloseRequest=::exitApplication,title="思谛 STDeel",state=rememberWindowState(width=780.dp,height=880.dp)) {
        val scope = rememberCoroutineScope()
        val w = remember { Workspace(scope,Desktop) }
        var editing by remember { mutableStateOf<Photo?>(null) }
        DisposableEffect(w) { onDispose { w.close() } }
        STDeel(w,Files(
            pick={ select(window)?.let { file -> scope.launch {
                try { editing=withContext(Dispatchers.IO) { jpeg(ImageIO.read(file)) } }
                catch (_: Exception) { w.message="无法读取这张图片" }
            } } },
            camera=null,
            save={ select(window,true)?.let { file -> w.export { data -> file.writeText(data) } } },
            book={ select(window)?.let { file -> w.importBook(Book { emit ->
                when (file.extension.lowercase()) {
                    "pdf" -> org.apache.pdfbox.Loader.loadPDF(file).use { doc ->
                        val renderer=org.apache.pdfbox.rendering.PDFRenderer(doc)
                        repeat(doc.numberOfPages) { index ->
                            val box=doc.getPage(index).cropBox
                            val scale=1800f/maxOf(box.width,box.height)
                            emit(BookPage(jpeg=jpeg(renderer.renderImage(index,scale)).jpeg))
                        }
                    }
                    "docx","txt" -> emitBookText(file.inputStream().use { documentText(it,file.extension.equals("docx",true)) },emit)
                    else -> throw UserFailure("请选择 PDF、DOCX 或 TXT 文档")
                }
            }) } },
            load={ select(window)?.let { file -> w.restore { file.readText() } } },
            crop={ editing=it }
        ))
        editing?.let { image ->
            Crop(image,{ editing=null }) { edit ->
                scope.launch {
                    try {
                        w.photo = if (edit == CropEdit()) image else withContext(Dispatchers.IO) {
                            jpeg(ImageIO.read(image.jpeg.inputStream()), edit)
                        }
                        w.ai=true
                        w.answer=""
                        w.result=null
                    } catch (e: CancellationException) { throw e }
                    catch (_: Exception) { w.message="裁切失败，请重试" }
                    finally { editing=null }
                }
            }
        }
    }
}
