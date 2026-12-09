package me.oddlyoko.vocaboom

import me.oddlyoko.vocaboom.config.VocaboomConfig
import me.oddlyoko.vocaboom.content.ModContent
import me.oddlyoko.vocaboom.destruction.LoadedChunkPurgeManager
import me.oddlyoko.vocaboom.destruction.SpokenTargets
import me.oddlyoko.vocaboom.dictionary.ServerDictionary
import me.oddlyoko.vocaboom.dictionary.ServerFamilies
import me.oddlyoko.vocaboom.microphone.MicrophoneEnforcementManager
import me.oddlyoko.vocaboom.network.AdminStatePayload
import me.oddlyoko.vocaboom.network.DictionarySyncPayload
import me.oddlyoko.vocaboom.network.DictionaryUpdatePayload
import me.oddlyoko.vocaboom.network.FamiliesSyncPayload
import me.oddlyoko.vocaboom.network.FamiliesUpdatePayload
import me.oddlyoko.vocaboom.network.ManagerSettingsPayload
import me.oddlyoko.vocaboom.network.ManagerSettingsPayload.Companion.MICROPHONE_ENFORCEMENT
import me.oddlyoko.vocaboom.network.MicrophoneStatusPayload
import me.oddlyoko.vocaboom.network.SpokenItemPayload
import me.oddlyoko.vocaboom.network.TeamActionPayload
import me.oddlyoko.vocaboom.network.TeamChatPayload
import me.oddlyoko.vocaboom.network.TeamPingPayload
import me.oddlyoko.vocaboom.network.TeamStatePayload
import me.oddlyoko.vocaboom.team.TeamChatManager
import me.oddlyoko.vocaboom.team.TeamManager
import me.oddlyoko.vocaboom.team.TeamPingManager
import me.oddlyoko.vocaboom.team.TeamRadio
import me.oddlyoko.vocaboom.team.base.BaseScanner
import me.oddlyoko.vocaboom.team.base.TeamClaimManager
import me.oddlyoko.vocaboom.voicechat.VocaboomVoiceChatPlugin
import net.fabricmc.api.ModInitializer
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking
import net.minecraft.network.chat.Component
import net.minecraft.server.MinecraftServer
import net.minecraft.server.level.ServerPlayer
import net.minecraft.server.permissions.Permissions
import org.slf4j.Logger
import org.slf4j.LoggerFactory
import java.util.UUID

object Vocaboom : ModInitializer {
    const val MOD_ID = "vocaboom"
    val LOGGER: Logger = LoggerFactory.getLogger(MOD_ID)
    private var teamSyncTicks = 0

    /** Manager rights last sent to each player, to resend them when the player is opped or deopped. */
    private val SENT_ADMIN_STATE = HashMap<UUID, Boolean>()

