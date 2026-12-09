package app.vboard

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TopBarShortcutPolicyTest {

    @Test
    fun showsWhenStripEmptyAndIdle() {
        assertTrue(TopBarShortcutPolicy.shouldShow(toolsOpen = false, hasSuggestions = false, idleVisible = true))
    }

    @Test
    fun hidesWhenSuggestionsAppear() {
        assertFalse(TopBarShortcutPolicy.shouldShow(toolsOpen = false, hasSuggestions = true, idleVisible = true))
    }

    @Test
    fun hidesWhenToolsOpen() {
        assertFalse(TopBarShortcutPolicy.shouldShow(toolsOpen = true, hasSuggestions = false, idleVisible = true))
    }

    @Test
    fun hidesWhenIdleRowGone() {
        assertFalse(TopBarShortcutPolicy.shouldShow(toolsOpen = false, hasSuggestions = false, idleVisible = false))
    }
}
