package com.stdeel.core

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import com.hrm.latex.renderer.Latex
import com.hrm.latex.renderer.measure.rememberLatexMeasurer
import com.hrm.latex.renderer.model.LatexConfig
import com.hrm.latex.renderer.model.LatexTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.text.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

// Compact fallback for text-only previews.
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

internal data class AnswerPart(val raw: String, val formula: String? = null, val display: Boolean = false)

private val fence = Regex("""\\(?:\(|\[)|\$\$?""")
private val bareMath = Regex("""\\(?:[dt]?frac|sqrt|sum|int|lim|begin|vec|overrightarrow|boxed|mathbf|left|mathrm|binom|alpha|beta|theta|pi|sin|cos|tan|log|infty|times|cdot)\b""")
private fun String.escapedAt(index: Int): Boolean {
    var start = index
    while (start > 0 && this[start - 1] == '\\') start--
    return (index - start) % 2 != 0
}

// Keep markdown spans and TeX separate. Never feed an unfinished streaming
// formula into the parser. Only the display text changes, never stored rows.
internal fun answerParts(source: String, allowBare: Boolean = true): List<AnswerPart> = buildList {
    var start = 0
    var cursor = 0
    while (cursor < source.length) {
        val open = fence.find(source, cursor) ?: break
        cursor = open.range.last + 1
        if (source.escapedAt(open.range.first)) continue
        val close = when (open.value) {
            "\\(" -> "\\)"
            "\\[" -> "\\]"
            else -> open.value
        }
        var end = source.indexOf(close, cursor)
        while (end >= 0 && source.escapedAt(end)) end = source.indexOf(close, end + 1)
        if (end < 0) continue
        val tex = recoverFormula(source.substring(cursor, end)).trim()
        if (tex.isEmpty() || (close == "$" && '\n' in tex)) continue
        if (start < open.range.first) add(AnswerPart(source.substring(start, open.range.first)))
        cursor = end + close.length
        add(AnswerPart(source.substring(open.range.first, cursor), tex, close == "$$" || close == "\\]"))
        start = cursor
    }
    if (allowBare && start == 0 && !source.contains('$') && !fence.containsMatchIn(source) &&
        bareMath.containsMatchIn(source) && !source.contains(Regex("""[\u4e00-\u9fff]"""))) {
        add(AnswerPart(source, source.trim(), '\n' in source))
    } else if (start < source.length) add(AnswerPart(source.substring(start)))
}

private fun AnnotatedString.Builder.appendProse(body: String) {
    var start = 0
    for (match in strong.findAll(body)) {
        append(body.substring(start,match.range.first))
        withStyle(SpanStyle(fontWeight=FontWeight.Bold)) { append(match.groupValues[1]) }
        start = match.range.last+1
    }
    append(body.substring(start))
}

@Composable
fun AnswerText(source: String, streaming: Boolean = false) {
    val parts = remember(source, streaming) { answerParts(source, allowBare = !streaming) }
    if (parts.none { it.formula != null }) {
        Text(remember(source) { buildAnnotatedString { appendProse(source) } }, fontSize = 17.sp, lineHeight = 28.sp)
        return
    }
    val config = LatexConfig(fontSize = 17.sp, theme = LatexTheme.material3())
    val measurer = rememberLatexMeasurer(config)
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val width = constraints.maxWidth
        val density = LocalDensity.current
        val rows = remember(parts, width, density, config, measurer) {
            buildList {
                var line = AnnotatedString.Builder()
                var inline = mutableMapOf<String, InlineTextContent>()
                fun flush() {
                    val text = line.toAnnotatedString().let { value ->
                        val first = value.indexOfFirst { it != '\n' }.coerceAtLeast(0)
                        value.subSequence(first, value.indexOfLast { it != '\n' } + 1)
                    }
                    if (text.isNotEmpty()) add(MathRow(text, inline))
                    line = AnnotatedString.Builder()
                    inline = mutableMapOf()
                }
                parts.forEachIndexed { index, part ->
                    val formula = part.formula
                    val content = if (formula == null || formula.length > 8192) null
                        else measurer.inlineContent(formula, config)
                    if (content == null) {
                        line.appendProse(part.raw)
                    } else if (part.display || with(density) { content.placeholder.width.toPx() } >= width) {
                        flush()
                        add(MathRow(AnnotatedString(""), emptyMap(), formula))
                    } else {
                        val id = index.toString()
                        inline[id] = content
                        line.appendInlineContent(id, part.raw.replace('\n', ' '))
                    }
                }
                flush()
            }
        }
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            for (row in rows) {
                if (row.block != null) {
                    Box(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) {
                        Latex(row.block, config = config)
                    }
                } else {
                    Text(row.text, inlineContent = row.inline, fontSize = 17.sp, lineHeight = 28.sp)
                }
            }
        }
    }
}

private data class MathRow(
    val text: AnnotatedString,
    val inline: Map<String, InlineTextContent>,
    val block: String? = null,
)
