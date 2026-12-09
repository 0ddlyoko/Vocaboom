package me.oddlyoko.vocaboom.client.language

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import me.oddlyoko.vocaboom.Vocaboom
import me.oddlyoko.vocaboom.client.ManagerClientState
import me.oddlyoko.vocaboom.destruction.VariantFamilies
import net.minecraft.client.Minecraft
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.core.registries.Registries
import net.minecraft.resources.Identifier
import net.minecraft.world.entity.EntityTypes
import net.minecraft.world.item.BlockItem
import net.minecraft.world.item.Item
import net.minecraft.world.item.Items
import net.minecraft.world.item.alchemy.Potion
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import kotlin.math.min

internal class LanguageItemMatcher {
    // Read by the audio worker, rebuilt on the client thread: always replaced whole, never changed in place.
    @Volatile
    private var byLanguage: Map<String, Map<String, Target>> = emptyMap()
    private var customAliases: List<ManagerClientState.DictionaryEntry> = listOf()

    fun rebuild(client: Minecraft) {
        val rebuilt = LinkedHashMap<String, Map<String, Target>>()
        for (pack in LanguagePackManager.activePacks()) {
            val aliases = HashMap<String, Target>()
            rebuilt[pack.id] = aliases
            val translations = loadTranslations(client, pack.id)
            registerMinecraftRegistry(client, pack.id, translations, aliases)
            builtInDictionary(client, pack.id)?.let { loadAliases(it, "vocaboom:dictionaries/${pack.id}.json", aliases) }
            packDictionary(pack)?.let { loadAliases(it, pack.dictionary.toString(), aliases) }
            loadCustomDictionary(pack.id, aliases)
        }
        byLanguage = rebuilt
    }

    fun setCustomAliases(entries: List<ManagerClientState.DictionaryEntry>, client: Minecraft) {
        customAliases = entries.toList()
        rebuild(client)
    }

    /**
     * One match per distinct target named in [recognizedText], keeping the longest alias that names it. [Match.spoken] is how
     * many times the target is named: the most of any of its aliases, so "minerai de fer, fer" names iron ore twice.
     */
    fun matchAll(language: String, recognizedText: String): List<Match> {
        val aliases = byLanguage[language] ?: return emptyList()
        val text = normalize(recognizedText)
        return RecognitionText.aliasesIn(text, aliases.keys)
            .groupBy { aliases.getValue(it) }
            .map { (target, named) -> Match(target.type, target.id, named.first(), language, named.maxOf { RecognitionText.countAlias(text, it) }) }
    }

    private fun registerMinecraftRegistry(client: Minecraft, language: String, translations: JsonObject, aliases: MutableMap<String, Target>) {
        val tokens = HashMap<String, Target>()
        val ambiguous = HashSet<String>()
        for (item in BuiltInRegistries.ITEM) {
            val id = BuiltInRegistries.ITEM.getKey(item)
            // A seed or crop item (carrot -> carrots) is not a block id: target the item, the server finds its block.
            val target = if (item is BlockItem && BuiltInRegistries.BLOCK.getKey(item.block) == id) Target("block", id) else Target("item", id)
            addTranslated(translations, item.descriptionId, target, aliases, tokens, ambiguous)
            if (language == "en_us") {
                addAlias(id.path.replace('_', ' '), target, aliases)
            }
        }
        for (block in BuiltInRegistries.BLOCK) {
            val id = BuiltInRegistries.BLOCK.getKey(block)
            if (!BuiltInRegistries.ITEM.containsKey(id) || BuiltInRegistries.ITEM.getValue(id) !is BlockItem) {
                val target = Target("block", id)
                addTranslated(translations, block.descriptionId, target, aliases, tokens, ambiguous)
                if (language == "en_us") {
                    addAlias(id.path.replace('_', ' '), target, aliases)
                }
            }
        }
        for (type in BuiltInRegistries.ENTITY_TYPE) {
            val id = BuiltInRegistries.ENTITY_TYPE.getKey(type)
            if (type != EntityTypes.PLAYER) {
                val target = Target("entity", id)
                addTranslated(translations, type.descriptionId, target, aliases, tokens, ambiguous)
                if (language == "en_us") {
                    addAlias(id.path.replace('_', ' '), target, aliases)
                }
            }
        }
        registerPotions(client, language, translations, aliases, tokens, ambiguous)
        tokens.forEach { (token, target) ->
            if (token !in ambiguous) {
                aliases.putIfAbsent(token, target)
            }
        }
    }

