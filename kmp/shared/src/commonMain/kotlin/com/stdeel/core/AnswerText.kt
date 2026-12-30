package com.stdeel.core

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.text.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

// Keep the stored model response intact. Convert simple inline TeX only
// when rendering. Complex expressions remain selectable in source form.
private val commands = mapOf(
    "alpha" to "α","beta" to "β","gamma" to "γ","theta" to "θ","pi" to "π","Delta" to "Δ",
    "infty" to "∞","sum" to "∑","int" to "∫","times" to "×","div" to "÷","pm" to "±",
    "cdot" to "·","le" to "≤","leq" to "≤","ge" to "≥","geq" to "≥","ne" to "≠",
    "neq" to "≠","approx" to "≈","Rightarrow" to "⇒","rightarrow" to "→",
    "left" to "","right" to "","sin" to "sin","cos" to "cos","tan" to "tan","log" to "log"
)
private val command = Regex("""\\([a-zA-Z]+)""")
private val fractionTex = Regex("""\\d?frac\{([^{}]+)\}\{([^{}]+)\}""")
private val sqrtTex = Regex("""\\sqrt\{([^{}]+)\}""")
private val scripts = Regex("""([\^_])(?:\{([-+0-9]+)\}|([0-9]))""")
private val delimited = Regex("""\\\((.+?)\\\)|\\\[(.+?)\\]|\$\$([^$]+)\$\$|\$([^$\n]+)\$""", RegexOption.DOT_MATCHES_ALL)
private val strong = Regex("""\*\*([^\n*]+)\*\*""")

internal fun readableMath(raw: String) = delimited.replace(raw) { m ->
    val tex = m.groupValues.drop(1).first { it.isNotEmpty() }.trim()
    val expanded = fractionTex.replace(tex) { "(${it.groupValues[1]})/(${it.groupValues[2]})" }
    val roots = sqrtTex.replace(expanded) { "√(${it.groupValues[1]})" }
    val symbols = command.replace(roots) { commands[it.groupValues[1]] ?: it.value }
    if ('\\' in symbols) m.value else scripts.replace(symbols) { token ->
        val glyphs = if (token.groupValues[1]=="^") "⁰¹²³⁴⁵⁶⁷⁸⁹⁺⁻" else "₀₁₂₃₄₅₆₇₈₉₊₋"
        token.groupValues.drop(2).joinToString("").map { glyphs["0123456789+-".indexOf(it)] }.joinToString("")
    }
}

@Composable
fun AnswerText(source: String, streaming: Boolean = false) {
    val text = remember(source,streaming) {
        if (streaming) AnnotatedString(source) else buildAnnotatedString {
            val body = readableMath(source)
            var start = 0
            for (match in strong.findAll(body)) {
                append(body.substring(start,match.range.first))
                withStyle(SpanStyle(fontWeight=FontWeight.Bold)) { append(match.groupValues[1]) }
                start = match.range.last+1
            }
            append(body.substring(start))
        }
    }
    Text(text,fontSize=17.sp,lineHeight=28.sp)
}
