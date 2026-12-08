package dev.vladon.vesna.launcher.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SearchExtrasTest {
    @Test
    fun arithmeticHonorsPrecedenceParenthesesAndNegatives() {
        assertEquals("7", calculateSearch("1 + 2 * 3"))
        assertEquals("-9", calculateSearch("-(1 + 2) * 3"))
        assertEquals("0.5", calculateSearch("1 / 2"))
        assertEquals("0", calculateSearch("1-1"))
        assertEquals("-5", calculateSearch("-5"))
    }

    @Test
    fun invalidExpressionsAndOverflowHaveNoResult() {
        for (expression in listOf("1/0", "1+", "2(3)", "1..2+3", "1+2 trailing", "7", "9".repeat(200) + "*" + "9".repeat(100), "(".repeat(40) + "1+1" + ")".repeat(40))) {
            assertNull(expression, calculateSearch(expression))
        }
    }
}
