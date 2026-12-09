package me.oddlyoko.vocaboom.content

import net.minecraft.ChatFormatting
import net.minecraft.network.chat.Component
import net.minecraft.world.item.BlockItem
import net.minecraft.world.item.Item
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.TooltipFlag
import net.minecraft.world.level.block.Block

class ClaimStandardItem(block: Block, settings: Item.Properties) : BlockItem(block, settings) {
    override fun appendHoverText(
        stack: ItemStack,
        context: Item.TooltipContext,
        tooltip: MutableList<Component>,
        type: TooltipFlag,
    ) {
        tooltip.add(Component.translatable("tooltip.vocaboom.claim_standard.1").withStyle(ChatFormatting.AQUA))
        tooltip.add(Component.translatable("tooltip.vocaboom.claim_standard.2").withStyle(ChatFormatting.DARK_PURPLE))
        tooltip.add(Component.translatable("tooltip.vocaboom.claim_standard.3").withStyle(ChatFormatting.GRAY))
    }
}
