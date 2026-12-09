package me.oddlyoko.vocaboom.content

import net.minecraft.ChatFormatting
import net.minecraft.network.chat.Component
import net.minecraft.world.item.Item
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.TooltipFlag

class UnclaimFinderItem(settings: Item.Properties) : Item(settings) {
    override fun appendHoverText(
        stack: ItemStack,
        context: Item.TooltipContext,
        tooltip: MutableList<Component>,
        type: TooltipFlag,
    ) {
        tooltip.add(Component.translatable("tooltip.vocaboom.unclaim_finder.1").withStyle(ChatFormatting.AQUA))
        tooltip.add(Component.translatable("tooltip.vocaboom.unclaim_finder.2").withStyle(ChatFormatting.LIGHT_PURPLE))
        tooltip.add(Component.translatable("tooltip.vocaboom.unclaim_finder.3").withStyle(ChatFormatting.GRAY))
        tooltip.add(Component.translatable("tooltip.vocaboom.unclaim_finder.4").withStyle(ChatFormatting.DARK_GRAY))
    }

    override fun isFoil(stack: ItemStack): Boolean = true
}
