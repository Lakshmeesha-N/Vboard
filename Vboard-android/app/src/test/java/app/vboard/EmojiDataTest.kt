package app.vboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class EmojiDataTest {

    @Test
    fun categories_hasNineFixedTabs() {
        assertEquals(
            listOf(
                "Smileys", "People", "Animals", "Food", "Travel",
                "Activities", "Objects", "Symbols", "Flags",
            ),
            EmojiData.categories,
        )
    }

    @Test
    fun everyCategory_isNonEmpty() {
        EmojiData.categories.forEach { category ->
            assertTrue("$category is empty", EmojiData.emojisFor(category).isNotEmpty())
        }
    }

    @Test
    fun entries_areSingleGraphemesNoBlanks() {
        EmojiData.categories.forEach { category ->
            EmojiData.emojisFor(category).forEach { emoji ->
                assertTrue("$category has blank entry", emoji.isNotBlank())
                assertTrue(
                    "$category entry too long: $emoji",
                    emoji.codePointCount(0, emoji.length) <= EmojiRecents.MAX_CODE_POINTS,
                )
            }
        }
    }

    @Test
    fun entries_haveNoDuplicatesWithinCategory() {
        EmojiData.categories.forEach { category ->
            val list = EmojiData.emojisFor(category)
            assertEquals("$category has duplicates", list.size, list.toSet().size)
        }
    }

    @Test
    fun unknownCategory_givesEmpty() {
        assertEquals(emptyList<String>(), EmojiData.emojisFor("Recent"))
        assertEquals(emptyList<String>(), EmojiData.emojisFor("nope"))
    }

    @Test
    fun spotChecks_knownEntriesPresent() {
        assertTrue(EmojiData.emojisFor("Smileys").contains("😀"))
        assertTrue(EmojiData.emojisFor("People").contains("👍"))
        assertTrue(EmojiData.emojisFor("Animals").contains("🐶"))
        assertTrue(EmojiData.emojisFor("Food").contains("🍕"))
        assertTrue(EmojiData.emojisFor("Travel").contains("✈️"))
        assertTrue(EmojiData.emojisFor("Activities").contains("⚽"))
        assertTrue(EmojiData.emojisFor("Objects").contains("🎁"))
        assertTrue(EmojiData.emojisFor("Symbols").contains("❤️"))
        assertTrue(EmojiData.emojisFor("Flags").contains("🇮🇳"))
    }
}
