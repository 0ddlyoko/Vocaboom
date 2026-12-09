package me.oddlyoko.vocaboom.content

import me.oddlyoko.vocaboom.Vocaboom
import net.minecraft.core.Registry
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.resources.ResourceLocation
import net.minecraft.world.item.Item
import net.minecraft.world.item.Rarity
import net.minecraft.world.level.block.SoundType
import net.minecraft.world.level.block.state.BlockBehaviour

object ModContent {
    val CLAIM_STANDARD_ID: ResourceLocation = ResourceLocation.fromNamespaceAndPath(Vocaboom.MOD_ID, "claim_standard")
    val UNCLAIM_FINDER_ID: ResourceLocation = ResourceLocation.fromNamespaceAndPath(Vocaboom.MOD_ID, "unclaim_finder")
    val CLAIM_STANDARD_BLOCK: ClaimStandardBlock = Registry.register(
        BuiltInRegistries.BLOCK,
        CLAIM_STANDARD_ID,
        ClaimStandardBlock(
            BlockBehaviour.Properties.of()
                .strength(7.0f, 1200.0f)
                .sound(SoundType.NETHERITE_BLOCK)
                .requiresCorrectToolForDrops()
                .noOcclusion()
                .lightLevel { state -> 4 + state.getValue(ClaimStandardBlock.TIER) * 2 },
        ),
    )
    val CLAIM_STANDARD_ITEM: ClaimStandardItem = Registry.register(
        BuiltInRegistries.ITEM,
        CLAIM_STANDARD_ID,
        ClaimStandardItem(CLAIM_STANDARD_BLOCK, Item.Properties().stacksTo(1).rarity(Rarity.EPIC).fireResistant()),
    )
    val UNCLAIM_FINDER_ITEM: UnclaimFinderItem = Registry.register(
        BuiltInRegistries.ITEM,
        UNCLAIM_FINDER_ID,
        UnclaimFinderItem(Item.Properties().stacksTo(1).rarity(Rarity.EPIC).fireResistant()),
    )

    fun initialize() {
    }
}
