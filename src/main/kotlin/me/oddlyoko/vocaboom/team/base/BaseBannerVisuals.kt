package me.oddlyoko.vocaboom.team.base

import me.oddlyoko.vocaboom.Vocaboom
import net.minecraft.core.BlockPos
import net.minecraft.core.Registry
import net.minecraft.core.component.DataComponents
import net.minecraft.core.registries.Registries
import net.minecraft.resources.ResourceKey
import net.minecraft.resources.ResourceLocation
import net.minecraft.server.MinecraftServer
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.item.DyeColor
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import net.minecraft.world.level.block.entity.BannerBlockEntity
import net.minecraft.world.level.block.entity.BannerPattern
import net.minecraft.world.level.block.entity.BannerPatternLayers

internal object BaseBannerVisuals {
    private val CORE = id("claim_core")
    private val GUARD = id("claim_guard")
    private val CROWN = id("claim_crown")

    fun apply(banner: ItemStack, server: MinecraftServer, radius: Int) {
        val patterns = server.registryAccess().registryOrThrow(Registries.BANNER_PATTERN)
        val layers = ArrayList<BannerPatternLayers.Layer>()
        layers.add(layer(patterns, CORE, DyeColor.CYAN))
        if (radius >= 2) {
            layers.add(layer(patterns, GUARD, DyeColor.PURPLE))
        }
        if (radius >= 3) {
            layers.add(layer(patterns, CROWN, DyeColor.LIGHT_BLUE))
        }
        banner.set(DataComponents.BANNER_PATTERNS, BannerPatternLayers(layers.toList()))
    }

    fun applyToPlacedBanner(world: ServerLevel, pos: BlockPos, radius: Int) {
        val bannerEntity = world.getBlockEntity(pos) as? BannerBlockEntity ?: return
        val appearance = ItemStack(Items.BLACK_BANNER)
        apply(appearance, world.server, radius)
        bannerEntity.fromItem(appearance, DyeColor.BLACK)
        bannerEntity.setChanged()
        val state = world.getBlockState(pos)
        world.sendBlockUpdated(pos, state, state, 3)
    }

    private fun layer(patterns: Registry<BannerPattern>, id: ResourceLocation, color: DyeColor): BannerPatternLayers.Layer {
        val key = ResourceKey.create(Registries.BANNER_PATTERN, id)
        val entry = patterns.getHolderOrThrow(key)
        return BannerPatternLayers.Layer(entry, color)
    }

    private fun id(path: String): ResourceLocation = ResourceLocation.fromNamespaceAndPath(Vocaboom.MOD_ID, path)
}
