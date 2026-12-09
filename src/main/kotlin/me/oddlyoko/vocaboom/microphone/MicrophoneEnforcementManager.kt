package me.oddlyoko.vocaboom.microphone

import me.oddlyoko.vocaboom.network.MicrophoneStatusPayload
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking
import net.minecraft.core.BlockPos
import net.minecraft.core.particles.ParticleTypes
import net.minecraft.network.chat.Component
import net.minecraft.server.MinecraftServer
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.sounds.SoundEvents
import net.minecraft.sounds.SoundSource
import net.minecraft.world.effect.MobEffectInstance
import net.minecraft.world.effect.MobEffects
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.Blocks
import java.util.UUID

object MicrophoneEnforcementManager {
    private const val WARNING_DELAY = 400L
    private const val FIRST_TRAP_DELAY = 900L
    private const val TRAP_INTERVAL = 600L
    private const val STATUS_TIMEOUT = 300L
    private const val COBWEB_DURATION = 120L
    private val PLAYERS = HashMap<UUID, PlayerState>()
    private val COBWEBS = ArrayList<TemporaryCobweb>()
    private var serverTicks = 0L

    fun playerJoined(player: ServerPlayer) {
        if (ServerPlayNetworking.canSend(player, MicrophoneStatusPayload.ID)) {
            PLAYERS[player.uuid] = PlayerState(serverTicks)
            ServerPlayNetworking.send(player, MicrophoneStatusPayload(false, false))
        }
    }

    /** Removes every trap cobweb before the worlds are saved: queued disconnect tasks no longer run once the server stops. */
    fun serverStopping(server: MinecraftServer) {
        COBWEBS.forEach { removeCobweb(server, it) }
        COBWEBS.clear()
        PLAYERS.clear()
    }

    fun playerLeft(player: ServerPlayer) {
        PLAYERS.remove(player.uuid)
        removeCobwebs(player.level().server, player.uuid)
    }

    fun updateStatus(player: ServerPlayer, payload: MicrophoneStatusPayload) {
        val state = PLAYERS.getOrPut(player.uuid) { PlayerState(serverTicks) }
        val wasRestricted = !state.active && !state.exempt
        val newExempt = payload.noMicrophone
        val newActive = payload.active && !newExempt
        state.lastStatusTick = serverTicks
        if (!newActive && !newExempt) {
            if (state.active || state.exempt) {
                resetInactiveTimer(state)
            }
            state.active = false
            state.exempt = false
        } else {
            if (wasRestricted && (state.warningSent || state.trapCount > 0)) {
                val message = if (newExempt) {
                    "§a[Vocaboom] Mode sans microphone accepté : tous les pièges sont désarmés."
                } else {
                    "§a[Vocaboom] Micro détecté : tous les pièges sont désarmés."
                }
                player.sendSystemMessage(Component.literal(message))
            }
            state.active = newActive
            state.exempt = newExempt
            state.warningSent = false
            state.trapCount = 0
            state.inactiveSince = serverTicks
            state.nextTrapTick = serverTicks + FIRST_TRAP_DELAY
            removeCobwebs(player.level().server, player.uuid)
        }
    }

    fun tick(server: MinecraftServer, enforcementEnabled: Boolean) {
        serverTicks++
        tickCobwebs(server)
        if (serverTicks % 20L != 0L) {
            return
        }
        if (enforcementEnabled) {
            for (player in server.playerList.players) {
                val state = PLAYERS[player.uuid] ?: continue
                if (state.active && serverTicks - state.lastStatusTick > STATUS_TIMEOUT) {
                    resetInactiveTimer(state)
                    state.active = false
                }
                if (!state.active && !state.exempt) {
                    val inactiveFor = serverTicks - state.inactiveSince
                    if (!state.warningSent && inactiveFor >= WARNING_DELAY) {
                        state.warningSent = true
                        player.sendSystemMessage(Component.literal(
                                "§6[Vocaboom] Active ton microphone avec §fV§6. Les pièges vocaux commencent dans 25 secondes. " +
                                    "Une option d'accessibilité existe dans §fÉchap > VOCABOOM > Audio§6.",
                            ))
                    }
                    if (serverTicks >= state.nextTrapTick) {
                        triggerTrap(player, state.trapCount++)
                        state.nextTrapTick = serverTicks + TRAP_INTERVAL
                    }
                }
            }
        } else {
            for (trap in COBWEBS.toList()) {
                removeCobweb(server, trap)
            }
            COBWEBS.clear()
            PLAYERS.values.forEach(::resetInactiveTimer)
        }
    }

