package me.oddlyoko.vocaboom.dictionary

import com.google.gson.GsonBuilder
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import me.oddlyoko.vocaboom.Vocaboom
import me.oddlyoko.vocaboom.destruction.VariantFamilies
import me.oddlyoko.vocaboom.dictionary.ServerDictionary.UpdateResult
import me.oddlyoko.vocaboom.util.keepBrokenCopy
import me.oddlyoko.vocaboom.util.writeStringAtomically
import net.fabricmc.loader.api.FabricLoader
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.core.registries.Registries
import net.minecraft.resources.Identifier
import net.minecraft.tags.TagKey
import net.minecraft.world.item.Item
import net.minecraft.world.level.block.Block
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path

/**
 * Families edited in game (`config/vocaboom/families.json`). A family named like a built-in tag family replaces it;
 * an empty one disables it. Members are block or item ids, or tags written `#namespace:path`.
 */
object ServerFamilies {
    private const val MAX_FAMILIES = 128
    /** Limits shared with the family editor, which checks them before sending. */
    const val MAX_MEMBERS = 256
    val NAME = Regex("[a-z0-9_]{1,32}")
    private val GSON = GsonBuilder().setPrettyPrinting().create()
    private val FAMILIES = LinkedHashMap<String, List<String>>()
    private var file: Path? = null

    @Synchronized
    fun load() {
        val path = FabricLoader.getInstance().configDir.resolve(Vocaboom.MOD_ID).resolve("families.json")
        file = path
        FAMILIES.clear()
        if (!Files.isRegularFile(path)) {
            return
        }
        val result = try {
            replaceFromJson(Files.readString(path, StandardCharsets.UTF_8), false)
        } catch (exception: Exception) {
            UpdateResult(false, exception.toString())
        }
        if (!result.success) {
            FAMILIES.clear()
            Vocaboom.LOGGER.error("Familles serveur ignorées ({}), copie gardée dans {}", result.message, path.keepBrokenCopy())
        }
    }

    @Synchronized
    fun replaceFromJson(json: String): UpdateResult = replaceFromJson(json, true)

    private fun replaceFromJson(json: String, save: Boolean): UpdateResult {
        val parsed = LinkedHashMap<String, List<String>>()
        try {
            val array = JsonParser.parseString(json).asJsonArray
            if (array.size() > MAX_FAMILIES) {
                return UpdateResult(false, "$MAX_FAMILIES familles maximum")
            }
            for (element in array) {
                val obj = element.asJsonObject
                val name = obj.get("name").asString.trim()
                if (!NAME.matches(name)) {
                    return UpdateResult(false, "Nom de famille invalide « $name » (a-z, 0-9, _)")
                }
                val members = obj.getAsJsonArray("members").map { it.asString.trim() }.distinct()
                if (members.size > MAX_MEMBERS) {
                    return UpdateResult(false, "$MAX_MEMBERS éléments maximum par famille")
                }
                members.firstOrNull { !validMember(it) }?.let { return UpdateResult(false, "Élément inconnu « $it » dans « $name »") }
                if (parsed.put(name, members) != null) {
                    return UpdateResult(false, "Famille en double : $name")
                }
            }
        } catch (ignored: Exception) {
            return UpdateResult(false, "Familles JSON invalides")
        }
        FAMILIES.clear()
        FAMILIES.putAll(parsed)
        if (save) {
            save()
        }
        return UpdateResult(true, "${FAMILIES.size} familles serveur enregistrées")
    }

    private fun validMember(member: String): Boolean {
        if (member.startsWith("#")) {
            return Identifier.tryParse(member.substring(1)) != null
        }
        val id = Identifier.tryParse(member) ?: return false
        return id.path != "air" && (BuiltInRegistries.BLOCK.containsKey(id) || BuiltInRegistries.ITEM.containsKey(id))
    }

    /** Blocks and items of the server family [name], or null when the server does not define it. */
    @Synchronized
    fun resolve(name: String): Pair<Set<Block>, Set<Item>>? {
        val members = FAMILIES[name] ?: return null
        val blocks = LinkedHashSet<Block>()
        val items = LinkedHashSet<Item>()
        for (member in members) {
            val id = Identifier.tryParse(member.removePrefix("#")) ?: continue
            if (member.startsWith("#")) {
                BuiltInRegistries.BLOCK.getTagOrEmpty(TagKey.create(Registries.BLOCK, id)).forEach { blocks.add(it.value()) }
                BuiltInRegistries.ITEM.getTagOrEmpty(TagKey.create(Registries.ITEM, id)).forEach { items.add(it.value()) }
            } else {
                if (BuiltInRegistries.BLOCK.containsKey(id)) blocks.add(BuiltInRegistries.BLOCK.getValue(id))
                if (BuiltInRegistries.ITEM.containsKey(id)) items.add(BuiltInRegistries.ITEM.getValue(id))
            }
        }
        items.addAll(VariantFamilies.itemsForBlocks(blocks))
        return blocks to items
    }

    @Synchronized
    fun json(): String {
        val array = JsonArray()
        for ((name, members) in FAMILIES) {
            val obj = JsonObject()
            obj.addProperty("name", name)
            obj.add("members", JsonArray().apply { members.forEach { add(it) } })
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
}
