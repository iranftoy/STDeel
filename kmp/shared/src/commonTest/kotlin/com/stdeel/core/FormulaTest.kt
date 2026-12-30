package com.stdeel.core

import kotlin.test.*

class FormulaTest {
    @Test fun jsonEscapesAreRepairedOnlyForModelContent() {
        val model = """{"questions":[{"content":"\(\theta\)","answer":"$\frac{1}{\sqrt{x^2+1}}$","solution":"第一行\n第二行 \beta \times \right) \neq \text{解}"}]}"""
        val q = solvedQuestions(model, "").single()
        assertEquals("""\(\theta\)""", q.question)
        assertEquals("""$\frac{1}{\sqrt{x^2+1}}$""", q.answer)
        assertEquals("第一行\n第二行 " + """\beta \times \right) \neq \text{解}""", q.solution)
        assertEquals(listOf(q.question, q.answer, q.solution).joinToString("\n\n"), liveText(model))
        val escaped = """{"answer":"\\frac{1}{2} \u03c0 \"a\" \n\t"}"""
        assertEquals(escaped, repairFormulaJson(escaped))
        assertEquals("\\frac{1}{2} π \"a\"", solvedQuestions(escaped, "").single().answer)
    }

    @Test fun mixedFormulaBoundaries() {
        val text = """由 \(x_i^{n+1}\) 可得 $\frac{a}{\sqrt{b}}$。
            |$$\begin{aligned}x&=1\\y&=2\end{aligned}$$
            |\[ \overrightarrow{AB} \]""".trimMargin()
        val parts = answerParts(text)
        assertEquals(text, parts.joinToString("") { it.raw })
        assertEquals(listOf("x_i^{n+1}", """\frac{a}{\sqrt{b}}""",
            """\begin{aligned}x&=1\\y&=2\end{aligned}""", """\overrightarrow{AB}"""), parts.mapNotNull { it.formula })
        assertEquals(listOf(false, false, true, true), parts.filter { it.formula != null }.map { it.display })
    }

    @Test fun previouslyDecodedControlEscapes() {
        val broken = "$" + "\u000Crac{1}{\theta}\neq\beta" + "$"
        val part = answerParts(broken).single()
        assertEquals("""\frac{1}{\theta}\neq\beta""", part.formula)
        assertEquals(broken, part.raw)
        assertEquals("x\n=1", recoverFormula("x\n=1"))
    }

    @Test fun incompleteAndEscapedMath() {
        for (source in listOf("""$\frac{1}{""", """\$12 和 \$34""", "普通中文 **重点**", """\(\sqrt{x}""")) {
            assertEquals(listOf(AnswerPart(source)), answerParts(source))
        }
        assertEquals("""\sqrt{x}""", answerParts("""\sqrt{x}""").single().formula)
    }
}
