package me.oddlyoko.vocaboom.client.language

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class LanguagePackManagerTest {
    private val hash = "a".repeat(64)

    private fun variant(url: String, size: Long = 42) =
        """{"id": "small", "version": "1.0.0", "download_url": "$url", "archive_size": $size, "sha256": "$hash"}"""

    @Test
    fun `catalog keeps only https packs within the size limit`() {
        val json = """
            {"schema_version": 2, "languages": [{"id": "fr_fr", "language": "French", "native_name": "Français", "variants": [
                ${variant("https://example.org/fr.zip")},
                ${variant("http://example.org/fr.zip")},
                ${variant("https://example.org/huge.zip", size = 3_000_000_000)}
            ]}]}
        """
        val packs = LanguagePackManager.parseCatalog(json)
        assertEquals(1, packs.size)
        assertEquals("fr_fr:small", packs.single().key())
        assertEquals(hash.uppercase(), packs.single().sha256)
    }
}
