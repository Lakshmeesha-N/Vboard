package app.vboard.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LanguageListTest {
    @Test
    fun all_holds23ExactNames() {
        assertEquals(23, LanguageList.ALL.size)
        assertTrue(LanguageList.ALL.contains("Urdu"))
        assertTrue(LanguageList.ALL.contains("Kannada"))
        assertFalse(LanguageList.ALL.contains("Mandarin Chinese"))
    }

    @Test
    fun pickerOrder_pinsTopThreeThenAlphabeticalRest() {
        val order = LanguageList.pickerOrder()
        assertEquals(listOf("Kannada", "Hindi", "English"), order.take(3))
        assertEquals(LanguageList.ALL.sorted().filter { it !in LanguageList.PINNED }, order.drop(3))
    }

    @Test
    fun toggle_preservesPickOrder() {
        val sel = LanguageList.toggle(LanguageList.toggle(emptyList(), "Hindi"), "Kannada")
        assertEquals(listOf("Hindi", "Kannada"), sel)
    }

    @Test
    fun toggle_removesOnSecondTap() {
        assertEquals(emptyList<String>(), LanguageList.toggle(listOf("Hindi"), "Hindi"))
    }

    @Test
    fun toggle_ignoresSixthAndUnknown() {
        val full = listOf("Kannada", "Hindi", "English", "Tamil", "Telugu")
        assertEquals(full, LanguageList.toggle(full, "Marathi"))
        assertEquals(emptyList<String>(), LanguageList.toggle(emptyList(), "Klingon"))
    }

    @Test
    fun isValid_requiresOneToFiveKnown() {
        assertFalse(LanguageList.isValid(emptyList()))
        assertTrue(LanguageList.isValid(listOf("Kannada")))
        assertTrue(LanguageList.isValid(listOf("Kannada", "Hindi", "English", "Tamil", "Telugu")))
        assertFalse(LanguageList.isValid(listOf("Kannada", "Hindi", "English", "Tamil", "Telugu", "Thai")))
        assertFalse(LanguageList.isValid(listOf("Klingon")))
    }

    @Test
    fun isAtMax_trueAtFiveOrMore() {
        assertFalse(LanguageList.isAtMax(listOf("Kannada")))
        assertTrue(LanguageList.isAtMax(listOf("Kannada", "Hindi", "English", "Tamil", "Telugu")))
    }

    @Test
    fun format_joinsWithCommaNoSpaces() {
        assertEquals("Kannada,Hindi,English", LanguageList.format(listOf("Kannada", "Hindi", "English")))
    }

    @Test
    fun parse_handlesNullBlankAndNoise() {
        assertEquals(emptyList<String>(), LanguageList.parse(null))
        assertEquals(emptyList<String>(), LanguageList.parse("  "))
        assertEquals(
            listOf("Kannada", "English"),
            LanguageList.parse("Kannada, English,English,Klingon")
        )
    }

    @Test
    fun hasLanguages_falseUntilValidSave() {
        assertFalse(LanguageList.hasLanguages(null))
        assertFalse(LanguageList.hasLanguages(""))
        assertFalse(LanguageList.hasLanguages("Kannada,Hindi,English,Tamil,Telugu,Thai"))
        assertTrue(LanguageList.hasLanguages("Kannada,English"))
    }

    @Test
    fun move_reordersAndGuardsIndices() {
        val list = listOf("Kannada", "Hindi", "English")
        assertEquals(listOf("Hindi", "Kannada", "English"), LanguageList.move(list, 1, 0))
        assertEquals(listOf("Hindi", "English", "Kannada"), LanguageList.move(list, 0, 2))
        assertEquals(list, LanguageList.move(list, 0, 0))
        assertEquals(list, LanguageList.move(list, -1, 2))
        assertEquals(list, LanguageList.move(list, 0, 9))
    }

    @Test
    fun addEnd_appendsAndRespectsLimits() {
        assertEquals(listOf("Kannada", "Tamil"), LanguageList.addEnd(listOf("Kannada"), "Tamil"))
        val full = listOf("Kannada", "Hindi", "English", "Tamil", "Telugu")
        assertEquals(full, LanguageList.addEnd(full, "Marathi"))
        assertEquals(listOf("Kannada"), LanguageList.addEnd(listOf("Kannada"), "Kannada"))
        assertEquals(emptyList<String>(), LanguageList.addEnd(emptyList(), "Klingon"))
    }

    @Test
    fun removeAt_shrinksAndProtectsLast() {
        assertEquals(
            listOf("Kannada", "English"),
            LanguageList.removeAt(listOf("Kannada", "Hindi", "English"), 1)
        )
        assertEquals(listOf("Kannada"), LanguageList.removeAt(listOf("Kannada"), 0))
        assertEquals(
            listOf("Kannada", "Hindi"),
            LanguageList.removeAt(listOf("Kannada", "Hindi"), 9)
        )
    }

    @Test
    fun addSheetOrder_priorityFirstThenPickerOrder() {
        assertEquals(
            listOf(
                "Kannada", "Hindi", "Tamil", "Telugu",
                "English", "Assamese", "Bengali", "Bodo"
            ),
            LanguageList.addSheetOrder(listOf("French", "German")).take(8)
        )
        assertEquals(
            listOf("Tamil", "Telugu", "English", "Assamese"),
            LanguageList.addSheetOrder(listOf("Kannada", "Hindi")).take(4)
        )
    }

    @Test
    fun nativeScript_onlyNonLatin() {
        assertEquals("ಕನ್ನಡ", LanguageList.nativeScript("Kannada"))
        assertEquals("हिन्दी", LanguageList.nativeScript("Hindi"))
        assertEquals(null, LanguageList.nativeScript("English"))
        assertEquals(null, LanguageList.nativeScript("Klingon"))
    }
}