    private fun registerPotions(
        client: Minecraft,
        language: String,
        translations: JsonObject,
        aliases: MutableMap<String, Target>,
        tokens: MutableMap<String, Target>,
        ambiguous: MutableSet<String>,
    ) {
        val level = client.level ?: return
        val registry = level.registryAccess().lookupOrThrow(Registries.POTION)
        val forms = listOf(Items.POTION, Items.SPLASH_POTION, Items.LINGERING_POTION, Items.TIPPED_ARROW)
        for (entry in registry.listElements().toList()) {
            val location = entry.unwrapKey().map { it.identifier() }.orElse(null) ?: continue
            val id = VariantFamilies.potionFamilyId(location)
            val target = Target("potion", id)
            for (form in forms) {
                val key = potionKey(form, entry.value())
                addTranslated(translations, key, target, aliases, tokens, ambiguous)
            }
            if (language == "en_us") {
                addAlias(id.path.replace('_', ' '), target, aliases)
            }
        }
    }

    private fun loadCustomDictionary(language: String, aliases: MutableMap<String, Target>) {
        for (entry in customAliases) {
            if (entry.language == "all" || entry.language == language) {
                if (entry.type == "none") {
                    aliases.remove(normalize(entry.alias))
                    continue
                }
                val id = Identifier.tryParse(entry.id)
                if (id != null && valid(entry.type, id)) {
                    addAlias(entry.alias, target(entry.type, id), aliases)
                }
            }
        }
    }

    private data class Target(val type: String, val id: Identifier)

    data class Match(val type: String, val id: Identifier, val alias: String, val language: String, val spoken: Int = 1)

