package me.oddlyoko.vocaboom.team

import com.google.gson.Gson
import com.google.gson.GsonBuilder
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import me.oddlyoko.vocaboom.Vocaboom
import me.oddlyoko.vocaboom.network.TeamPingPayload
import me.oddlyoko.vocaboom.team.base.TeamClaimManager
import me.oddlyoko.vocaboom.util.keepBrokenCopy
import me.oddlyoko.vocaboom.util.writeStringAtomically
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking
import net.minecraft.core.BlockPos
import net.minecraft.network.chat.Component
import net.minecraft.server.MinecraftServer
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.level.storage.LevelResource
import net.minecraft.world.scores.PlayerTeam
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path

object TeamPingManager {
    private val TYPES = setOf("DANGER", "ENNEMI", "RESSOURCE", "RASSEMBLEMENT", "INTRUSION")
    private val GSON: Gson = GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create()
    private val RALLIES = LinkedHashMap<String, RallyPoint>()

    fun initialize() {
        ServerLifecycleEvents.SERVER_STARTED.register(::load)
        ServerLifecycleEvents.SERVER_STOPPING.register { server ->
            save(server)
            RALLIES.clear()
        }
    }

    fun ping(sender: ServerPlayer, requestedType: String?): Boolean =
        pingAt(sender, requestedType, sender.serverLevel(), sender.blockPosition())

    fun pingAt(sender: ServerPlayer, requestedType: String?, world: ServerLevel, pos: BlockPos): Boolean {
        val team = sender.team
        if (team == null) {
            sender.displayClientMessage(Component.literal("§c[Equipe] Vous devez appartenir à une équipe."), false)
            return false
        }
        val type = normalize(requestedType)
        if (type == "RASSEMBLEMENT") {
            sender.displayClientMessage(
                Component.literal("§c[Equipe] Utilisez /ping rally pour placer un point de ralliement."),
                false,
            )
            return false
        }
        broadcast(team.name, sender.gameProfile.name, type, world, pos, 30)
        TeamClaimManager.notifyTeam(
            sender.server,
            team.name,
            "§b[Ping ${label(type)}] §f${sender.gameProfile.name} · ${pos.x}, ${pos.y}, ${pos.z}",
        )
        return true
    }

    fun broadcast(
        teamName: String,
        sender: String?,
        requestedType: String?,
        world: ServerLevel,
        pos: BlockPos,
        durationSeconds: Int,
    ) {
        val team = world.scoreboard.getPlayerTeam(teamName) ?: return
        val json = payload(sender, normalize(requestedType), world, pos)
        json.addProperty("duration", durationSeconds.coerceIn(5, 120))
        json.addProperty("persistent", false)
        sendToTeam(team, TeamPingPayload(json.toString()), world.server)
    }

    fun setRally(teamName: String, sender: String?, world: ServerLevel, pos: BlockPos) {
        val point = RallyPoint(sender ?: "", world.dimension().location().toString(), pos.x, pos.y, pos.z)
        RALLIES[teamName] = point
        save(world.server)
        broadcastRally(teamName, point, world.server)
    }

    fun clearRally(teamName: String, server: MinecraftServer): Boolean {
        val removed = RALLIES.remove(teamName) != null
        if (removed) {
            save(server)
            syncRallies(server)
        }
        return removed
    }

    fun syncRallies(server: MinecraftServer) {
        val clear = clearPayload()
        for (player in server.playerList.players) {
            send(player, clear)
            val point = player.team?.let { RALLIES[it.name] }
            if (point != null) {
                sendRally(player, point)
            }
        }
    }

    private fun broadcastRally(teamName: String, point: RallyPoint, server: MinecraftServer) {
        val team = server.scoreboard.getPlayerTeam(teamName) ?: return
        for (member in team.players) {
            val target = server.playerList.getPlayerByName(member) ?: continue
            send(target, clearPayload())
            sendRally(target, point)
        }
    }

    private fun sendRally(target: ServerPlayer, point: RallyPoint) {
        val json = JsonObject()
        json.addProperty("type", "RASSEMBLEMENT")
        json.addProperty("sender", point.sender)
        json.addProperty("dimension", point.dimension)
        json.addProperty("x", point.x)
        json.addProperty("y", point.y)
        json.addProperty("z", point.z)
        json.addProperty("duration", 0)
        json.addProperty("persistent", true)
        send(target, TeamPingPayload(json.toString()))
    }

    private fun payload(sender: String?, type: String, world: ServerLevel, pos: BlockPos): JsonObject {
        val json = JsonObject()
        json.addProperty("type", type)
        json.addProperty("sender", sender ?: "")
        json.addProperty("dimension", world.dimension().location().toString())
        json.addProperty("x", pos.x)
        json.addProperty("y", pos.y)
        json.addProperty("z", pos.z)
        return json
    }

    private fun clearPayload(): TeamPingPayload {
        val json = JsonObject()
        json.addProperty("clearRally", true)
        return TeamPingPayload(json.toString())
    }

    private fun sendToTeam(team: PlayerTeam, payload: TeamPingPayload, server: MinecraftServer) {
        for (member in team.players) {
            val target = server.playerList.getPlayerByName(member) ?: continue
            send(target, payload)
        }
    }

    private fun send(target: ServerPlayer, payload: TeamPingPayload) {
        if (ServerPlayNetworking.canSend(target, TeamPingPayload.ID)) {
            ServerPlayNetworking.send(target, payload)
        }
    }

    private fun load(server: MinecraftServer) {
        RALLIES.clear()
        val file = storageFile(server)
        if (!Files.isRegularFile(file)) {
            return
        }
        try {
            val root = JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8)).asJsonObject
            for ((teamName, element) in root.entrySet()) {
                val value = element.asJsonObject
                RALLIES[teamName] = RallyPoint(
                    string(value, "sender"),
                    string(value, "dimension"),
                    value.get("x").asInt,
                    value.get("y").asInt,
                    value.get("z").asInt,
                )
            }
        } catch (exception: Exception) {
            Vocaboom.LOGGER.warn("Impossible de charger les ralliements, copie gardée dans {}", file.keepBrokenCopy(), exception)
        }
    }

    private fun save(server: MinecraftServer?) {
        if (server == null) {
            return
        }
        val root = JsonObject()
        for ((teamName, point) in RALLIES) {
            val value = JsonObject()
            value.addProperty("sender", point.sender)
            value.addProperty("dimension", point.dimension)
            value.addProperty("x", point.x)
            value.addProperty("y", point.y)
            value.addProperty("z", point.z)
            root.add(teamName, value)
        }
        try {
            storageFile(server).writeStringAtomically(GSON.toJson(root))
        } catch (exception: Exception) {
            Vocaboom.LOGGER.warn("Impossible d'enregistrer les ralliements", exception)
        }
    }

    private fun storageFile(server: MinecraftServer): Path =
        server.getWorldPath(LevelResource.ROOT).resolve("vocaboom-ralliements.json")

    private fun normalize(value: String?): String {
        val normalized = value?.trim { it <= ' ' }?.uppercase() ?: ""
        return if (normalized in TYPES) normalized else "RASSEMBLEMENT"
    }

    private fun label(type: String): String = when (type) {
        "DANGER" -> "DANGER"
        "ENNEMI" -> "ENNEMI"
        "RESSOURCE" -> "RESSOURCE"
        "INTRUSION" -> "INTRUSION"
        else -> "ICI"
    }

    private fun string(json: JsonObject, name: String): String = if (json.has(name)) json.get(name).asString else ""

    private data class RallyPoint(val sender: String, val dimension: String, val x: Int, val y: Int, val z: Int)
}
