package com.stdeel.core

import kotlin.test.*

class EquationTest {
    @Test fun linear() {
        assertTrue(solveEquation("3x − 1 = 5x + 2").endsWith("x = -3/2"))
        assertTrue(solveEquation("2x = x + x").contains("任意"))
        assertTrue(solveEquation("x + 1 = x").contains("无解"))
    }
    @Test fun quadratic() {
        assertTrue(solveEquation("x² − 5x + 6 = 0").endsWith("x₁ = 3，x₂ = 2"))
        assertTrue(solveEquation("0 = 4x^2 + 4x + 1").endsWith("x₂ = -1/2"))
        assertTrue(solveEquation("x² = 2").contains("√8"))
        assertTrue(solveEquation("x² = -1").contains("没有实数解"))
    }
    @Test fun formula() {
        assertEquals("x² ± √(2)",readableMath("""\(x^2 \pm \sqrt{2}\)"""))
        assertEquals("(1)/(2)",readableMath("""$\frac{1}{2}$"""))
        val unknown = """\(\custom{x}\)"""
        assertEquals(unknown,readableMath(unknown))
    }

    @Test fun invalid() {
        for (q in listOf("x²", "x=x=2", "x^3=1", "x2=0", "999999999x=0", "=1", "x++3=0")) {
            assertFailsWith<IllegalArgumentException> { solveEquation(q) }
        }
    }
}
