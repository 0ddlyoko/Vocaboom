package me.oddlyoko.vocaboom.team

import com.google.gson.Gson
import com.google.gson.GsonBuilder
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import me.oddlyoko.vocaboom.network.TeamActionPayload
import me.oddlyoko.vocaboom.team.base.TeamClaimManager
import net.minecraft.network.chat.Component
import net.minecraft.server.MinecraftServer
import net.minecraft.server.level.ServerPlayer
import net.minecraft.server.permissions.LevelBasedPermissionSet
import net.minecraft.server.permissions.Permissions
import net.minecraft.world.scores.PlayerTeam

object TeamManager {
    private val GSON: Gson = GsonBuilder().disableHtmlEscaping().create()
    private val INVITATIONS = LinkedHashMap<String, Invitation>()
    private const val INVITATION_LIFETIME_MS = 120000L

    fun apply(server: MinecraftServer, actor: ServerPlayer, payload: TeamActionPayload): ActionResult {
        pruneInvitations()
        val action = safe(payload.action, 24).lowercase()
        val teamName = safe(payload.team, 16)
        val value = safe(payload.player, 32)
        if (teamName.isNotEmpty() && !teamName.matches(Regex("[A-Za-z0-9_-]{1,16}"))) {
            return ActionResult(false, "Nom d'équipe invalide", "")
        }
        return try {
            when (action) {
                "create" -> {
                    requireOperator(server, actor)
                    create(server, require(teamName, "Nom d'équipe requis"), onlinePlayer(server, value))
                }
                "delete" -> {
                    requireOperator(server, actor)
                    delete(server, require(teamName, "Nom d'équipe requis"))
                }
                "join" -> {
                    requireOperator(server, actor)
                    join(server, requireTeam(server, teamName), onlinePlayer(server, value))
                }
                "leave" -> {
                    requireOperator(server, actor)
                    leave(server, onlinePlayer(server, value))
                }
                "leader" -> {
                    requireOperator(server, actor)
                    assignLeader(server, requireTeam(server, teamName), onlinePlayer(server, value))
                }
                "invite" -> invite(server, actor, teamName, value)
                "accept" -> accept(server, actor)
                "decline" -> decline(actor)
                "officer" -> officer(server, actor, teamName, value)
                "upgrade" -> upgrade(actor, teamName)
                "voice_mode" -> voiceMode(server, actor, teamName, value)
                "ping" -> ActionResult(TeamPingManager.ping(actor, value), "Ping d'équipe envoyé", "")
                else -> throw IllegalArgumentException("Action d'équipe inconnue")
            }
        } catch (exception: Exception) {
            ActionResult(false, exception.message ?: "Action impossible", "")
        }
    }

    private fun create(server: MinecraftServer, teamName: String, leader: ServerPlayer): ActionResult {
        if (server.scoreboard.getPlayerTeam(teamName) != null) {
            throw IllegalArgumentException("Cette équipe existe déjà")
        }
        run(server, "team add $teamName")
        try {
            run(server, "team join $teamName ${leader.gameProfile.name}")
            TeamClaimManager.setLeader(server, teamName, leader)
        } catch (exception: Exception) {
            run(server, "team remove $teamName")
            throw exception
        }
        return ActionResult(true, "Équipe « $teamName » créée · ${leader.gameProfile.name} est chef", "")
    }

    private fun delete(server: MinecraftServer, teamName: String): ActionResult {
        requireTeam(server, teamName)
        run(server, "team remove $teamName")
        TeamClaimManager.removeTeam(teamName)
        TeamPingManager.clearRally(teamName, server)
        INVITATIONS.values.removeIf { it.teamName == teamName }
        return ActionResult(true, "Équipe « $teamName » et son claim supprimés", teamName)
    }

    private fun join(server: MinecraftServer, team: PlayerTeam, player: ServerPlayer): ActionResult {
        run(server, "team join ${team.name} ${player.gameProfile.name}")
        return ActionResult(true, "${player.gameProfile.name} rejoint « ${team.name} »", "")
    }

    private fun leave(server: MinecraftServer, player: ServerPlayer): ActionResult {
        val team = player.team ?: throw IllegalArgumentException("Ce joueur n'appartient à aucune équipe")
        if (TeamClaimManager.isLeader(team.name, player)) {
            throw IllegalArgumentException("Désignez d'abord un nouveau chef")
        }
        TeamClaimManager.removeOfficer(team.name, player.gameProfile.name)
        run(server, "team leave ${player.gameProfile.name}")
        return ActionResult(true, "${player.gameProfile.name} quitte « ${team.name} »", "")
    }

    private fun assignLeader(server: MinecraftServer, team: PlayerTeam, player: ServerPlayer): ActionResult {
        if (player.team !== team) {
            run(server, "team join ${team.name} ${player.gameProfile.name}")
        }
        TeamClaimManager.setLeader(server, team.name, player)
        return ActionResult(
            true,
            "${player.gameProfile.name} devient chef de « ${team.name} » et reçoit les objets de base",
            "",
        )
    }

