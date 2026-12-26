package io.github.warren.namedrop.setup

import org.junit.Assert.assertEquals
import org.junit.Test

class LinkAccessTest {
    /** The same line as in the README. */
    @Test
    fun aloneOnTheList() {
        val command = "adb shell settings put global uids_allowed_on_restricted_networks 10556"
        assertEquals(command, LinkAccess.command(emptyList(), 10556))
        assertEquals(command, LinkAccess.command(listOf(10556), 10556))
    }

    @Test
    fun keepsOtherAppsOnTheList() {
        assertEquals("adb shell \"settings put global uids_allowed_on_restricted_networks '10550;10558;10556'\"", LinkAccess.command(listOf(10550, 10558), 10556))
    }
}
