package com.nikhil.niktv.ui

import org.junit.Assert.*
import org.junit.Test

class PinKeypadBufferTest {
    @Test fun digitBurstKeepsEveryDigitBeforeParentRecomposition() {
        val input = PinKeypadBuffer("", "")
        "1357".forEach { input.replace(0, input.current(0) + it) }
        assertEquals("1357", input.current(0))
        "1357".forEach { input.replace(1, input.current(1) + it) }
        assertEquals("1357", input.current(1))
        input.replace(1, input.current(1).dropLast(1))
        assertEquals("135", input.current(1))
    }
    @Test fun externalResetAndRemovedConfirmationCannotRetainAnotherProfilesDigits() {
        val input = PinKeypadBuffer("1357", "1357")
        input.synchronize("", null)
        assertEquals("", input.current(0))
        assertEquals("", input.current(1))
        input.replace(0, "2x5649")
        assertEquals("2564", input.current(0))
    }
}
