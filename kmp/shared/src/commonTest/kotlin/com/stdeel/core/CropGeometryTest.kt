package com.stdeel.core

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.unit.IntRect
import kotlin.test.*

class CropGeometryTest {
    private val frame = Rect(20f, 10f, 220f, 110f)
    private val initial = Rect(.25f, .25f, .75f, .75f)

    @Test fun fitEntireImageAndKeepPixelsOnRotation() {
        val source = Size(600f, 300f)
        val viewport = Size(200f, 200f)
        val edit = CropEdit(Rect(.1f, .2f, .65f, .8f))
        assertEquals(Rect(0f, 50f, 200f, 150f), edit.frame(source, viewport))
        assertEquals(Rect(50f, 0f, 150f, 200f), edit.rotated(true).frame(source, viewport))
        for (direction in listOf(false, true)) {
            var rotated = edit
            repeat(4) {
                rotated = rotated.rotated(direction)
                assertEquals(IntRect(60, 60, 390, 240), rotated.sourcePixels(600, 300))
            }
            assertEquals(0, rotated.turns)
        }
    }

    @Test fun quarterTurnAfterSelectionMapsBackToSource() {
        val area = Rect(0f, 0f, .25f, .5f)
        assertEquals(IntRect(0, 60, 80, 80), CropEdit(area, 1).sourcePixels(160, 80))
        assertEquals(IntRect(120, 40, 160, 80), CropEdit(area, 2).sourcePixels(160, 80))
        assertEquals(IntRect(80, 0, 160, 20), CropEdit(area, 3).sourcePixels(160, 80))
        assertEquals(IntRect(0, 0, 1, 1), CropEdit(Rect(.99f, .99f, 1f, 1f)).sourcePixels(1, 1))
    }

    @Test fun freeMoveAndResizeStayInsidePhoto() {
        fun drag(start: Offset) = CropDrag(initial, frame, start, null, 10f, 20f)
        assertEquals(Rect(0f, .5f, .5f, 1f), drag(frame.center).update(Offset(-500f, 500f)))
        assertEquals(Rect(.25f, .25f, 1f, .75f), drag(Offset(170f, 60f)).update(Offset(700f, 80f)))
        assertEquals(Rect(.65f, .55f, .75f, .75f), drag(Offset(70f, 35f)).update(Offset(700f, 800f)))
        val newArea = CropDrag(FullFrame, frame, frame.center, null, 10f, 20f)
        assertEquals(Rect(0f, 0f, .5f, .5f), newArea.update(Offset(-100f, -200f)))
    }

    @Test fun lockedEdgesAndCornersPreserveAspect() {
        val source = frame.size
        for (aspect in listOf(1f, .75f, 4f/3, 16f/9, 9f/16)) {
            val area = CropEdit().fitRatio(aspect, source).area
            val box = area.inFrame(frame)
            val handles = listOf(box.topLeft, box.topRight, box.bottomLeft, box.bottomRight,
                Offset(box.center.x, box.top), Offset(box.right, box.center.y))
            for (handle in handles) {
                val drag = CropDrag(area, frame, handle, aspect, 10f, 20f)
                for (target in listOf(frame.center, Offset(500f, -100f), Offset(-30f, 500f))) {
                    val r = drag.update(target)
                    assertTrue(r.left >= 0f && r.right <= 1f && r.top >= 0f && r.bottom <= 1f)
                    val rotated = r.inFrame(frame)
                    assertEquals(aspect, rotated.width / rotated.height, .00001f)
                }
            }
        }
    }
}
