package com.stdeel.core

import kotlin.test.*

class SolveTest {
    @Test fun originalTabs() {
        assertEquals(listOf(Page.Home, Page.Knowledge, Page.Library, Page.Settings), tabs)
    }

    @Test fun subquestions() {
        val raw = """{"questions":[{"content":"（1）甲","answer":"A","subject":"物理","knowledge_points":["力"]},{"content":"（2）乙","answer":"B","solution":"推导"}]}"""
        val items = solvedQuestions(raw, "")
        assertEquals(listOf("力"), items[0].points)
        assertEquals("推导",items[1].solution)
        assertEquals("（1）甲\n\nA", liveText(raw.substringBefore("subject")))
    }

    @Test fun emptyOrBrokenReplyIsNotAnAnswer() {
        for (raw in listOf("", """{"questions":[]}""", """{"questions":[{"answer":""")) {
            assertFailsWith<UserFailure> { solvedQuestions(raw, "") }
        }
    }

    @Test fun formula() {
        assertEquals("x² ± √(2)",readableMath("""\(x^2 \pm \sqrt{2}\)"""))
        assertEquals("(1)/(2)",readableMath("""$\frac{1}{2}$"""))
        val unknown = """\(\custom{x}\)"""
        assertEquals(unknown,readableMath(unknown))
    }
}