    private fun invite(server: MinecraftServer, actor: ServerPlayer, requestedTeam: String, targetName: String): ActionResult {
        var team = actor.team
        if (actor.permissions().hasPermission(Permissions.COMMANDS_GAMEMASTER) && requestedTeam.isNotBlank()) {
            team = requireTeam(server, requestedTeam)
        }
        if (team == null) {
            throw IllegalArgumentException("Vous devez appartenir à une équipe")
        }
        if (!TeamClaimManager.canManageMembers(team.name, actor)) {
            throw IllegalArgumentException("Seul un chef ou officier peut inviter")
        }
        val target = onlinePlayer(server, targetName)
        if (target.team === team) {
            throw IllegalArgumentException("Ce joueur est déjà dans votre équipe")
        }
        INVITATIONS[target.gameProfile.name.lowercase()] =
            Invitation(team.name, actor.gameProfile.name, System.currentTimeMillis() + INVITATION_LIFETIME_MS)
        target.sendSystemMessage(Component.literal(
                "§b[Équipe] §f${actor.gameProfile.name} vous invite dans §d${team.name}§f. Ouvrez Échap > VOCABOOM > Équipes.",
            ))
        return ActionResult(true, "Invitation envoyée à ${target.gameProfile.name}", "")
    }

    private fun accept(server: MinecraftServer, actor: ServerPlayer): ActionResult {
        val key = actor.gameProfile.name.lowercase()
        val invite = INVITATIONS[key]
        if (invite == null || invite.expiresAt < System.currentTimeMillis()) {
            throw IllegalArgumentException("Aucune invitation valide")
        }
        val previous = actor.team
        if (previous != null && TeamClaimManager.isLeader(previous.name, actor)) {
            throw IllegalArgumentException("Désignez d'abord un nouveau chef dans votre équipe actuelle")
        }
        if (previous != null) {
            TeamClaimManager.removeOfficer(previous.name, actor.gameProfile.name)
        }
        INVITATIONS.remove(key)
        val team = requireTeam(server, invite.teamName)
        run(server, "team join ${team.name} ${actor.gameProfile.name}")
        TeamClaimManager.notifyTeam(server, team.name, "§b[Équipe] §f${actor.gameProfile.name} a rejoint l'équipe.")
        return ActionResult(true, "Vous avez rejoint « ${team.name} »", "")
    }

    private fun decline(actor: ServerPlayer): ActionResult {
        INVITATIONS.remove(actor.gameProfile.name.lowercase()) ?: throw IllegalArgumentException("Aucune invitation valide")
        return ActionResult(true, "Invitation refusée", "")
    }

    private fun officer(server: MinecraftServer, actor: ServerPlayer, requestedTeam: String, playerName: String): ActionResult {
        var team = actor.team
        if (actor.permissions().hasPermission(Permissions.COMMANDS_GAMEMASTER) && requestedTeam.isNotBlank()) {
            team = requireTeam(server, requestedTeam)
        }
        if (team == null) {
            throw IllegalArgumentException("Équipe introuvable")
        }
        if (!actor.permissions().hasPermission(Permissions.COMMANDS_GAMEMASTER) && !TeamClaimManager.isLeader(team.name, actor)) {
            throw IllegalArgumentException("Seul le chef ou un opérateur gère les officiers")
        }
        val required = require(playerName, "Sélectionnez un membre")
        if (team.players.none { it.equals(required, ignoreCase = true) }) {
            throw IllegalArgumentException("Ce joueur n'est pas membre de l'équipe")
        }
        if (TeamClaimManager.snapshot(team.name).leaderName.equals(required, ignoreCase = true)) {
            throw IllegalArgumentException("Le chef ne peut pas devenir officier")
        }
        val promoted = TeamClaimManager.toggleOfficer(team.name, required)
        val newRole = if (promoted) "devient officier" else "redevient membre"
        return ActionResult(true, "$required $newRole", "")
    }

    private fun upgrade(actor: ServerPlayer, requestedTeam: String): ActionResult {
        val teamName = resolveTeam(actor, requestedTeam)
        val result = TeamClaimManager.upgradeClaim(actor, teamName)
        return ActionResult(result.success, result.message, "")
    }

    private fun voiceMode(server: MinecraftServer, actor: ServerPlayer, requestedTeam: String, mode: String): ActionResult {
        requireOperator(server, actor)
        val team = requireTeam(server, requestedTeam)
        val normalized = mode.uppercase()
        if (normalized != TeamClaimManager.VOICE_OPEN && normalized != TeamClaimManager.VOICE_ISOLATED && normalized != TeamClaimManager.VOICE_PROXIMITY) {
            throw IllegalArgumentException("Mode vocal invalide")
        }
        TeamClaimManager.setVoiceMode(team.name, normalized)
        return ActionResult(true, "Mode vocal de « ${team.name} » : $normalized", "")
    }

    private fun resolveTeam(actor: ServerPlayer, requestedTeam: String?): String {
        if (actor.permissions().hasPermission(Permissions.COMMANDS_GAMEMASTER) && !requestedTeam.isNullOrBlank()) {
            return requestedTeam
        }
        return actor.team?.name ?: throw IllegalArgumentException("Vous devez appartenir à une équipe")
    }

