package me.oddlyoko.vocaboom.client.language

import com.google.gson.JsonParser
import net.minecraft.resources.ResourceLocation
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource

/** Guards the hand-edited word lists: valid entries, usable words, no duplicates, and families backed by a tag. */
class DictionaryResourcesTest {
    @ParameterizedTest
    @ValueSource(strings = ["fr_fr", "en_us"])
    fun `built-in dictionary is consistent`(language: String) {
        val stream = javaClass.getResourceAsStream("/assets/vocaboom/dictionaries/$language.json")
        assertNotNull(stream, "missing dictionary $language")
        val root = stream!!.reader(Charsets.UTF_8).use { JsonParser.parseReader(it).asJsonObject }
        assertTrue(root.get("language").asString == language)
        val seen = HashSet<String>()
        for (element in root.getAsJsonArray("aliases")) {
            val entry = element.asJsonObject
            val type = entry.get("type").asString
            val target = ResourceLocation.tryParse(entry.get("target").asString)
            assertNotNull(target, "bad target in $entry")
            assertTrue(type in setOf("item", "block", "entity", "potion", "family"), "bad type in $entry")
            if (type == "family") {
                val tags = listOf("block", "item").map { "/data/${target!!.namespace}/tags/$it/${target.path}.json" }
                assertTrue(tags.any { javaClass.getResource(it) != null }, "family without tag: $tags")
            }
            for (word in entry.getAsJsonArray("words")) {
                val normalized = RecognitionText.normalize(word.asString)
                assertTrue(RecognitionText.isUsableAlias(normalized), "unusable word '$word'")
                assertTrue(seen.add(normalized), "duplicate word '$word' in $language")
            }
        }
    }
}
