package com.stdeel.core

import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.window.*
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.*
import androidx.compose.ui.geometry.Rect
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
    override fun open(): Sql {
        val dir = System.getProperty("stdeel.documents")?.let { File(it) }
            ?: FileSystemView.getFileSystemView().defaultDirectory
        return JdbcDatabase(File(dir,"stdeel.sqlite").absolutePath)
    }
}

private fun select(frame: Frame, save: Boolean = false): File? {
    val dialog = FileDialog(frame,if (save) "导出备份" else "选择文件",if (save) FileDialog.SAVE else FileDialog.LOAD)
    if (save) dialog.file="stdeel-backup.json"
    return try { dialog.isVisible=true; dialog.files.firstOrNull() } finally { dialog.dispose() }
}

private fun jpeg(original: BufferedImage, area: Rect = Rect(0f,0f,1f,1f)): Photo {
    val x = (area.left*original.width).toInt()
    val y = (area.top*original.height).toInt()
    val width = (area.width*original.width).toInt().coerceAtLeast(1)
    val height = (area.height*original.height).toInt().coerceAtLeast(1)
    val scale = minOf(1.0,1920.0/maxOf(width,height))
    val image = BufferedImage((width*scale).toInt().coerceAtLeast(1),(height*scale).toInt().coerceAtLeast(1),BufferedImage.TYPE_INT_RGB)
    val g = image.createGraphics()
    try {
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION,RenderingHints.VALUE_INTERPOLATION_BICUBIC)
        g.drawImage(original,0,0,image.width,image.height,x,y,x+width,y+height,null)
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
            load={ select(window)?.let { file -> w.restore { file.readText() } } },
            crop={ editing=it }
        ))
        editing?.let { image ->
            Crop(image,{ editing=null }) { area ->
                scope.launch {
                    w.photo=withContext(Dispatchers.IO) { jpeg(ImageIO.read(image.jpeg.inputStream()),area) }
                    w.ai=true
                    w.answer=""
                    w.result=null
                    editing=null
                }
            }
        }
    }
}
