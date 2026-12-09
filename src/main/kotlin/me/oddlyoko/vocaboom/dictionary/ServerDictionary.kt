package me.oddlyoko.vocaboom.dictionary

import com.google.gson.Gson
import com.google.gson.GsonBuilder
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import me.oddlyoko.vocaboom.Vocaboom
import me.oddlyoko.vocaboom.util.keepBrokenCopy
import me.oddlyoko.vocaboom.util.writeStringAtomically
import net.fabricmc.loader.api.FabricLoader
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.resources.Identifier
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path

object ServerDictionary {
    private val GSON: Gson = GsonBuilder().setPrettyPrinting().create()
    private const val MAX_ENTRIES = 512
    /** `none` masks a word the game or a word list already knows. */
    /** A Minecraft language code such as fr_fr; also the id of a language pack. */
    val LANGUAGE_ID = Regex("[a-z]{2,3}_[a-z0-9]{2,8}")
    private val TYPES = setOf("item", "block", "entity", "potion", "family", "none")
    private val ENTRIES = ArrayList<Entry>()
    private var file: Path? = null

    @Synchronized
    fun load() {
        val path = FabricLoader.getInstance().configDir.resolve(Vocaboom.MOD_ID).resolve("custom-dictionary.json")
        file = path
        ENTRIES.clear()
        if (!Files.isRegularFile(path)) {
            return
        }
        val result = try {
            replaceFromJson(Files.readString(path, StandardCharsets.UTF_8), false)
        } catch (exception: Exception) {
            UpdateResult(false, exception.toString())
        }
        if (!result.success) {
            ENTRIES.clear()
            Vocaboom.LOGGER.error("Dictionnaire serveur ignoré ({}), copie gardée dans {}", result.message, path.keepBrokenCopy())
        }
    }

    @Synchronized
    fun replaceFromJson(json: String): UpdateResult = replaceFromJson(json, true)

    private fun replaceFromJson(json: String, save: Boolean): UpdateResult {
        try {
            val array = JsonParser.parseString(json).asJsonArray
            if (array.size() > MAX_ENTRIES) {
                return UpdateResult(false, "$MAX_ENTRIES entrées personnalisées maximum")
            }
            val validated = ArrayList<Entry>()
            val seen = HashSet<String>()
            for (element in array) {
                val obj = element.asJsonObject
                val alias = obj.get("alias").asString.javaTrim()
                val type = obj.get("type").asString.lowercase().javaTrim()
                val language = if (obj.has("language")) obj.get("language").asString.lowercase().javaTrim() else "all"
                val id = Identifier.tryParse(obj.get("id").asString.javaTrim())
                if (alias.length < 2 || alias.length > 64) {
                    return UpdateResult(false, "Chaque mot doit contenir entre 2 et 64 caractères")
                }
                if (type !in TYPES || id == null || id.toString().length > 128 || !validTarget(type, id)) {
                    return UpdateResult(false, "Cible invalide pour « $alias »")
                }
                if (language != "all" && !language.matches(LANGUAGE_ID)) {
                    return UpdateResult(false, "Langue invalide pour « $alias »")
                }
                if (!seen.add("$language|${alias.lowercase()}")) {
                    return UpdateResult(false, "Alias en double : $alias")
                }
                validated.add(Entry(alias, language, type, id.toString()))
            }
            ENTRIES.clear()
            ENTRIES.addAll(validated)
            if (save) {
                save()
            }
            return UpdateResult(true, "${ENTRIES.size} entrées personnalisées enregistrées")
        } catch (ignored: Exception) {
            return UpdateResult(false, "Dictionnaire JSON invalide")
        }
    }

    private fun validTarget(type: String, id: Identifier): Boolean = when (type) {
        "item" -> BuiltInRegistries.ITEM.containsKey(id)
        "block" -> BuiltInRegistries.BLOCK.containsKey(id)
        "entity" -> BuiltInRegistries.ENTITY_TYPE.containsKey(id)
        "potion" -> id.namespace == "minecraft"
        "family" -> id.namespace == Vocaboom.MOD_ID
        "none" -> true
        else -> false
    }

    @Synchronized
    fun json(): String {
        val array = JsonArray()
        for (entry in ENTRIES) {
            val obj = JsonObject()
            obj.addProperty("alias", entry.alias)
            obj.addProperty("language", entry.language)
            obj.addProperty("type", entry.type)
            obj.addProperty("id", entry.id)
            array.add(obj)
        }
        return GSON.toJson(array)
    }

    private fun save() {
        val path = file ?: return
        try {
            Files.createDirectories(path.parent)
            path.writeStringAtomically("${json()}${System.lineSeparator()}")
        } catch (exception: Exception) {
            Vocaboom.LOGGER.error("Impossible d'enregistrer {}", path, exception)
        }
    }

    /** Java's `String.trim()`: strips chars <= U+0020, unlike Kotlin's Unicode-whitespace `trim()`. */
    private fun String.javaTrim(): String = trim { it <= ' ' }

    data class Entry(val alias: String, val language: String, val type: String, val id: String)

    data class UpdateResult(val success: Boolean, val message: String)
}