    override fun onInitialize() {
        ModContent.initialize()
        VocaboomConfig.load()
        ServerDictionary.load()
        ServerFamilies.load()
        TeamClaimManager.initialize()
        TeamChatManager.initialize()
        BaseScanner.initialize()
        TeamRadio.initialize()
        PayloadTypeRegistry.serverboundPlay().register(SpokenItemPayload.ID, SpokenItemPayload.CODEC)
        PayloadTypeRegistry.serverboundPlay().register(ManagerSettingsPayload.ID, ManagerSettingsPayload.CODEC)
        PayloadTypeRegistry.clientboundPlay().register(ManagerSettingsPayload.ID, ManagerSettingsPayload.CODEC)
        PayloadTypeRegistry.serverboundPlay().register(MicrophoneStatusPayload.ID, MicrophoneStatusPayload.CODEC)
        PayloadTypeRegistry.clientboundPlay().register(MicrophoneStatusPayload.ID, MicrophoneStatusPayload.CODEC)
        PayloadTypeRegistry.clientboundPlay().register(AdminStatePayload.ID, AdminStatePayload.CODEC)
        PayloadTypeRegistry.clientboundPlay().register(DictionarySyncPayload.ID, DictionarySyncPayload.CODEC)
        PayloadTypeRegistry.serverboundPlay().register(DictionaryUpdatePayload.ID, DictionaryUpdatePayload.CODEC)
        PayloadTypeRegistry.clientboundPlay().register(FamiliesSyncPayload.ID, FamiliesSyncPayload.CODEC)
        PayloadTypeRegistry.serverboundPlay().register(FamiliesUpdatePayload.ID, FamiliesUpdatePayload.CODEC)
        PayloadTypeRegistry.clientboundPlay().register(TeamStatePayload.ID, TeamStatePayload.CODEC)
        PayloadTypeRegistry.serverboundPlay().register(TeamActionPayload.ID, TeamActionPayload.CODEC)
        PayloadTypeRegistry.serverboundPlay().register(TeamChatPayload.ID, TeamChatPayload.CODEC)
        PayloadTypeRegistry.clientboundPlay().register(TeamChatPayload.ID, TeamChatPayload.CODEC)
        PayloadTypeRegistry.clientboundPlay().register(TeamPingPayload.ID, TeamPingPayload.CODEC)
        ServerPlayNetworking.registerGlobalReceiver(SpokenItemPayload.ID) { payload, context ->
            context.server().execute { SpokenTargets.handle(context.player(), payload) }
        }
        ServerPlayNetworking.registerGlobalReceiver(ManagerSettingsPayload.ID) { payload, context ->
            context.server().execute { updateManagerSettings(context.player(), payload) }
        }
        ServerPlayNetworking.registerGlobalReceiver(MicrophoneStatusPayload.ID) { payload, context ->
            context.server().execute { MicrophoneEnforcementManager.updateStatus(context.player(), payload) }
        }
        ServerPlayNetworking.registerGlobalReceiver(DictionaryUpdatePayload.ID) { payload, context ->
            context.server().execute { updateDictionary(context.player(), payload) }
        }
        ServerPlayNetworking.registerGlobalReceiver(FamiliesUpdatePayload.ID) { payload, context ->
            context.server().execute { updateFamilies(context.player(), payload) }
        }
        ServerPlayNetworking.registerGlobalReceiver(TeamActionPayload.ID) { payload, context ->
            context.server().execute { updateTeams(context.player(), payload) }
        }
        ServerPlayNetworking.registerGlobalReceiver(TeamChatPayload.ID) { payload, context ->
            context.server().execute { TeamChatManager.sendToTeam(context.player(), payload.message) }
        }
        ServerPlayConnectionEvents.JOIN.register { handler, _, server ->
            server.execute {
                sendSettings(handler.player)
                sendManagementState(handler.player)
                broadcastTeams(server)
                TeamPingManager.syncRallies(server)
                MicrophoneEnforcementManager.playerJoined(handler.player)
            }
        }
        ServerPlayConnectionEvents.DISCONNECT.register { handler, server ->
            server.execute {
                MicrophoneEnforcementManager.playerLeft(handler.player)
                SENT_ADMIN_STATE.remove(handler.player.uuid)
                server.execute { broadcastTeams(server) }
            }
        }
        ServerLifecycleEvents.SERVER_STOPPING.register { server ->
            MicrophoneEnforcementManager.serverStopping(server)
            LoadedChunkPurgeManager.serverStopping(server)
            SENT_ADMIN_STATE.clear()
        }
        ServerTickEvents.END_SERVER_TICK.register(LoadedChunkPurgeManager::tick)
        ServerTickEvents.END_SERVER_TICK.register { server ->
            MicrophoneEnforcementManager.tick(server, VocaboomConfig.enabled(MICROPHONE_ENFORCEMENT))
        }
        ServerTickEvents.END_SERVER_TICK.register { server ->
            if (++teamSyncTicks >= 20) {
                teamSyncTicks = 0
                broadcastTeams(server)
                server.playerList.players.filter { SENT_ADMIN_STATE[it.uuid] != null && SENT_ADMIN_STATE[it.uuid] != canManage(it) }
                    .forEach(::sendManagementState)
            }
        }
    }

    private fun updateManagerSettings(player: ServerPlayer, payload: ManagerSettingsPayload) {
        if (!canManage(player)) {
            player.sendSystemMessage(Component.literal("§c[Vocaboom] Droits opérateur requis pour modifier les règles serveur."))
            sendSettings(player)
        } else {
            VocaboomConfig.apply(payload)
            for (target in player.level().server.playerList.players) {
                sendSettings(target)
            }
            player.sendSystemMessage(Component.literal("§d[Vocaboom] §fRéglages du gestionnaire enregistrés."))
        }
    }

