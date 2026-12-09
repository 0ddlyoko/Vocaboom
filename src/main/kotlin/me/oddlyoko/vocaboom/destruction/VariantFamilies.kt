package me.oddlyoko.vocaboom.destruction

import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.resources.ResourceLocation
import net.minecraft.world.item.BlockItem
import net.minecraft.world.item.Item
import net.minecraft.world.level.block.Block

object VariantFamilies {
    private val COLORS = arrayOf(
        "white", "orange", "magenta", "light_blue", "yellow", "lime", "pink", "gray",
        "light_gray", "cyan", "purple", "blue", "brown", "green", "red", "black",
    )
    private val WOOD_TYPES = arrayOf(
        "dark_oak", "mangrove", "spruce", "birch", "jungle", "acacia", "cherry", "bamboo", "crimson", "warped", "oak",
    )
    private val TOOL_MATERIALS = arrayOf("wooden", "stone", "iron", "golden", "diamond", "netherite")
    private val ARMOR_MATERIALS = arrayOf("leather", "chainmail", "iron", "golden", "diamond", "netherite", "turtle")
    private val STONE_VARIANTS = setOf(
        "stone", "cobblestone", "mossy_cobblestone", "smooth_stone", "stone_bricks", "mossy_stone_bricks",
        "cracked_stone_bricks", "chiseled_stone_bricks", "stone_slab", "stone_stairs", "stone_brick_slab",
        "stone_brick_stairs", "stone_brick_wall", "mossy_stone_brick_slab", "mossy_stone_brick_stairs",
        "mossy_stone_brick_wall",
    )
    private val MEATS = setOf(
        "beef", "cooked_beef", "porkchop", "cooked_porkchop", "chicken", "cooked_chicken", "mutton", "cooked_mutton",
        "rabbit", "cooked_rabbit", "cod", "cooked_cod", "salmon", "cooked_salmon", "tropical_fish", "pufferfish",
        "rotten_flesh", "rabbit_stew",
    )

    fun expand(selected: Item): Set<Item> {
        val family = familyKey(BuiltInRegistries.ITEM.getKey(selected)) ?: return setOf(selected)
        val result = BuiltInRegistries.ITEM.filterTo(LinkedHashSet()) { family == familyKey(BuiltInRegistries.ITEM.getKey(it)) }
        if (result.isEmpty()) {
            result.add(selected)
        }
        return result
    }

    fun expand(selected: Block): Set<Block> {
        val family = familyKey(BuiltInRegistries.BLOCK.getKey(selected)) ?: return setOf(selected)
        val result = BuiltInRegistries.BLOCK.filterTo(LinkedHashSet()) { family == familyKey(BuiltInRegistries.BLOCK.getKey(it)) }
        if (result.isEmpty()) {
            result.add(selected)
        }
        return result
    }

    fun blocksForItems(items: Set<Item>): Set<Block> {
        val result = LinkedHashSet<Block>()
        val families = LinkedHashSet<String>()
        for (item in items) {
            if (item is BlockItem) {
                result.add(item.block)
            }
            val family = familyKey(BuiltInRegistries.ITEM.getKey(item))
            if (family != null) {
                families.add(family)
            }
        }
        if (families.isNotEmpty()) {
            for (block in BuiltInRegistries.BLOCK) {
                if (familyKey(BuiltInRegistries.BLOCK.getKey(block)) in families) {
                    result.add(block)
                }
            }
        }
        return result
    }

    fun itemsForBlocks(blocks: Set<Block>): Set<Item> {
        val result = LinkedHashSet<Item>()
        val families = LinkedHashSet<String>()
        for (block in blocks) {
            val family = familyKey(BuiltInRegistries.BLOCK.getKey(block))
            if (family != null) {
                families.add(family)
            }
        }
        for (item in BuiltInRegistries.ITEM) {
            if (item is BlockItem && item.block in blocks) {
                result.add(item)
            }
            val family = familyKey(BuiltInRegistries.ITEM.getKey(item))
            if (family != null && family in families) {
                result.add(item)
            }
        }
        return result
    }

    fun treeBlocks(): Set<Block> = BuiltInRegistries.BLOCK.filterTo(LinkedHashSet()) {
        val path = BuiltInRegistries.BLOCK.getKey(it).path
        path.endsWith("_log") || path.endsWith("_wood") || path.endsWith("_stem") || path.endsWith("_hyphae") ||
            path.endsWith("_leaves") || path == "mangrove_roots" || path == "muddy_mangrove_roots"
    }