    private fun resetInactiveTimer(state: PlayerState) {
        state.inactiveSince = serverTicks
        state.nextTrapTick = serverTicks + FIRST_TRAP_DELAY
        state.warningSent = false
        state.trapCount = 0
    }

    private fun triggerTrap(player: ServerPlayer, trapIndex: Int) {
        val world = player.level()
        when (trapIndex.mod(3)) {
            0 -> {
                val position = player.blockPosition()
                if (world.getBlockState(position).isAir) {
                    world.setBlock(position, Blocks.COBWEB.defaultBlockState(), Block.UPDATE_CLIENTS or Block.UPDATE_KNOWN_SHAPE)
                    COBWEBS.add(TemporaryCobweb(player.uuid, world, position.immutable(), serverTicks + COBWEB_DURATION))
                }
                player.addEffect(MobEffectInstance(MobEffects.SLOWNESS, 140, 2))
                announceTrap(player, "Le filet vocal t'a attrapé — active le micro avec V.")
            }
            1 -> {
                player.addEffect(MobEffectInstance(MobEffects.DARKNESS, 140, 0))
                player.addEffect(MobEffectInstance(MobEffects.SLOWNESS, 140, 1))
                announceTrap(player, "Le piège d'obscurité s'active — le micro le désarme.")
            }
            else -> {
                player.addEffect(MobEffectInstance(MobEffects.MINING_FATIGUE, 240, 2))
                player.addEffect(MobEffectInstance(MobEffects.WEAKNESS, 240, 1))
                announceTrap(player, "Le brouilleur vocal ralentit tes actions — active le micro.")
            }
        }
        world.sendParticles(ParticleTypes.PORTAL, player.x, player.getY(0.5), player.z, 42, 0.55, 0.8, 0.55, 0.08)
        world.playSound(null, player.blockPosition(), SoundEvents.CHAIN_PLACE, SoundSource.PLAYERS, 0.9f, 0.65f)
    }

    private fun announceTrap(player: ServerPlayer, message: String) {
        player.sendSystemMessage(Component.literal("§c[Piège vocal] §f$message §7Sans matériel : Échap > VOCABOOM > Audio."))
    }

    private fun tickCobwebs(server: MinecraftServer) {
        val iterator = COBWEBS.iterator()
        while (iterator.hasNext()) {
            val trap = iterator.next()
            if (serverTicks >= trap.expiresAt) {
                removeCobweb(server, trap)
                iterator.remove()
            }
        }
    }

    private fun removeCobwebs(server: MinecraftServer, owner: UUID) {
        val iterator = COBWEBS.iterator()
        while (iterator.hasNext()) {
            val trap = iterator.next()
            if (trap.owner == owner) {
                removeCobweb(server, trap)
                iterator.remove()
            }
        }
    }

    private fun removeCobweb(server: MinecraftServer, trap: TemporaryCobweb) {
        if (trap.world.server === server && trap.world.getBlockState(trap.position).`is`(Blocks.COBWEB)) {
            trap.world.setBlock(trap.position, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS or Block.UPDATE_KNOWN_SHAPE)
        }
    }

    private class PlayerState(now: Long) {
        var active = false
        var exempt = false
        var warningSent = false
        var trapCount = 0
        var inactiveSince = now
        var nextTrapTick = now + FIRST_TRAP_DELAY
        var lastStatusTick = now
    }

    private data class TemporaryCobweb(val owner: UUID, val world: ServerLevel, val position: BlockPos, val expiresAt: Long)
}
