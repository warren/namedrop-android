package io.github.warren.namedrop

import io.github.warren.namedrop.ui.theme.InterfaceColor
import org.junit.Assert.assertEquals
import org.junit.Test

class InterfaceColorTest {
    @Test fun readsBackEveryColorAndFallsBackToBlue() {
        for (c in InterfaceColor.entries) assertEquals(c, InterfaceColor.named(c.name))
        assertEquals(InterfaceColor.BLUE, InterfaceColor.named(null))
        assertEquals(InterfaceColor.BLUE, InterfaceColor.named("MAUVE"))
    }
}
