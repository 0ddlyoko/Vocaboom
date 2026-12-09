package me.oddlyoko.vocaboom.client.language

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class RecognitionTextTest {
    @Test
    fun `normalize drops accents, case and punctuation`() {
        assertEquals("de l or", RecognitionText.normalize("De l'Or !"))
        assertEquals("emeraude", RecognitionText.normalize("Émeraude"))
        assertEquals("", RecognitionText.normalize("  "))
    }

    @Test
    fun `two letters are enough for an alias`() {
        assertTrue(RecognitionText.isUsableAlias("or"))
        assertFalse(RecognitionText.isUsableAlias("o"))
    }

    @Test
    fun `aliases match whole words only`() {
        assertTrue(RecognitionText.containsAlias(RecognitionText.normalize("de l'or partout"), "or"))
        assertTrue(RecognitionText.containsAlias("du minerai de fer", "minerai de fer"))
        assertFalse(RecognitionText.containsAlias("dehors", "or"))
    }

    @Test
    fun `every alias of the phrase is found, longest first`() {
        val aliases = listOf("pomme", "terre", "pomme de terre", "pomme doree", "or")
        assertEquals(listOf("pomme de terre", "pomme", "terre"), RecognitionText.aliasesIn("une pomme de terre", aliases))
    }
}
