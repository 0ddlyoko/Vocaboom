package me.oddlyoko.vocaboom.team.base

import net.minecraft.core.BlockPos
import net.minecraft.core.particles.ColorParticleOption
import net.minecraft.core.particles.DustParticleOptions
import net.minecraft.core.particles.ParticleTypes
import net.minecraft.server.MinecraftServer
import net.minecraft.server.level.ServerLevel
import net.minecraft.sounds.SoundEvents
import net.minecraft.sounds.SoundSource
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

internal object BaseUpgradeEffects {
    private const val DURATION_TICKS = 58
    private const val WHITE = 0xFFFFFFFF.toInt()
    private val CYAN_DUST = DustParticleOptions(0x1FE0FF, 1.15f)
    private val PURPLE_DUST = DustParticleOptions(0x9438FF, 1.25f)
    private val ACTIVE = ArrayList<Animation>()

    fun start(world: ServerLevel, pos: BlockPos, radius: Int) {
        ACTIVE.removeIf { it.dimension == world.dimension().identifier().toString() && it.pos == pos }
        ACTIVE.add(Animation(world.dimension().identifier().toString(), pos.immutable(), radius))
        world.playSound(null, pos, SoundEvents.RESPAWN_ANCHOR_CHARGE, SoundSource.BLOCKS, 1.35f, if (radius >= 3) 0.78f else 0.92f)
        world.playSound(null, pos, SoundEvents.BEACON_ACTIVATE, SoundSource.BLOCKS, 1.1f, if (radius >= 3) 0.82f else 0.95f)
    }

    fun tick(server: MinecraftServer) {
        val iterator = ACTIVE.iterator()
        while (iterator.hasNext()) {
            val animation = iterator.next()
            val world = findWorld(server, animation.dimension)
            if (world != null && world.isLoaded(animation.pos)) {
                renderTick(world, animation)
                animation.age++
                if (animation.age > DURATION_TICKS) {
                    iterator.remove()
                }
            } else {
                iterator.remove()
            }
        }
    }

    fun clear() {
        ACTIVE.clear()
    }

    private fun renderTick(world: ServerLevel, animation: Animation) {
        val age = animation.age
        val centerX = animation.pos.x + 0.5
        val centerY = animation.pos.y + 0.65
        val centerZ = animation.pos.z + 0.5
        val spiralRadius = 0.7 + age * 0.018
        val spiralY = centerY + age * 0.055
        for (arm in 0 until 2) {
            val angle = age * 0.43 + arm * PI
            val x = centerX + cos(angle) * spiralRadius
            val z = centerZ + sin(angle) * spiralRadius
            world.sendParticles(if (arm == 0) CYAN_DUST else PURPLE_DUST, x, spiralY, z, 1, 0.015, 0.025, 0.015, 0.0)
            if (age % 2 == 0) {
                world.sendParticles(ParticleTypes.END_ROD, x, spiralY, z, 1, 0.015, 0.04, 0.015, 0.002)
            }
        }
        if (age in 8..46 && age % 4 == 0) {
            val ringRadius = 0.8 + age * 0.055
            val points = if (animation.radius >= 3) 24 else 18
            for (point in 0 until points) {
                val angle = PI * 2 * point / points
                world.sendParticles(
                    if (point % 2 == 0) CYAN_DUST else PURPLE_DUST,
                    centerX + cos(angle) * ringRadius,
                    centerY + 0.18 + age * 0.018,
                    centerZ + sin(angle) * ringRadius,
                    1,
                    0.01,
                    0.01,
                    0.01,
                    0.0,
                )
            }
        }
        when (age) {
            16 -> {
                world.playSound(null, animation.pos, SoundEvents.BEACON_POWER_SELECT, SoundSource.BLOCKS, 1.25f, 1.08f)
                world.sendParticles(ParticleTypes.ELECTRIC_SPARK, centerX, centerY + 1.2, centerZ, 28, 0.85, 1.0, 0.85, 0.08)
            }
            35 -> {
                world.playSound(
                    null,
                    animation.pos,
                    SoundEvents.AMETHYST_BLOCK_RESONATE,
                    SoundSource.BLOCKS,
                    1.4f,
                    if (animation.radius >= 3) 0.82f else 1.0f,
                )
                world.sendParticles(ParticleTypes.ENCHANT, centerX, centerY + 1.8, centerZ, 48, 1.4, 1.4, 1.4, 0.12)
            }
            52 -> {
                world.playSound(
                    null,
                    animation.pos,
                    SoundEvents.PLAYER_LEVELUP,
                    SoundSource.BLOCKS,
                    1.2f,
                    if (animation.radius >= 3) 0.72f else 0.9f,
                )
                world.playSound(null, animation.pos, SoundEvents.UI_TOAST_CHALLENGE_COMPLETE, SoundSource.BLOCKS, 0.9f, 1.0f)
                world.sendParticles(ColorParticleOption.create(ParticleTypes.FLASH, WHITE), centerX, centerY + 1.9, centerZ, 2, 0.25, 0.35, 0.25, 0.0)
                world.sendParticles(
                    ParticleTypes.TOTEM_OF_UNDYING,
                    centerX,
                    centerY + 1.5,
                    centerZ,
                    if (animation.radius >= 3) 110 else 72,
                    1.4,
                    1.8,
                    1.4,
                    0.18,
                )
                world.sendParticles(ParticleTypes.GLOW, centerX, centerY + 1.7, centerZ, 36, 1.2, 1.5, 1.2, 0.08)
            }
        }
    }

    private fun findWorld(server: MinecraftServer, dimension: String): ServerLevel? =
        server.allLevels.firstOrNull { it.dimension().identifier().toString() == dimension }

    private class Animation(val dimension: String, val pos: BlockPos, val radius: Int) {
        var age = 0
    }
}
