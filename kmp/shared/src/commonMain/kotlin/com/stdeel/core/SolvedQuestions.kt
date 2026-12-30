package com.stdeel.core

import kotlinx.serialization.json.*

// Retain the Flutter client's response contract for photos and individual subquestions.
internal const val solvePrompt = """
你是一个数学及多学科解题助手。请分析图片中的题目，返回 JSON 格式：
{"questions": [{"id": 1, "content": "题目内容", "subject": "所属科目", "knowledge_points": ["知识点1","知识点2"], "answer": "答案", "solution": "简略解答过程", "confidence": 0.95}]}
- subject 是该题所属科目，取值如：数学、语文、英语、物理、化学、生物、政治、历史、地理、其他。不确定时给最可能的科目。
- knowledge_points 建议同时给出**章节级**与**考点级**两个层级（如 ["三角函数","两角和差公式"]），
  方便云端按章节兜底、按考点精确匹配。数学章节优先使用：集合与逻辑、不等式、函数与导数、
  三角函数、数列、空间向量与立体几何、直线与圆、直线方程、圆锥曲线、概率与统计、复数、平面向量；
  其他学科使用教材章节名。绝不要返回空数组。
- **知识点命名必须唯一且稳定**：同一个知识点在全库只能有一种写法，必须从上述章节名中取词，
  严禁自创同义词或缩写（例如只能写"直线与圆"，不得写"圆"/"圆的方程"/"直线和圆"；
  只能写"圆锥曲线"，不得写"圆锥曲线方程"）。这保证同一知识点的掌握度不会被拆成多行。
- 如果图片中有多道题，请在 questions 数组中分别返回。
- 若一道大题包含多个小题（如 (1)(2)(3) 或 ①②③），必须把每个小题拆成 questions 数组中的独立条目：
  在每个小题的 content 中保留小题编号与完整题干，并分别给出该小题自己的 answer、solution、knowledge_points；
  不要把多个小题合并在同一条目内，也不要只给整体答案。
- answer 与 solution 字段内部必须使用 Markdown 排版：可用 **加粗**、- 或 1. 列表、### 小标题、换行分段；
  数学公式一律使用标准 LaTeX 并用 ${'$'} 包裹（如 ${'$'}\frac{3}{4}${'$'}、${'$'}\sqrt{5}${'$'}、${'$'}x^{2}${'$'}、${'$'}\overrightarrow{AB}${'$'}），
  严禁使用 \(...\)、\[...\] 定界符，严禁输出 HTML 或代码块。
- **LaTeX 必须写完整命令名**：分式只能写 \frac{分子}{分母}（严禁写 frac32、frac{3}{4} 之外的简写），
  根号只能写 \sqrt{内容} 或 \sqrt[n]{内容}（严禁写 sqrt2、2sqrt2），
  字体命令必须带反斜杠（如 \mathbf{e}，严禁写 mathbf e）。
  换行用 \\，不要用 \\ 之外的裸反斜杠。
JSON 字符串中每个 LaTeX 反斜杠必须转义，例如 "answer":"$\\frac{1}{2}$"。
仅返回 JSON，不要附加任何解释性文字。
"""

// Some providers send one slash instead of two in JSON. Even valid JSON
// escapes such as \frac or \theta would otherwise decode into control characters.
private val ambiguousTex = Regex(
    """\\(?:frac|forall|flat|fbox|fracslash|beta|bar|begin|big[gGlLrR]?|binom|bot|boxed|boldsymbol|bm|backslash|because|bullet|bmod|breve|bf|right(?:arrow|leftharpoons|leftrightarrow)?|rangle|rbrace|rceil|rfloor|rho|root|rm|rightarrow|neq?|not(?:in)?|nabla|neg|nu|nmid|nolimits|newline|natural|newcommand|theta|tau|times|tan[h]?|text(?:bf|it|rm|sf|tt|normal|style|color)?|to|top|tilde|triangle|tfrac|tag|therefore)(?![a-zA-Z])"""
)

// Historical rows may already have been decoded with JSON control escapes.
// Recover known commands for display inside math only, leaving the database alone.
internal fun recoverFormula(tex: String): String = buildString(tex.length) {
    for ((index, c) in tex.withIndex()) {
        val prefix = when (c) {
            '\u000C' -> 'f'
            '\b' -> 'b'
            '\t' -> 't'
            '\r' -> 'r'
            '\n' -> 'n'
            else -> null
        }
        if (prefix != null && ambiguousTex.matchesAt("\\$prefix" + tex.substring(index + 1, minOf(index + 32, tex.length)), 0)) {
            append('\\').append(prefix)
        } else append(c)
    }
}

internal fun repairFormulaJson(input: String): String = buildString(input.length) {
    var i = 0
    while (i < input.length) {
        val c = input[i++]
        if (c != '\\' || i == input.length) {
            append(c)
            continue
        }
        val next = input[i]
        val valid = next in "\"\\/bfnrt" ||
            (next == 'u' && i + 4 < input.length && (1..4).all { input[i + it].digitToIntOrNull(16) != null })
        if (!valid || ambiguousTex.matchesAt(input, i - 1)) append('\\')
        append(c).append(next)
        i++
    }
}

internal fun solvedQuestions(raw: String, fallback: String): List<Entry> {
    val body = raw.trim().removePrefix("```json").removePrefix("```").removeSuffix("```").trim()
    val repaired = repairFormulaJson(body)
    val decoded = json(repaired) ?: json(repaired.substringAfter('{',"").substringBeforeLast('}',"").let { "{$it}" })
    val list = when (decoded) {
        is JsonArray -> decoded
        is Row -> decoded["questions"] as? JsonArray ?: if ("answer" in decoded) JsonArray(listOf(decoded)) else null
        else -> null
    }
    if (list == null && body.isNotEmpty() && !body.startsWith("{") && !body.startsWith("[")) {
        return listOf(Entry(fallback.ifBlank { "图片题目" }, body))
    }
    if (list.isNullOrEmpty()) throw UserFailure("没有识别到完整题目，请调整裁切范围后重试")
    return list.map { item ->
        val row = item as? Row ?: throw UserFailure("模型返回的题目格式不完整")
        val question = row.str("content",row.str("question_text")).trim().ifBlank { fallback.ifBlank { "图片题目" } }
        val answer = row.str("answer").trim()
        val steps = row.str("solution").trim()
        if (answer.isEmpty() && steps.isEmpty()) throw UserFailure("模型未返回答案")
        Entry(question,answer,steps,row.tags(),row.str("subject").trim().ifBlank { "未分类" })
    }
}

// Preview complete JSON string values as the response arrives, without showing raw JSON.
private val streamingField = Regex(""""(content|answer|solution)"\s*:\s*("(?:[^"\\]|\\.)*")""")
internal fun liveText(raw: String): String {
    val start = raw.trimStart().firstOrNull()
    if (start != '{' && start != '[' && start != '`') return raw
    return streamingField.findAll(raw).mapNotNull {
        (json(repairFormulaJson(it.groupValues[2])) as? JsonPrimitive)?.content
    }.joinToString("\n\n")
}
