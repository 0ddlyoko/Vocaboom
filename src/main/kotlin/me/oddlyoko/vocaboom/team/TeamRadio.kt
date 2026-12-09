package me.oddlyoko.vocaboom.team

import com.mojang.brigadier.builder.LiteralArgumentBuilder
import it.unimi.dsi.fastutil.ints.IntList
import me.oddlyoko.vocaboom.team.base.TeamClaimManager
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback
import net.minecraft.commands.CommandSourceStack
import net.minecraft.commands.Commands
import net.minecraft.commands.arguments.EntityArgument
import net.minecraft.commands.arguments.coordinates.Vec3Argument
import net.minecraft.core.BlockPos
import net.minecraft.core.component.DataComponents
import net.minecraft.core.particles.DustParticleOptions
import net.minecraft.core.particles.ParticleTypes
import net.minecraft.network.chat.Component
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.util.Mth
import net.minecraft.world.entity.projectile.FireworkRocketEntity
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import net.minecraft.world.item.component.FireworkExplosion
import net.minecraft.world.item.component.Fireworks
import org.joml.Vector3f
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

object TeamRadio {
    private const val COOLDOWN_MS = 8000L
    private val COOLDOWNS = ConcurrentHashMap<UUID, Long>()
    private val RALLY_DUST = DustParticleOptions(Vector3f(1.0f, 0.025f, 0.045f), 1.65f)

    fun initialize() {
        TeamPingManager.initialize()
        CommandRegistrationCallback.EVENT.register { dispatcher, _, _ -> dispatcher.register(command()) }
    }

    private fun command(): LiteralArgumentBuilder<CommandSourceStack> =
        Commands.literal("ping")
            .then(rallyCommand())
            .then(temporaryCommand("danger", "DANGER"))
            .then(temporaryCommand("ennemi", "ENNEMI"))
            .then(temporaryCommand("ressource", "RESSOURCE"))

    private fun rallyCommand(): LiteralArgumentBuilder<CommandSourceStack> =
        Commands.literal("rally")
            .executes { rallyHere(it.source) }
            .then(Commands.literal("stop").executes { cancel(it.source) })
            .then(
                Commands.argument("cible", EntityArgument.player())
                    .executes { rallyOnPlayer(it.source, EntityArgument.getPlayer(it, "cible")) },
            )
            .then(
                Commands.argument("position", Vec3Argument.vec3()).executes {
                    rallyAt(
                        it.source,
                        it.source.playerOrException.serverLevel(),
                        BlockPos.containing(Vec3Argument.getVec3(it, "position")),
                    )
                },
            )

    private fun temporaryCommand(commandName: String, type: String): LiteralArgumentBuilder<CommandSourceStack> =
        Commands.literal(commandName)
            .executes { temporaryHere(it.source, type) }
            .then(
                Commands.argument("cible", EntityArgument.player())
                    .executes { temporaryOnPlayer(it.source, type, EntityArgument.getPlayer(it, "cible")) },
            )
            .then(
                Commands.argument("position", Vec3Argument.vec3()).executes {
                    temporaryAt(
                        it.source,
                        type,
                        it.source.playerOrException.serverLevel(),
                        BlockPos.containing(Vec3Argument.getVec3(it, "position")),
                    )
                },
            )

    private fun rallyHere(source: CommandSourceStack): Int {
        val player = source.playerOrException
        return rallyAt(source, player.serverLevel(), player.blockPosition())
    }

    private fun rallyOnPlayer(source: CommandSourceStack, target: ServerPlayer): Int {
        val sender = source.playerOrException
        val senderTeam = sender.team ?: return fail(sender, "Vous devez appartenir à une équipe.")
        val targetTeam = target.team
        return if (targetTeam != null && senderTeam.name == targetTeam.name) {
            rallyAt(source, target.serverLevel(), target.blockPosition())
        } else {
            fail(sender, "Le joueur ciblé doit appartenir à votre équipe.")
        }
    }

    private fun temporaryHere(source: CommandSourceStack, type: String): Int {
        val player = source.playerOrException
        return temporaryAt(source, type, player.serverLevel(), player.blockPosition())
    }

    private fun temporaryOnPlayer(source: CommandSourceStack, type: String, target: ServerPlayer): Int {
        val sender = source.playerOrException
        val senderTeam = sender.team ?: return fail(sender, "Vous devez appartenir à une équipe.")
        val targetTeam = target.team
        return if (targetTeam != null && senderTeam.name == targetTeam.name) {
            temporaryAt(source, type, target.serverLevel(), target.blockPosition())
        } else {
            fail(sender, "Le joueur ciblé doit appartenir à votre équipe.")
        }
    }

