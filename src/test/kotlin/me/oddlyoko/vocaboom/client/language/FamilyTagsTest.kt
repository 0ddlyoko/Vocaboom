package me.oddlyoko.vocaboom.client.language

import com.google.gson.JsonParser
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.nio.file.Files
import java.nio.file.Path

/** A missing required reference makes Minecraft drop the whole tag, so every family would silently become empty. */
class FamilyTagsTest {
    private val lang = javaClass.getResourceAsStream("/assets/minecraft/lang/en_us.json")
        ?.reader(Charsets.UTF_8)?.use { JsonParser.parseReader(it).asJsonObject.keySet() }

    @Test
    fun `every family tag reference exists`() {
        val root = Path.of("src/main/resources/data/vocaboom/tags")
        val files = Files.walk(root).use { stream -> stream.filter { it.toString().endsWith(".json") }.toList() }
        assertTrue(files.size > 10)
        for (file in files) {
            val kind = file.parent.fileName.toString()
            val values = Files.newBufferedReader(file).use { JsonParser.parseReader(it).asJsonObject.getAsJsonArray("values") }
            for (value in values) {
                val (id, required) = if (value.isJsonObject) {
                    value.asJsonObject.get("id").asString to (value.asJsonObject.get("required")?.asBoolean ?: true)
                } else {
                    value.asString to true
                }
                if (id.startsWith("#")) {
                    val (namespace, path) = id.substring(1).split(":")
                    val resource = javaClass.getResource("/data/$namespace/tags/$kind/$path.json")
                    assertTrue(resource != null || !required, "$file: unknown tag $id")
                } else if (lang != null && id.startsWith("minecraft:")) {
                    val path = id.removePrefix("minecraft:")
                    assertTrue("block.minecraft.$path" in lang || "item.minecraft.$path" in lang, "$file: unknown id $id")
                }
            }
        }
    }
}