    companion object {
        /** Translation key of [potion] in [form] (potion, splash, lingering, tipped arrow): `item.minecraft.potion.effect.swiftness`. */
        fun potionKey(form: Item, potion: Potion): String = "${form.descriptionId}.effect.${potion.name()}"

        private fun addTranslated(
            translations: JsonObject,
            key: String,
            target: Target,
            aliases: MutableMap<String, Target>,
            tokens: MutableMap<String, Target>,
            ambiguous: MutableSet<String>,
        ) {
            if (translations.has(key)) {
                val translated = translations.get(key).asString
                addAlias(translated, target, aliases)
                collectTokens(translated, target, tokens, ambiguous)
            }
        }

        private fun collectTokens(text: String, target: Target, candidates: MutableMap<String, Target>, ambiguous: MutableSet<String>) {
            val stopWords = setOf(
                "block", "bloc", "blocs", "with", "without", "from", "pour", "avec", "sans", "dans",
                "sous", "dessus", "the", "des", "une", "les", "sur", "par", "vers",
            )
            val words = normalize(text).split(" ")
            for (word in words) {
                if (word.length >= 4 && word !in stopWords) {
                    val previous = candidates.putIfAbsent(word, target)
                    if (previous != null && previous != target) {
                        ambiguous.add(word)
                    }
                }
            }
            for (size in 2..min(3, words.size)) {
                for (start in 0..words.size - size) {
                    val phrase = words.subList(start, start + size).joinToString(" ")
                    if (phrase.length >= 7) {
                        val previous = candidates.putIfAbsent(phrase, target)
                        if (previous != null && previous != target) {
                            ambiguous.add(phrase)
                        }
                    }
                }
            }
        }

        /** Loads the pack's `dictionary.json`; a malformed entry is logged and skipped instead of dropping the rest. */
        /** The word list shipped in the mod (`assets/vocaboom/dictionaries/<language>.json`), overridable by resource packs. */
        private fun builtInDictionary(client: Minecraft, language: String): JsonArray? {
            val location = Identifier.fromNamespaceAndPath(Vocaboom.MOD_ID, "dictionaries/$language.json")
            return try {
                client.resourceManager.getResource(location).map { resource ->
                    resource.openAsReader().use { JsonParser.parseReader(it).asJsonObject.getAsJsonArray("aliases") }
                }.orElse(null)
            } catch (exception: Exception) {
                Vocaboom.LOGGER.warn("Dictionnaire intégré illisible : {}", location, exception)
                null
            }
        }

        private fun packDictionary(pack: LanguagePackManager.ActivePack): JsonArray? = try {
            Files.newBufferedReader(pack.dictionary, StandardCharsets.UTF_8).use { JsonParser.parseReader(it).asJsonObject.getAsJsonArray("aliases") }
        } catch (exception: Exception) {
            Vocaboom.LOGGER.warn("Dictionnaire illisible : {}", pack.dictionary, exception)
            null
        }

        /** Registers `{ "words": [...], "type": ..., "target": ... }` entries; a malformed entry is logged and skipped. */
        private fun loadAliases(entries: JsonArray, source: String, aliases: MutableMap<String, Target>) {
            entries.forEachIndexed { index, element ->
                try {
                    val entry = element.asJsonObject
                    val type = entry.get("type").asString
                    val id = Identifier.tryParse(entry.get("target").asString)
                    if (id != null && valid(type, id)) {
                        val target = target(type, id)
                        entry.getAsJsonArray("words").forEach { addAlias(it.asString, target, aliases) }
                    }
                } catch (exception: Exception) {
                    Vocaboom.LOGGER.warn("Entrée n°{} ignorée dans {} : {}", index + 1, source, exception.toString())
                }
            }
        }

        /** Potions are grouped by family; family targets always live in our namespace, whatever the pack wrote. */
        private fun target(type: String, id: Identifier): Target = Target(
            type,
            when (type) {
                "potion" -> VariantFamilies.potionFamilyId(id)
                "family" -> Identifier.fromNamespaceAndPath(Vocaboom.MOD_ID, id.path)
                else -> id
            },
        )

        private fun valid(type: String, id: Identifier): Boolean = when (type) {
            "item" -> BuiltInRegistries.ITEM.containsKey(id)
            "block" -> BuiltInRegistries.BLOCK.containsKey(id)
            "entity" -> BuiltInRegistries.ENTITY_TYPE.containsKey(id) && BuiltInRegistries.ENTITY_TYPE.getValue(id) != EntityTypes.PLAYER
            "potion" -> id.namespace == "minecraft"
            "family" -> true
            else -> false
        }

        private fun addAlias(text: String, target: Target, aliases: MutableMap<String, Target>) {
            val normalized = normalize(text)
            if (RecognitionText.isUsableAlias(normalized)) {
                aliases[normalized] = target
            }
        }

        private fun loadTranslations(client: Minecraft, language: String): JsonObject {
            try {
                val resource = client.resourceManager.getResource(Identifier.fromNamespaceAndPath("minecraft", "lang/$language.json"))
                if (resource.isPresent) {
                    return resource.get().openAsReader().use { JsonParser.parseReader(it).asJsonObject }
                }
            } catch (ignored: Exception) {
            }
            return JsonObject()
        }

        /** Rows `[words, "LANG · source · type · target"]` of the built-in and pack dictionaries, for the manager screen. */
        fun activeDictionaryRows(): List<Array<String>> {
            val client = Minecraft.getInstance()
            val result = ArrayList<Array<String>>()
            for (pack in LanguagePackManager.activePacks()) {
                for ((source, entries) in listOf("intégré" to builtInDictionary(client, pack.id), "pack" to packDictionary(pack))) {
                    entries?.forEach { element ->
                        try {
                            val entry = element.asJsonObject
                            val words = entry.getAsJsonArray("words").map { it.asString }
                            result.add(
                                arrayOf(
                                    words.joinToString(" · "),
                                    "${pack.id.uppercase()} · $source · ${entry.get("type").asString} · ${entry.get("target").asString}",
                                ),
                            )
                        } catch (ignored: Exception) {
                        }
                    }
                }
            }
            return result
        }

        fun potionDictionaryEntries(client: Minecraft): List<Array<String>> {
            val result = ArrayList<Array<String>>()
            val level = client.level ?: return result
            for (pack in LanguagePackManager.activePacks()) {
                val translations = loadTranslations(client, pack.id)
                val registry = level.registryAccess().lookupOrThrow(Registries.POTION)
                for (entry in registry.listElements().toList()) {
                    val id = entry.unwrapKey().map { it.identifier() }.orElse(null) ?: continue
                    val key = potionKey(Items.POTION, entry.value())
                    if (translations.has(key)) {
                        result.add(arrayOf(translations.get(key).asString, "${pack.id.uppercase()} · Potion · $id"))
                    }
                }
            }
            return result
        }

        private fun normalize(value: String): String = RecognitionText.normalize(value)
    }
}
