package com.stdeel.core

import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.*
import kotlin.math.min

private val cropRatios = listOf("自由" to null, "1:1" to 1f, "3:4" to .75f, "4:3" to 4f/3f,
    "16:9" to 16f/9f, "9:16" to 9f/16f)
private val accent = Color(0xff8cf1e0)

@Composable
fun Crop(photo: Photo, cancel: () -> Unit, done: (CropEdit) -> Unit) {
    val source = Size(photo.bitmap.width.toFloat(), photo.bitmap.height.toFloat())
    var edit by remember(photo) { mutableStateOf(CropEdit()) }
    var ratio by remember(photo) { mutableStateOf<Float?>(null) }
    var saving by remember(photo) { mutableStateOf(false) }
    val turns = edit.turns

    fun rotatePhoto(clockwise: Boolean) {
        edit = edit.rotated(clockwise)
        // The selected pixels stay in the frame, so a locked 3:4 becomes 4:3.
        ratio = ratio?.let { 1f / it }
    }

    Surface(Modifier.fillMaxSize(), color = Color(0xff101328), contentColor = Color.White) {
        Column(Modifier.safeDrawingPadding().padding(horizontal = 14.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = cancel) { Text("取消", color = Color.White) }
                Text("调整图片", fontSize = 18.sp)
                TextButton(enabled = !saving, onClick = { ratio = null; edit = CropEdit() }) {
                    Text("重置", color = accent)
                }
            }
            Box(Modifier.weight(1f).fillMaxWidth()) {
                // Keep the bitmap at native resolution and transform only its preview.
                Canvas(Modifier.matchParentSize()) {
                    val frame = CropEdit(turns = turns).frame(source, size)
                    val zoom = frame.width / if (turns % 2 == 0) source.width else source.height
                    translate(frame.center.x, frame.center.y) {
                        rotate(turns * 90f, Offset.Zero) {
                            scale(zoom, zoom, Offset.Zero) {
                                drawImage(photo.bitmap, Offset(-source.width / 2, -source.height / 2))
                            }
                        }
                    }
                }
                Canvas(Modifier.matchParentSize().pointerInput(photo, turns, ratio, saving) {
                    if (saving) return@pointerInput
                    var drag: CropDrag? = null
                    var original = edit.area
                    detectDragGestures(
                        onDragStart = { down ->
                            original = edit.area
                            val frame = edit.frame(source, Size(size.width.toFloat(), size.height.toFloat()))
                            drag = CropDrag(original, frame, down, ratio, 21.dp.toPx(), 40.dp.toPx())
                        },
                        onDragCancel = { edit = edit.copy(area = original) }
                    ) { change, _ ->
                        drag?.let { edit = edit.copy(area = it.update(change.position)) }
                    }
                }) {
                    drawSelection(edit.area.inFrame(edit.frame(source, size)))
                }
            }
            Row(Modifier.horizontalScroll(rememberScrollState()).padding(vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                cropRatios.forEach { (label, aspect) ->
                    val active = ratio == aspect
                    Text(label, color = if (active) Color(0xff102635) else Color.White, fontSize = 14.sp,
                        modifier = Modifier.clip(CircleShape)
                            .background(if (active) accent else Color.Transparent)
                            .clickable(enabled = !saving) {
                                ratio = aspect
                                if (aspect != null) edit = edit.fitRatio(aspect, source)
                            }
                            .padding(horizontal = 11.dp, vertical = 10.dp))
                }
            }
            Row(Modifier.fillMaxWidth().padding(bottom = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                TextButton(enabled = !saving, onClick = { rotatePhoto(false) }) { Text("左转", color = Color.White) }
                TextButton(enabled = !saving, onClick = { rotatePhoto(true) }) { Text("右转", color = Color.White) }
                TextButton(enabled = !saving, onClick = { ratio = null; edit = edit.copy(area = FullFrame) }) {
                    Text("全图", color = Color.White)
                }
                Button(enabled = !saving, onClick = { saving = true; done(edit) }) {
                    Text(if (saving) "处理中" else "完成")
                }
            }
        }
    }
}

private fun DrawScope.drawSelection(rect: Rect) {
    val shade = Color.Black.copy(alpha = .55f)
    drawRect(shade, size = Size(size.width, rect.top))
    drawRect(shade, Offset(0f, rect.bottom), Size(size.width, size.height - rect.bottom))
    drawRect(shade, Offset(0f, rect.top), Size(rect.left, rect.height))
    drawRect(shade, rect.topRight, Size(size.width - rect.right, rect.height))
    for (i in 1..2) {
        val x = rect.left + rect.width * i / 3
        val y = rect.top + rect.height * i / 3
        for (color in listOf(Color.Black.copy(alpha = .22f), Color.White.copy(alpha = .72f))) {
            val width = if (color.red == 0f) 1.5.dp.toPx() else .65.dp.toPx()
            drawLine(color, Offset(x, rect.top), Offset(x, rect.bottom), width)
            drawLine(color, Offset(rect.left, y), Offset(rect.right, y), width)
        }
    }
    drawRect(Color.White, rect.topLeft, rect.size, style = Stroke(1.dp.toPx()))
    val length = min(16.dp.toPx(), min(rect.width, rect.height) / 4)
    val stroke = 3.dp.toPx()
    for (i in listOf(-1, 1)) for (j in listOf(-1, 1)) {
        val corner = Offset(if (i == 1) rect.left else rect.right, if (j == 1) rect.top else rect.bottom)
        drawLine(accent, corner, corner + Offset(i * length, 0f), stroke, StrokeCap.Square)
        drawLine(accent, corner, corner + Offset(0f, j * length), stroke, StrokeCap.Square)
    }
    for (i in listOf(-1, 1)) {
        val side = Offset(if (i == 1) rect.left else rect.right, rect.center.y)
        val horizontal = Offset(rect.center.x, if (i == 1) rect.top else rect.bottom)
        val v = Offset(0f, length / 2)
        val h = Offset(length / 2, 0f)
        drawLine(accent, side - v, side + v, stroke, StrokeCap.Round)
        drawLine(accent, horizontal - h, horizontal + h, stroke, StrokeCap.Round)
    }
}
