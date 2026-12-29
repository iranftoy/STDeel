package com.stdeel.core

import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.*
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.automirrored.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import kotlinx.coroutines.delay
import kotlin.time.Instant


import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.ui.input.pointer.pointerInput

@Composable
fun Crop(photo: Photo, cancel: () -> Unit, done: (Rect) -> Unit) {
    val full = Rect(0f,0f,1f,1f)
    var selection by remember(photo) { mutableStateOf(full) }
    Column(Modifier.fillMaxSize().background(Color(0xff101328)).safeDrawingPadding().padding(18.dp),
        horizontalAlignment=Alignment.CenterHorizontally) {
        Text("拖动框选题目",fontSize=20.sp,color=Color.White,modifier=Modifier.padding(16.dp))
        Box(Modifier.weight(1f),contentAlignment=Alignment.Center) {
            Box(Modifier.aspectRatio(photo.bitmap.width.toFloat()/photo.bitmap.height)) {
                Image(photo.bitmap,null,Modifier.fillMaxSize())
                Canvas(Modifier.matchParentSize().pointerInput(photo) {
                    var origin = Offset.Zero
                    detectDragGestures(onDragStart={ origin=it },onDragCancel={ selection=full }) { change,_ ->
                        val p = change.position
                        val l = (minOf(p.x,origin.x)/size.width).coerceIn(0f,1f)
                        val t = (minOf(p.y,origin.y)/size.height).coerceIn(0f,1f)
                        val r = (maxOf(p.x,origin.x)/size.width).coerceIn(0f,1f)
                        val b = (maxOf(p.y,origin.y)/size.height).coerceIn(0f,1f)
                        if (r-l>.025f && b-t>.025f) selection = Rect(l,t,r,b)
                    }
                }) {
                    val r = Rect(selection.left*size.width,selection.top*size.height,selection.right*size.width,selection.bottom*size.height)
                    val shade = Color.Black.copy(alpha=.56f)
                    drawRect(shade,size=Size(size.width,r.top))
                    drawRect(shade,Offset(0f,r.bottom),Size(size.width,size.height-r.bottom))
                    drawRect(shade,Offset(0f,r.top),Size(r.left,r.height))
                    drawRect(shade,r.topRight,Size(size.width-r.right,r.height))
                    drawRect(Color(0xff61ece0),r.topLeft,r.size,style=Stroke(2.dp.toPx()))
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(vertical=12.dp),horizontalArrangement=Arrangement.SpaceBetween) {
            TextButton(onClick=cancel) { Text("取消",color=Color.White) }
            TextButton(onClick={ selection=full }) { Text("使用全图",color=Color.White) }
            Button(onClick={ done(selection) }) { Text("完成") }
        }
    }
}