    private fun temporaryAt(source: CommandSourceStack, type: String, world: ServerLevel, pos: BlockPos): Int {
        val sender = source.playerOrException
        return if (TeamPingManager.pingAt(sender, type, world, pos)) 1 else 0
    }

    private fun rallyAt(source: CommandSourceStack, world: ServerLevel, requestedPos: BlockPos): Int {
        val sender = source.playerOrException
        val team = sender.team ?: return fail(sender, "Vous devez appartenir à une équipe.")
        val now = System.currentTimeMillis()
        val remaining = COOLDOWNS.getOrDefault(sender.uuid, 0L) - now
        if (remaining > 0L) {
            return fail(sender, "Patientez ${maxOf(1L, (remaining + 999L) / 1000L)} s avant un nouveau ralliement.")
        }
        COOLDOWNS[sender.uuid] = now + COOLDOWN_MS
        val effectPos = groundPosition(world, requestedPos)
        val senderName = sender.gameProfile.name
        TeamPingManager.setRally(team.name, senderName, world, effectPos)
        spawnRallyEffects(world, effectPos)
        TeamClaimManager.notifyTeam(
            sender.server,
            team.name,
            "§c[Ralliement] §f$senderName appelle l'équipe en §e${effectPos.x}, ${effectPos.y}, ${effectPos.z}§f. Suivez le nouveau repère au-dessus de la barre d'XP.",
        )
        return 1
    }

    private fun cancel(source: CommandSourceStack): Int {
        val sender = source.playerOrException
        val team = sender.team ?: return fail(sender, "Vous devez appartenir à une équipe.")
        if (!TeamPingManager.clearRally(team.name, sender.server)) {
            return fail(sender, "Aucun ralliement actif pour votre équipe.")
        }
        TeamClaimManager.notifyTeam(
            sender.server,
            team.name,
            "§7[Ralliement] §fPoint annulé par ${sender.gameProfile.name}.",
        )
        return 1
    }

    private fun fail(player: ServerPlayer, message: String): Int {
        player.displayClientMessage(Component.literal("§c[Ralliement] $message"), false)
        return 0
    }

    private fun groundPosition(world: ServerLevel, requested: BlockPos): BlockPos {
        val minY = world.minBuildHeight + 1
        val maxY = world.maxBuildHeight - 2
        val y = Mth.clamp(requested.y, minY, maxY)
        var pos = BlockPos(requested.x, y, requested.z)
        var i = 0
        while (i < 16 && pos.y > minY) {
            if (world.getBlockState(pos).isAir && !world.getBlockState(pos.below()).isAir) {
                return pos
            }
            if (!world.getBlockState(pos).isAir) {
                break
            }
            pos = pos.below()
            i++
        }
        i = 0
        while (i < 8 && pos.y < maxY && !world.getBlockState(pos).isAir) {
            pos = pos.above()
            i++
        }
        return pos
    }

    private fun spawnRallyEffects(world: ServerLevel, pos: BlockPos) {
        val x = pos.x + 0.5
        val y = pos.y + 0.12
        val z = pos.z + 0.5
        world.sendParticles(RALLY_DUST, x, y, z, 110, 2.0, 0.08, 2.0, 0.01)
        world.sendParticles(ParticleTypes.ELECTRIC_SPARK, x, y + 0.1, z, 45, 1.7, 0.12, 1.7, 0.03)
        world.sendParticles(ParticleTypes.END_ROD, x, y + 0.55, z, 24, 0.75, 0.55, 0.75, 0.025)
        val rocket = ItemStack(Items.FIREWORK_ROCKET)
        val largeRed = FireworkExplosion(
            FireworkExplosion.Shape.LARGE_BALL,
            IntList.of(14876699, 16720952, 9175059),
            IntList.of(16741248, 16777215),
            true,
            true,
        )
        val redStar = FireworkExplosion(
            FireworkExplosion.Shape.STAR,
            IntList.of(16715818, 11534360),
            IntList.of(16751268),
            true,
            true,
        )
        rocket.set(DataComponents.FIREWORKS, Fireworks(1, listOf(largeRed, redStar)))
        world.addFreshEntity(FireworkRocketEntity(world, x - 0.38, y + 0.1, z, rocket.copy()))
        world.addFreshEntity(FireworkRocketEntity(world, x + 0.38, y + 0.1, z, rocket.copy()))
    }
}
