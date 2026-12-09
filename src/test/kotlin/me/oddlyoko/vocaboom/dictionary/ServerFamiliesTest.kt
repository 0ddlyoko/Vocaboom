package me.oddlyoko.vocaboom.dictionary

import com.google.gson.JsonParser
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** Validation that needs no game registry: tag members only. */
class ServerFamiliesTest {
    private fun family(name: String, vararg members: String) =
        """{"name": "$name", "members": [${members.joinToString { "\"$it\"" }}]}"""

    @Test
    fun `tag families round-trip and empty ones are kept`() {
        val result = ServerFamilies.replaceFromJson("[${family("planks", "#minecraft:planks")}, ${family("leaves")}]")
        assertTrue(result.success, result.message)
        val saved = JsonParser.parseString(ServerFamilies.json()).asJsonArray
        assertEquals(listOf("planks", "leaves"), saved.map { it.asJsonObject.get("name").asString })
        assertEquals(0, saved[1].asJsonObject.getAsJsonArray("members").size())
    }

    @Test
    fun `bad names and duplicates are refused without changing the current families`() {
        ServerFamilies.replaceFromJson("[${family("ores", "#c:ores")}]")
        assertFalse(ServerFamilies.replaceFromJson("[${family("Minerai!", "#c:ores")}]").success)
        assertFalse(ServerFamilies.replaceFromJson("[${family("ores", "#c:ores")}, ${family("ores")}]").success)
        assertFalse(ServerFamilies.replaceFromJson("not json").success)
        assertEquals("ores", JsonParser.parseString(ServerFamilies.json()).asJsonArray.single().asJsonObject.get("name").asString)
    }
}