    private fun updateDictionary(player: ServerPlayer, payload: DictionaryUpdatePayload) {
        if (!canManage(player)) {
            player.sendSystemMessage(Component.literal("§c[Vocaboom] Droits opérateur requis pour modifier le dictionnaire."))
            sendDictionary(player)
        } else {
            val result = ServerDictionary.replaceFromJson(payload.json)
            val prefix = if (result.success) "§d[Vocaboom] §f" else "§c[Vocaboom] "
            player.sendSystemMessage(Component.literal("$prefix${result.message}"))
            if (result.success) {
                for (target in player.level().server.playerList.players) {
                    sendDictionary(target)
                }
            } else {
                sendDictionary(player)
            }
        }
    }

    private fun updateFamilies(player: ServerPlayer, payload: FamiliesUpdatePayload) {
        if (!canManage(player)) {
            player.sendSystemMessage(Component.literal("§c[Vocaboom] Droits opérateur requis pour modifier les familles."))
            sendFamilies(player)
            return
        }
        val result = ServerFamilies.replaceFromJson(payload.json)
        val prefix = if (result.success) "§d[Vocaboom] §f" else "§c[Vocaboom] "
        player.sendSystemMessage(Component.literal("$prefix${result.message}"))
        if (result.success) {
            player.level().server.playerList.players.forEach(::sendFamilies)
        } else {
            sendFamilies(player)
        }
    }

    private fun updateTeams(player: ServerPlayer, payload: TeamActionPayload) {
        val result = TeamManager.apply(player.level().server, player, payload)
        val prefix = if (result.success) "§d[Équipe] §f" else "§c[Équipe] "
        player.sendSystemMessage(Component.literal("$prefix${result.message}"))
        if (result.success) {
            VocaboomVoiceChatPlugin.syncTeams(player.level().server)
            VocaboomVoiceChatPlugin.removeTeamGroup(result.removedTeam)
            broadcastTeams(player.level().server)
            TeamPingManager.syncRallies(player.level().server)
        } else {
            sendTeams(player)
        }
    }

    /** Operators manage the server; in a singleplayer world its owner does too, but not LAN guests. */
    fun canManage(player: ServerPlayer): Boolean =
        player.level().server.isSingleplayerOwner(player.nameAndId()) || player.permissions().hasPermission(Permissions.COMMANDS_GAMEMASTER)

    private fun sendSettings(player: ServerPlayer) {
        if (ServerPlayNetworking.canSend(player, ManagerSettingsPayload.ID)) {
            ServerPlayNetworking.send(player, VocaboomConfig.payload())
        }
    }

    private fun sendManagementState(player: ServerPlayer) {
        if (ServerPlayNetworking.canSend(player, AdminStatePayload.ID)) {
            val canManage = canManage(player)
            SENT_ADMIN_STATE[player.uuid] = canManage
            ServerPlayNetworking.send(player, AdminStatePayload(canManage))
        }
        sendDictionary(player)
        sendFamilies(player)
        sendTeams(player)
    }

    private fun sendDictionary(player: ServerPlayer) {
        if (ServerPlayNetworking.canSend(player, DictionarySyncPayload.ID)) {
            ServerPlayNetworking.send(player, DictionarySyncPayload(ServerDictionary.json()))
        }
    }

    private fun sendFamilies(player: ServerPlayer) {
        if (ServerPlayNetworking.canSend(player, FamiliesSyncPayload.ID)) {
            ServerPlayNetworking.send(player, FamiliesSyncPayload(ServerFamilies.json()))
        }
    }

    private fun sendTeams(player: ServerPlayer) {
        if (ServerPlayNetworking.canSend(player, TeamStatePayload.ID)) {
            ServerPlayNetworking.send(player, TeamStatePayload(TeamManager.stateJson(player.level().server, player)))
        }
    }

    fun broadcastTeams(server: MinecraftServer) {
        for (target in server.playerList.players) {
            sendTeams(target)
        }
    }
}
