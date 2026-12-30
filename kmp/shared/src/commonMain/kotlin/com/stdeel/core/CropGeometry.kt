package com.stdeel.core

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.unit.IntRect
import kotlin.math.abs
import kotlin.math.roundToInt

internal val FullFrame = Rect(0f, 0f, 1f, 1f)

// Store fractions of the *oriented* photo, never coordinates in a padded screen.
data class CropEdit(val area: Rect = FullFrame, val turns: Int = 0) {
    init { require(turns in 0..3) }

    val swapped get() = turns % 2 == 1

    fun rotated(clockwise: Boolean): CropEdit {
        val next = with(area) {
            if (clockwise) Rect(1f - bottom, left, 1f - top, right)
            else Rect(top, 1f - right, bottom, 1f - left)
        }
        return CropEdit(next, (turns + if (clockwise) 1 else 3) % 4)
    }

    // Convert the four crop boundaries before rounding. Crop first and rotate
    // just the selected pixels, avoiding a second full-size bitmap.
    fun sourcePixels(width: Int, height: Int): IntRect {
        require(width > 0 && height > 0)
        var source = this
        repeat(turns) { source = source.rotated(false) }
        return with(source.area) {
            val x = (left * width).roundToInt().coerceIn(0, width - 1)
            val y = (top * height).roundToInt().coerceIn(0, height - 1)
            IntRect(x, y,
                (right * width).roundToInt().coerceIn(x + 1, width),
                (bottom * height).roundToInt().coerceIn(y + 1, height))
        }
    }

    fun frame(source: Size, viewport: Size): Rect {
        val oriented = if (swapped) Size(source.height, source.width) else source
        val scale = minOf(viewport.width / oriented.width, viewport.height / oriented.height)
        val display = oriented * scale
        return Rect(Offset((viewport.width - display.width) / 2f, (viewport.height - display.height) / 2f), display)
    }

    fun fitRatio(aspect: Float, source: Size): CropEdit {
        val normalized = aspect * if (swapped) source.width / source.height else source.height / source.width
        val width = minOf(1f, normalized) * .92f
        val height = width / normalized
        val left = (area.center.x - width / 2).coerceIn(0f, 1f - width)
        val top = (area.center.y - height / 2).coerceIn(0f, 1f - height)
        return copy(area = Rect(left, top, left + width, top + height))
    }
}

internal fun Rect.inFrame(frame: Rect) = Rect(
    frame.left + left * frame.width, frame.top + top * frame.height,
    frame.left + right * frame.width, frame.top + bottom * frame.height
)

// Dragging from inside translates the selection. Edge drags keep the opposite
// edge fixed; with an aspect ratio the perpendicular axis stays centered.
internal class CropDrag(
    private val initial: Rect, private val frame: Rect, private val start: Offset,
    private val ratio: Float?, private val hitRadius: Float, private val minimum: Float
) {
    private val box = initial.inFrame(frame)
    private fun edge(p: Float, low: Float, high: Float): Int {
        val reach = minOf(hitRadius, (high - low) / 3f)
        return when {
            abs(p - low) <= reach -> -1
            abs(p - high) <= reach -> 1
            else -> 0
        }
    }
    private val horizontal = edge(start.x, box.left, box.right)
    private val vertical = edge(start.y, box.top, box.bottom)
    private val newBox = !box.inflate(hitRadius).contains(start) ||
        (initial == FullFrame && horizontal == 0 && vertical == 0)

    private fun anchor(direction: Int, low: Float, high: Float) = when (direction) {
        1 -> low
        -1 -> high
        else -> (low + high) * .5f
    }

    private fun room(direction: Int, low: Float, high: Float, a: Float) = when (direction) {
        1 -> high - a
        -1 -> a - low
        else -> 2f * minOf(a - low, high - a)
    }.coerceAtLeast(0f)

    fun update(position: Offset): Rect {
        val delta = position - start
        val rect = when {
            newBox -> {
                if (!frame.contains(start)) return initial
                resize(start, if (delta.x > 0f) 1 else -1, if (delta.y > 0f) 1 else -1, abs(delta.x), abs(delta.y))
            }
            horizontal == 0 && vertical == 0 -> box.translate(Offset(
                delta.x.coerceIn(frame.left - box.left, maxOf(frame.left - box.left, frame.right - box.right)),
                delta.y.coerceIn(frame.top - box.top, maxOf(frame.top - box.top, frame.bottom - box.bottom))
            ))
            else -> {
                val fixed = Offset(anchor(horizontal, box.left, box.right), anchor(vertical, box.top, box.bottom))
                resize(fixed, horizontal, vertical, box.width + horizontal * delta.x, box.height + vertical * delta.y)
            }
        }
        if (rect.width <= 0f || rect.height <= 0f) return initial
        fun x(p: Float) = ((p - frame.left) / frame.width).coerceIn(0f, 1f)
        fun y(p: Float) = ((p - frame.top) / frame.height).coerceIn(0f, 1f)
        return Rect(x(rect.left), y(rect.top), x(rect.right), y(rect.bottom))
    }

    private fun resize(a: Offset, x: Int, y: Int, w: Float, h: Float): Rect {
        val maxW = room(x, frame.left, frame.right, a.x)
        val maxH = room(y, frame.top, frame.bottom, a.y)
        val width: Float
        val height: Float
        if (ratio == null) {
            width = if (x == 0) box.width else w.coerceIn(minOf(minimum, maxW), maxW)
            height = if (y == 0) box.height else h.coerceIn(minOf(minimum, maxH), maxH)
        } else {
            val limit = minOf(maxW, maxH * ratio)
            val desired = when {
                x == 0 -> h * ratio
                y == 0 -> w
                else -> (w * ratio + h) * ratio / (ratio * ratio + 1f)
            }
            width = desired.coerceIn(minOf(limit, maxOf(minimum, minimum * ratio)), limit)
            height = width / ratio
        }
        val left = a.x - (1 - x) * width * .5f
        val top = a.y - (1 - y) * height * .5f
        return Rect(left, top, left + width, top + height)
    }
}
