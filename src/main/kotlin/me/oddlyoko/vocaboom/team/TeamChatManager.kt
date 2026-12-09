package me.oddlyoko.vocaboom.team

import com.mojang.brigadier.arguments.StringArgumentType
import me.oddlyoko.vocaboom.network.TeamChatPayload
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback
import net.fabricmc.fabric.api.message.v1.ServerMessageEvents
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking
import net.minecraft.ChatFormatting
import net.minecraft.commands.CommandSourceStack
import net.minecraft.commands.Commands
import net.minecraft.network.chat.Component
import net.minecraft.server.level.ServerPlayer
import java.util.UUID

object TeamChatManager {
    private val PRIVATE_MODE = HashSet<UUID>()

    fun initialize() {
        CommandRegistrationCallback.EVENT.register { dispatcher, _, _ ->
            dispatcher.register(
                Commands.literal("teamchat")
                    .executes { toggle(it.source) }
                    .then(Commands.literal("on").executes { setMode(it.source, true) })
                    .then(Commands.literal("off").executes { setMode(it.source, false) })
                    .then(
                        Commands.argument("message", StringArgumentType.greedyString())
                            .executes { sendCommandMessage(it.source, StringArgumentType.getString(it, "message")) },
                    ),
            )
            dispatcher.register(
                Commands.literal("tc")
                    .executes { toggle(it.source) }
                    .then(
                        Commands.argument("message", StringArgumentType.greedyString())
                            .executes { sendCommandMessage(it.source, StringArgumentType.getString(it, "message")) },
                    ),
            )
        }
        ServerMessageEvents.ALLOW_CHAT_MESSAGE.register { message, sender, _ ->
            if (sender.uuid !in PRIVATE_MODE) {
                true
            } else {
                sendToTeam(sender, message.decoratedContent().string)
                false
            }
        }
        ServerPlayConnectionEvents.DISCONNECT.register { handler, _ -> PRIVATE_MODE.remove(handler.player.uuid) }
    }

    private fun toggle(source: CommandSourceStack): Int {
        val player = source.playerOrException
        return setMode(player, player.uuid !in PRIVATE_MODE)
    }

    private fun setMode(source: CommandSourceStack, enabled: Boolean): Int = setMode(source.playerOrException, enabled)

    private fun setMode(player: ServerPlayer, enabled: Boolean): Int {
        if (enabled && player.team == null) {
            PRIVATE_MODE.remove(player.uuid)
            player.displayClientMessage(Component.literal("§c[Équipe] Vous devez appartenir à une équipe."), false)
            return 0
        }
        if (enabled) {
            PRIVATE_MODE.add(player.uuid)
        } else {
            PRIVATE_MODE.remove(player.uuid)
        }
        player.displayClientMessage(
            Component.literal(
                if (enabled) {
                    "§b[Équipe] §fChat privé activé : vos messages normaux restent dans l'équipe. §7/tc pour quitter"
                } else {
                    "§7[Équipe] Chat privé désactivé : vos messages redeviennent publics."
                },
            ),
            false,
        )
        return 1
    }

    private fun sendCommandMessage(source: CommandSourceStack, message: String): Int =
        if (sendToTeam(source.playerOrException, message)) 1 else 0

    fun sendToTeam(sender: ServerPlayer, message: String?): Boolean {
        val team = sender.team
        if (team == null) {
            PRIVATE_MODE.remove(sender.uuid)
            sender.displayClientMessage(Component.literal("§c[Équipe] Vous n'appartenez à aucune équipe."), false)
            return false
        }
        val clean = message?.trim { it <= ' ' } ?: ""
        if (clean.isEmpty()) {
            return false
        }
        val formatted = Component.literal("[ÉQUIPE] ").withStyle(ChatFormatting.AQUA, ChatFormatting.BOLD)
            .append(Component.literal("<${sender.gameProfile.name}> ").withStyle(ChatFormatting.WHITE))
            .append(Component.literal(clean).withStyle(ChatFormatting.GRAY))
        for (member in team.players) {
            val target = sender.server.playerList.getPlayerByName(member) ?: continue
            target.displayClientMessage(formatted, false)
            if (ServerPlayNetworking.canSend(target, TeamChatPayload.ID)) {
                ServerPlayNetworking.send(target, TeamChatPayload(sender.gameProfile.name, clean))
            }
        }
        return true
    }
}