    private fun requireOperator(server: MinecraftServer, actor: ServerPlayer) {
        if (!server.isSingleplayer && !actor.permissions().hasPermission(Permissions.COMMANDS_GAMEMASTER)) {
            throw IllegalArgumentException("Droits opérateur requis")
        }
    }

    private fun run(server: MinecraftServer, command: String): Int {
        val changed = server.commands.dispatcher.execute(command, server.createCommandSourceStack().withPermission(LevelBasedPermissionSet.OWNER))
        if (changed <= 0) {
            throw IllegalArgumentException("Aucune équipe ni aucun joueur n'a été modifié")
        }
        return changed
    }

    private fun requireTeam(server: MinecraftServer, name: String): PlayerTeam =
        server.scoreboard.getPlayerTeam(require(name, "Nom d'équipe requis"))
            ?: throw IllegalArgumentException("Équipe introuvable")

    private fun onlinePlayer(server: MinecraftServer, name: String): ServerPlayer {
        val required = require(name, "Sélectionnez un joueur connecté")
        if (!required.matches(Regex("[A-Za-z0-9_]{1,16}"))) {
            throw IllegalArgumentException("Nom de joueur invalide")
        }
        return server.playerList.getPlayerByName(required) ?: throw IllegalArgumentException("Ce joueur n'est plus connecté")
    }

    /** Blank in the sense of Java's `String.isBlank` (a non-breaking space is not blank). */
    private fun require(value: String?, message: String): String {
        if (value == null || value.all { Character.isWhitespace(it) }) {
            throw IllegalArgumentException(message)
        }
        return value
    }

    /** Trims like Java's `String.trim` (every char up to U+0020), then cuts to [max] chars. */
    private fun safe(value: String?, max: Int): String = value?.trim { it <= ' ' }?.take(max) ?: ""

    private fun pruneInvitations() {
        val now = System.currentTimeMillis()
        INVITATIONS.values.removeIf { it.expiresAt < now }
    }

    fun stateJson(server: MinecraftServer, viewer: ServerPlayer): String {
        pruneInvitations()
        val root = JsonObject()
        val teams = JsonArray()
        server.scoreboard.playerTeams.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.name }).forEach { team ->
            val teamJson = JsonObject()
            teamJson.addProperty("name", team.name)
            val members = JsonArray()
            team.players.sortedWith(String.CASE_INSENSITIVE_ORDER).forEach { members.add(it) }
            teamJson.add("members", members)
            val snapshot = TeamClaimManager.snapshot(team.name)
            teamJson.addProperty("leader", snapshot.leaderName)
            teamJson.addProperty("voice_mode", snapshot.voiceMode)
            val officers = JsonArray()
            snapshot.officers.sortedWith(String.CASE_INSENSITIVE_ORDER).forEach { officers.add(it) }
            teamJson.add("officers", officers)
            val onlineMembers = JsonArray()
            for (member in team.players) {
                val online = server.playerList.getPlayerByName(member) ?: continue
                val position = JsonObject()
                position.addProperty("name", member)
                position.addProperty("dimension", online.level().dimension().identifier().toString())
                position.addProperty("x", online.x)
                position.addProperty("y", online.y)
                position.addProperty("z", online.z)
                position.addProperty("health", online.health)
                onlineMembers.add(position)
            }
            teamJson.add("online_members", onlineMembers)
            val claim = snapshot.base
            if (claim != null) {
                val base = JsonObject()
                base.addProperty("dimension", claim.dimension)
                base.addProperty("x", claim.x)
                base.addProperty("y", claim.y)
                base.addProperty("z", claim.z)
                base.addProperty("radius", claim.radius)
                base.addProperty("chunks", TeamClaimManager.claimChunkCount(claim.radius))
                teamJson.add("base", base)
            }
            teams.add(teamJson)
        }
        root.add("teams", teams)
        val online = JsonArray()
        server.playerList.playerNamesArray.sortedWith(String.CASE_INSENSITIVE_ORDER).forEach { online.add(it) }
        root.add("online_players", online)
        root.addProperty("viewer_name", viewer.gameProfile.name)
        val viewerTeam = viewer.team
        root.addProperty("viewer_team", if (viewerTeam == null) "" else viewerTeam.name)
        root.addProperty(
            "viewer_role",
            if (viewerTeam == null) "SANS_EQUIPE" else TeamClaimManager.role(viewerTeam.name, viewer.gameProfile.name),
        )
        val invite = INVITATIONS[viewer.gameProfile.name.lowercase()]
        if (invite != null) {
            val inviteJson = JsonObject()
            inviteJson.addProperty("team", invite.teamName)
            inviteJson.addProperty("from", invite.inviter)
            root.add("invite", inviteJson)
        }
        return GSON.toJson(root)
    }

    private data class Invitation(val teamName: String, val inviter: String, val expiresAt: Long)

    data class ActionResult(val success: Boolean, val message: String, val removedTeam: String)
}
