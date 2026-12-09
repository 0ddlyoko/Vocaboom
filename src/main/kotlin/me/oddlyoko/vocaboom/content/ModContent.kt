package me.oddlyoko.vocaboom.content

import me.oddlyoko.vocaboom.Vocaboom
import net.minecraft.ChatFormatting
import net.minecraft.core.Registry
import net.minecraft.core.component.DataComponents
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.core.registries.Registries
import net.minecraft.network.chat.Component
import net.minecraft.resources.ResourceKey
import net.minecraft.resources.Identifier
import net.minecraft.world.item.BlockItem
import net.minecraft.world.item.Item
import net.minecraft.world.item.Rarity
import net.minecraft.world.item.component.ItemLore
import net.minecraft.world.level.block.SoundType
import net.minecraft.world.level.block.state.BlockBehaviour

object ModContent {
    val CLAIM_STANDARD_ID: Identifier = Identifier.fromNamespaceAndPath(Vocaboom.MOD_ID, "claim_standard")
    val UNCLAIM_FINDER_ID: Identifier = Identifier.fromNamespaceAndPath(Vocaboom.MOD_ID, "unclaim_finder")
    val CLAIM_STANDARD_BLOCK: ClaimStandardBlock = Registry.register(
        BuiltInRegistries.BLOCK,
        CLAIM_STANDARD_ID,
        ClaimStandardBlock(
            BlockBehaviour.Properties.of()
                .setId(ResourceKey.create(Registries.BLOCK, CLAIM_STANDARD_ID))
                .strength(7.0f, 1200.0f)
                .sound(SoundType.NETHERITE_BLOCK)
                .requiresCorrectToolForDrops()
                .noOcclusion()
                .lightLevel { state -> 4 + state.getValue(ClaimStandardBlock.TIER) * 2 },
        ),
    )
    val CLAIM_STANDARD_ITEM: BlockItem = Registry.register(
        BuiltInRegistries.ITEM,
        CLAIM_STANDARD_ID,
        BlockItem(
            CLAIM_STANDARD_BLOCK,
            Item.Properties().setId(ResourceKey.create(Registries.ITEM, CLAIM_STANDARD_ID)).useBlockDescriptionPrefix()
                .stacksTo(1).rarity(Rarity.EPIC).fireResistant()
                .component(
                    DataComponents.LORE,
                    lore(
                        "tooltip.vocaboom.claim_standard.1" to ChatFormatting.AQUA,
                        "tooltip.vocaboom.claim_standard.2" to ChatFormatting.DARK_PURPLE,
                        "tooltip.vocaboom.claim_standard.3" to ChatFormatting.GRAY,
                    ),
                ),
        ),
    )
    val UNCLAIM_FINDER_ITEM: Item = Registry.register(
        BuiltInRegistries.ITEM,
        UNCLAIM_FINDER_ID,
        Item(
            Item.Properties().setId(ResourceKey.create(Registries.ITEM, UNCLAIM_FINDER_ID))
                .stacksTo(1).rarity(Rarity.EPIC).fireResistant()
                .component(DataComponents.ENCHANTMENT_GLINT_OVERRIDE, true)
                .component(
                    DataComponents.LORE,
                    lore(
                        "tooltip.vocaboom.unclaim_finder.1" to ChatFormatting.AQUA,
                        "tooltip.vocaboom.unclaim_finder.2" to ChatFormatting.LIGHT_PURPLE,
                        "tooltip.vocaboom.unclaim_finder.3" to ChatFormatting.GRAY,
                        "tooltip.vocaboom.unclaim_finder.4" to ChatFormatting.DARK_GRAY,
                    ),
                ),
        ),
    )

    /** Tooltip lines as item lore, coloured and not italic (lore defaults to italic purple). */
    private fun lore(vararg lines: Pair<String, ChatFormatting>): ItemLore =
        ItemLore(lines.map { (key, color) -> Component.translatable(key).withStyle(color).withStyle { it.withItalic(false) } })

    fun initialize() {
    }
}
