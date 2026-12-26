package io.github.warren.namedrop

import io.github.warren.namedrop.ui.theme.AppTheme
import org.junit.Assert.assertEquals
import org.junit.Test

class AppThemeTest {
    @Test fun readsBackEveryThemeAndFallsBackToThePhones() {
        for (t in AppTheme.entries) assertEquals(t, AppTheme.named(t.name))
        assertEquals(AppTheme.SYSTEM, AppTheme.named(null))
        assertEquals(AppTheme.SYSTEM, AppTheme.named("SEPIA"))
    }
}