    fun familyKey(id: ResourceLocation): String? {
        if (id.namespace != "minecraft") {
            return null
        }
        val path = id.path
        when {
            path in MEATS -> return "meats"
            path in setOf("chest", "trapped_chest", "ender_chest") -> return "chests"
            path in setOf("potion", "splash_potion", "lingering_potion") -> return "potion_bottles"
            path == "shulker_box" -> return "colored:shulker_box"
            path.endsWith("_boat") || path.endsWith("_chest_boat") || path.endsWith("_raft") || path.endsWith("_chest_raft") -> return "boats"
            path == "bucket" || path.endsWith("_bucket") -> return "buckets"
            path.contains("minecart") -> return "minecarts"
            path in setOf("arrow", "spectral_arrow", "tipped_arrow") -> return "arrows"
            path in setOf("golden_apple", "enchanted_golden_apple") -> return "golden_apples"
            path in setOf("book", "writable_book", "written_book", "enchanted_book", "knowledge_book") -> return "books"
            path.startsWith("music_disc_") -> return "music_discs"
            path.endsWith("_spawn_egg") -> return "spawn_eggs"
            path.endsWith("_smithing_template") -> return "smithing_templates"
            path.endsWith("_pottery_sherd") -> return "pottery_sherds"
            path.endsWith("_banner_pattern") -> return "banner_patterns"
            path.endsWith("_dye") -> return "dyes"
            path.endsWith("_horse_armor") -> return "horse_armor"
            path in setOf(
                "skeleton_skull", "wither_skeleton_skull", "zombie_head", "player_head", "creeper_head", "piglin_head", "dragon_head",
            ) -> return "heads_and_skulls"
            path in setOf("suspicious_stew", "mushroom_stew", "rabbit_stew", "beetroot_soup") -> return "soups_and_stews"
        }
        val toolless = stripPrefix(path, TOOL_MATERIALS)
        if (toolless != null && toolless in setOf("sword", "pickaxe", "axe", "shovel", "hoe")) {
            return "tools:$toolless"
        }
        val armorless = stripPrefix(path, ARMOR_MATERIALS)
        if (armorless != null && armorless in setOf("helmet", "chestplate", "leggings", "boots")) {
            return "armor:$armorless"
        }
        val shape = constructionShape(path)
        if (shape != null) {
            return "construction:$shape"
        }
        when {
            isWoodMaterial(path) -> return "wood_material"
            path.endsWith("_leaves") -> return "leaves"
            path.endsWith("_sapling") || path == "mangrove_propagule" -> return "saplings"
        }
        val colorless = stripPrefix(path, COLORS)
        if (colorless != null && isColoredVariant(colorless)) {
            return "colored:$colorless"
        }
        val woodless = stripPrefix(path, WOOD_TYPES)
        if (woodless != null && isWoodConstruction(woodless)) {
            return "wood_construction:$woodless"
        }
        val copper = stripOnePrefix(path.removePrefix("waxed_"), "exposed_", "weathered_", "oxidized_")
        if (isCopperConstruction(copper)) {
            return "copper:$copper"
        }
        return when {
            path.startsWith("deepslate_") && path.endsWith("_ore") -> "ore:${path.removePrefix("deepslate_")}"
            path.endsWith("_ore") -> "ore:$path"
            path in STONE_VARIANTS -> "stone"
            path in setOf("ice", "packed_ice", "blue_ice", "frosted_ice") -> "ice"
            path in setOf("sand", "red_sand") -> "sand"
            path in setOf("dirt", "coarse_dirt", "rooted_dirt", "podzol", "mycelium", "grass_block") -> "dirt"
            path in setOf("seagrass", "tall_seagrass", "kelp", "kelp_plant") -> "aquatic_plants"
            path in setOf("torch", "wall_torch", "soul_torch", "soul_wall_torch") -> "torches"
            path in setOf("rail", "powered_rail", "detector_rail", "activator_rail") -> "rails"
            isFlower(path) -> "flowers"
            path.contains("coral") -> "corals"
            else -> null
        }
    }

    fun potionFamilyId(id: ResourceLocation): ResourceLocation =
        ResourceLocation.fromNamespaceAndPath(id.namespace, id.path.removePrefix("long_").removePrefix("strong_"))

    private fun isFlower(path: String): Boolean =
        path.endsWith("_tulip") || path in setOf(
            "dandelion", "poppy", "blue_orchid", "allium", "azure_bluet", "oxeye_daisy", "cornflower", "lily_of_the_valley",
            "wither_rose", "torchflower", "sunflower", "lilac", "rose_bush", "peony", "pink_petals",
        )

    private fun isWoodMaterial(path: String): Boolean =
        path == "bamboo_block" || path == "stripped_bamboo_block" || path.endsWith("_log") || path.endsWith("_wood") ||
            path.endsWith("_stem") || path.endsWith("_hyphae") || path.endsWith("_planks")

    private fun isColoredVariant(suffix: String): Boolean = suffix in setOf(
        "wool", "carpet", "bed", "candle", "banner", "wall_banner", "concrete", "concrete_powder", "terracotta",
        "glazed_terracotta", "stained_glass", "stained_glass_pane", "shulker_box",
    )

    private fun isWoodConstruction(suffix: String): Boolean = suffix in setOf(
        "slab", "stairs", "fence", "fence_gate", "door", "trapdoor", "button", "pressure_plate", "sign", "wall_sign",
        "hanging_sign", "wall_hanging_sign", "boat", "chest_boat",
    )

    private fun isCopperConstruction(path: String): Boolean = path in setOf(
        "copper_block", "cut_copper", "chiseled_copper", "copper_grate", "copper_bulb", "copper_door", "copper_trapdoor",
        "cut_copper_stairs", "cut_copper_slab",
    )

    private fun constructionShape(path: String): String? = arrayOf(
        "wall_hanging_sign", "hanging_sign", "wall_sign", "sign", "pressure_plate", "fence_gate", "trapdoor", "door",
        "stairs", "slab", "fence", "wall", "button",
    ).firstOrNull { path == it || path.endsWith("_$it") }

    private fun stripPrefix(value: String, prefixes: Array<String>): String? {
        for (prefix in prefixes) {
            val full = "${prefix}_"
            if (value.startsWith(full)) {
                return value.substring(full.length)
            }
        }
        return null
    }

    private fun stripOnePrefix(value: String, vararg prefixes: String): String {
        for (prefix in prefixes) {
            if (value.startsWith(prefix)) {
                return value.substring(prefix.length)
            }
        }
        return value
    }
}
