package com.stdeel.core

import kotlin.math.abs
import kotlin.math.sqrt

private const val syntax = "离线模式支持整数系数的一元一次、二次方程，例如 x² − 5x + 6 = 0。其他题目请切换到 AI 模式。"
private val term = Regex("""([+-]?)(?:([0-9]*)x(²|\^2)?|([0-9]+))""")

// Bound each side to keep the discriminant and all intermediate values in Long.
private fun coefficients(side: String): LongArray {
    require(side.isNotEmpty() && side.length <= 120) { syntax }
    val result = LongArray(3)
    var cursor = 0
    while (cursor < side.length) {
        val m = term.matchAt(side, cursor) ?: throw IllegalArgumentException(syntax)
        val (_, sign, linear, squared, constant) = m.groupValues
        require(cursor == 0 || sign.isNotEmpty()) { syntax }
        val degree = when {
            constant.isNotEmpty() -> 0
            squared.isEmpty() -> 1
            else -> 2
        }
        val value = (constant.ifEmpty { linear }.ifEmpty { "1" }).toLongOrNull()
        require(value != null && value <= 1_000_000) { "离线计算的单项系数不能超过 100 万。" }
        result[degree] += if (sign == "-") -value else value
        cursor = m.range.last + 1
    }
    return result
}

private fun fraction(n: Long, d: Long): String {
    var a = abs(n)
    var b = abs(d)
    while (b != 0L) {
        val remainder = a % b
        a = b
        b = remainder
    }
    val top = if (d < 0) -n / a else n / a
    val bottom = abs(d) / a
    return if (bottom == 1L) "$top" else "$top/$bottom"
}

fun solveEquation(input: String): String {
    val sides = input.lowercase().replace("−", "-").replace("＝", "=")
        .replace("＋", "+").replace(Regex("""\s"""), "").split('=')
    require(sides.size == 2) { syntax }
    val left = coefficients(sides[0])
    val right = coefficients(sides[1])
    val (c, b, a) = LongArray(3) { left[it] - right[it] }
    if (a == 0L) {
        if (b == 0L) return if (c == 0L) "两边相等，任意实数都是解。" else "消去 x 后得到 $c = 0，方程无解。"
        return "移项并合并同类项\n${b}x = ${-c}\n\n两边同时除以 $b\nx = ${fraction(-c, b)}"
    }
    val delta = b * b - 4 * a * c
    val steps = "整理为 ax² + bx + c = 0\na = $a，b = $b，c = $c\n\n计算判别式\nΔ = b² − 4ac = $delta\n\n"
    if (delta < 0) return steps + "Δ < 0，方程没有实数解。"
    if (delta == 0L) return steps + "Δ = 0，方程有两个相等的实数根\nx₁ = x₂ = ${fraction(-b, 2 * a)}"
    val root = sqrt(delta.toDouble()).toLong()
    val roots = if (root * root == delta) {
        "x₁ = ${fraction(-b + root, 2 * a)}，x₂ = ${fraction(-b - root, 2 * a)}"
    } else {
        "x₁,₂ = (${-b} ± √$delta) / (${2 * a})"
    }
    return steps + "代入求根公式\nx = (−b ± √Δ) / (2a)\n$roots"
}
