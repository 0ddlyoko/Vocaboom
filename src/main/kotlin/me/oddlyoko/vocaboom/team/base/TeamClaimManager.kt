package me.oddlyoko.vocaboom.team.base

import net.minecraft.server.permissions.Permissions
import com.google.gson.Gson
import com.google.gson.GsonBuilder
import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import me.oddlyoko.vocaboom.Vocaboom
import me.oddlyoko.vocaboom.content.ClaimStandardBlock
import me.oddlyoko.vocaboom.content.ModContent
import me.oddlyoko.vocaboom.team.TeamPingManager
import me.oddlyoko.vocaboom.util.keepBrokenCopy
import me.oddlyoko.vocaboom.util.writeStringAtomically
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents
import net.fabricmc.fabric.api.event.player.PlayerBlockBreakEvents
import net.fabricmc.fabric.api.event.player.UseBlockCallback
import net.minecraft.ChatFormatting
import net.minecraft.core.BlockPos
import net.minecraft.core.component.DataComponents
import net.minecraft.nbt.CompoundTag
import net.minecraft.network.chat.Component
import net.minecraft.server.MinecraftServer
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.util.Prediction
import net.minecraft.world.InteractionHand
import net.minecraft.world.InteractionResult
import net.minecraft.world.entity.player.Player
import net.minecraft.world.item.BannerItem
import net.minecraft.world.item.BlockItem
import net.minecraft.world.item.Item
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import net.minecraft.world.item.component.CustomData
import net.minecraft.world.item.context.BlockPlaceContext
import net.minecraft.world.level.ChunkPos
import net.minecraft.world.level.Level
import net.minecraft.world.level.block.AbstractBannerBlock
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.storage.LevelResource
import net.minecraft.world.phys.BlockHitResult
import java.io.IOException
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path
import java.util.UUID
import kotlin.math.abs

object TeamClaimManager {
    const val MIN_CLAIM_RADIUS = 1
    const val MAX_CLAIM_RADIUS = 3
    const val VOICE_OPEN = "OPEN"
    const val VOICE_ISOLATED = "ISOLATED"
    const val VOICE_PROXIMITY = "PROXIMITY"
    private const val BANNER_MARKER = "vocaboom_base_banner"
    private val GSON: Gson = GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create()
    private val TEAMS = LinkedHashMap<String, TeamData>()
    private val PENDING_PLACEMENTS = ArrayList<PendingPlacement>()
    private val INTRUSION_COOLDOWNS = LinkedHashMap<String, Long>()
    private val VISUALIZED_BASES = LinkedHashSet<String>()
    private var savePath: Path? = null
    private var verificationTicks = 0

    fun initialize() {
        ServerLifecycleEvents.SERVER_STARTED.register(::load)
        ServerLifecycleEvents.SERVER_STOPPED.register {
            save()
            TEAMS.clear()
            PENDING_PLACEMENTS.clear()
            INTRUSION_COOLDOWNS.clear()
            VISUALIZED_BASES.clear()
            BaseUpgradeEffects.clear()
            savePath = null
        }
        ServerTickEvents.END_SERVER_TICK.register(::endServerTick)
        UseBlockCallback.EVENT.register(::onUseBlock)
        PlayerBlockBreakEvents.BEFORE.register { world, player, pos, _, _ -> beforeBlockBreak(player, world, pos) }
        PlayerBlockBreakEvents.AFTER.register { world, player, pos, state, _ -> afterBlockBreak(player, world, pos, state) }
    }

    fun setLeader(server: MinecraftServer, teamName: String, leader: ServerPlayer) {
        val previous = data(teamName)
        val officers = LinkedHashSet(previous.officers)
        officers.removeIf { it.equals(leader.gameProfile.name, ignoreCase = true) }
        TEAMS[teamName] = previous.copy(
            leaderUuid = leader.uuid.toString(),
            leaderName = leader.gameProfile.name,
            officers = officers.toSet(),
        )
        save()
        giveBaseBanner(leader, teamName)
    }

    fun isLeader(teamName: String, player: ServerPlayer): Boolean {
        val data = TEAMS[teamName]
        return data != null && data.leaderUuid == player.uuid.toString()
    }

    fun isOfficer(teamName: String, player: ServerPlayer): Boolean =
        officers(teamName).any { it.equals(player.gameProfile.name, ignoreCase = true) }

    fun canManageMembers(teamName: String, player: ServerPlayer): Boolean =
        player.permissions().hasPermission(Permissions.COMMANDS_GAMEMASTER) || isLeader(teamName, player) || isOfficer(teamName, player)

    fun officers(teamName: String): Set<String> = TEAMS[teamName]?.officers ?: emptySet()

    fun role(teamName: String, playerName: String): String {
        val data = TEAMS[teamName] ?: return "MEMBRE"
        return when {
            data.leaderName.equals(playerName, ignoreCase = true) -> "CHEF"
            data.officers.any { it.equals(playerName, ignoreCase = true) } -> "OFFICIER"
            else -> "MEMBRE"
        }
    }

    fun toggleOfficer(teamName: String, playerName: String): Boolean {
        val current = data(teamName)
        val officers = LinkedHashSet(current.officers)
        val existing = officers.firstOrNull { it.equals(playerName, ignoreCase = true) }
        val promoted: Boolean
        if (existing != null) {
            officers.remove(existing)
            promoted = false
        } else {
            officers.add(playerName)
            promoted = true
        }
        TEAMS[teamName] = current.copy(officers = officers.toSet())
        save()
        return promoted
    }

    fun removeOfficer(teamName: String, playerName: String) {
        val current = data(teamName)
        val officers = LinkedHashSet(current.officers)
        if (officers.removeIf { it.equals(playerName, ignoreCase = true) }) {
            TEAMS[teamName] = current.copy(officers = officers.toSet())
            save()
        }
    }

    fun voiceMode(teamName: String): String = data(teamName).voiceMode

    fun setVoiceMode(teamName: String, mode: String) {
        val normalized = normalizeVoiceMode(mode)
        TEAMS[teamName] = data(teamName).copy(voiceMode = normalized)
        save()
    }

    fun snapshot(teamName: String): TeamSnapshot {
        val data = data(teamName)
        return TeamSnapshot(data.leaderName, data.officers, data.voiceMode, data.base)
    }

    fun removeTeam(teamName: String) {
        if (TEAMS.remove(teamName) != null) {
            save()
        }
    }

    fun upgradeClaim(actor: ServerPlayer, teamName: String): UpgradeResult {
        val current = data(teamName)
        val base = current.base ?: return UpgradeResult(false, "Posez d'abord la bannière de base", 0)
        if (!actor.permissions().hasPermission(Permissions.COMMANDS_GAMEMASTER) && !isLeader(teamName, actor)) {
            return UpgradeResult(false, "Seul le chef ou un opérateur peut améliorer la base", base.radius)
        }
        if (base.radius >= MAX_CLAIM_RADIUS) {
            return UpgradeResult(false, "La base est déjà au niveau maximal 7×7", base.radius)
        }
        val nextRadius = base.radius + 1
        val overlap = overlappingTeam(teamName, base.dimension, base.chunkX, base.chunkZ, nextRadius)
        if (overlap.isNotEmpty()) {
            return UpgradeResult(false, "Extension impossible : claim de « $overlap » trop proche", base.radius)
        }
        val costItem = if (base.radius == MIN_CLAIM_RADIUS) Items.DIAMOND else Items.NETHERITE_INGOT
        val cost = if (base.radius == MIN_CLAIM_RADIUS) 16 else 4
        if (!actor.permissions().hasPermission(Permissions.COMMANDS_GAMEMASTER) && !actor.isCreative && !consume(actor, costItem, cost)) {
            val itemName = if (base.radius == MIN_CLAIM_RADIUS) "diamants" else "lingots de netherite"
            return UpgradeResult(false, "Il faut $cost $itemName", base.radius)
        }
        val upgraded = base.copy(radius = nextRadius)
        TEAMS[teamName] = current.copy(base = upgraded)
        save()
        val baseWorld = world(actor.level().server, upgraded.dimension)
        val basePos = BlockPos(upgraded.x, upgraded.y, upgraded.z)
        if (baseWorld != null && baseWorld.isLoaded(basePos)) {
            synchronizeStandardAppearance(baseWorld, basePos, nextRadius)
            VISUALIZED_BASES.add(visualKey(upgraded))
            BaseUpgradeEffects.start(baseWorld, basePos, nextRadius)
        }
        notifyTeam(
            actor.level().server,
            teamName,
            "§b[Base] §fClaim amélioré : ${claimWidth(nextRadius)}×${claimWidth(nextRadius)} chunks protégés.",
        )
        Vocaboom.broadcastTeams(actor.level().server)
        return UpgradeResult(true, "Base améliorée", nextRadius)
    }

    fun canVoiceDestroy(player: ServerPlayer, world: Level, pos: BlockPos): Boolean = canModify(player, world, pos)

    fun claimTeamAt(world: Level, pos: BlockPos): String = claimAt(world, pos)?.key ?: ""

    fun claimChunkCount(radius: Int): Int {
        val width = claimWidth(radius)
        return width * width
    }

    private fun claimWidth(radius: Int): Int = radius * 2 + 1

    private fun giveBaseBanner(player: ServerPlayer, teamName: String) {
        val banner = createBaseStandard(teamName)
        player.inventory.placeItemBackInInventory(banner, Prediction.SERVER_ONLY)
        player.containerMenu.broadcastChanges()
        player.sendSystemMessage(Component.literal("§b[Base] §fÉtendard 3D reçu : posez-le pour réclamer 3×3 chunks."))
    }

    private fun createBaseStandard(teamName: String): ItemStack {
        val banner = ItemStack(ModContent.CLAIM_STANDARD_ITEM)
        val marker = CompoundTag()
        marker.putBoolean(BANNER_MARKER, true)
        marker.putString("team", teamName)
        banner.set(DataComponents.CUSTOM_DATA, CustomData.of(marker))
        banner.set(
            DataComponents.CUSTOM_NAME,
            Component.literal("Étendard de domination · $teamName").withStyle(ChatFormatting.AQUA, ChatFormatting.BOLD),
        )
        return banner
    }

    private fun isBaseBanner(stack: ItemStack): Boolean {
        if (!stack.`is`(ModContent.CLAIM_STANDARD_ITEM) && stack.item !is BannerItem) {
            return false
        }
        val data = stack.get(DataComponents.CUSTOM_DATA)
        return data?.copyTag()?.getBooleanOr(BANNER_MARKER, false) == true
    }

    private fun onUseBlock(rawPlayer: Player, world: Level, hand: InteractionHand, hit: BlockHitResult): InteractionResult {
        val player = rawPlayer as? ServerPlayer
        if (world.isClientSide || player == null) {
            return InteractionResult.PASS
        }
        val stack = player.getItemInHand(hand)
        if (isBaseBanner(stack)) {
            return prepareBasePlacement(player, world, hand, hit, stack)
        }
        val clicked = hit.blockPos
        val placement = if (stack.item is BlockItem) BlockPlaceContext(player, hand, stack, hit).clickedPos else clicked
        if (canModify(player, world, clicked) && canModify(player, world, placement)) {
            return InteractionResult.PASS
        }
        deny(player, "Zone protégée par une autre équipe")
        return InteractionResult.FAIL
    }

    private fun prepareBasePlacement(
        player: ServerPlayer,
        world: Level,
        hand: InteractionHand,
        hit: BlockHitResult,
        stack: ItemStack,
    ): InteractionResult {
        val team = player.team
        if (team == null) {
            deny(player, "Vous devez appartenir à une équipe")
            return InteractionResult.FAIL
        }
        val teamName = team.name
        if (!isLeader(teamName, player)) {
            deny(player, "Seul le chef de l'équipe peut poser cette bannière")
            return InteractionResult.FAIL
        }
        if (data(teamName).base != null) {
            deny(player, "Votre équipe possède déjà une base : retirez d'abord son ancienne bannière")
            return InteractionResult.FAIL
        }
        if (PENDING_PLACEMENTS.any { it.teamName == teamName }) {
            deny(player, "Pose de bannière déjà en cours")
            return InteractionResult.FAIL
        }
        val placementContext = BlockPlaceContext(player, hand, stack, hit)
        val target = placementContext.clickedPos.immutable()
        if (!placementContext.canPlace()) {
            return InteractionResult.PASS
        }
        val dimension = dimension(world)
        val center = ChunkPos.containing(target)
        val overlap = overlappingTeam(teamName, dimension, center.x, center.z, MIN_CLAIM_RADIUS)
        if (overlap.isNotEmpty()) {
            deny(player, "Claim trop proche de l'équipe « $overlap »")
            return InteractionResult.FAIL
        }
        if (canModify(player, world, hit.blockPos) && canModify(player, world, target)) {
            PENDING_PLACEMENTS.add(PendingPlacement(teamName, player.uuid, dimension, target))
            return InteractionResult.PASS
        }
        deny(player, "Impossible de poser une base dans le claim d'une autre équipe")
        return InteractionResult.FAIL
    }

    private fun endServerTick(server: MinecraftServer) {
        BaseUpgradeEffects.tick(server)
        if (PENDING_PLACEMENTS.isNotEmpty()) {
            val ready = PENDING_PLACEMENTS.toList()
            PENDING_PLACEMENTS.clear()
            for (pending in ready) {
                finalizeBasePlacement(server, pending.teamName, pending.leaderUuid, pending.dimension, pending.target)
            }
        }
        if (++verificationTicks >= 20) {
            verificationTicks = 0
            pruneMissingBases(server)
            detectIntruders(server)
        }
    }

    private fun finalizeBasePlacement(
        server: MinecraftServer,
        teamName: String,
        leaderUuid: UUID,
        dimension: String,
        target: BlockPos,
    ) {
        val data = data(teamName)
        val world = world(server, dimension)
        if (world != null && data.base == null && data.leaderUuid == leaderUuid.toString() &&
            isClaimStandard(world.getBlockState(target))
        ) {
            val chunk = ChunkPos.containing(target)
            val claim = BaseClaim(dimension, target.x, target.y, target.z, chunk.x, chunk.z, MIN_CLAIM_RADIUS)
            TEAMS[teamName] = data.copy(base = claim)
            synchronizeStandardAppearance(world, target, MIN_CLAIM_RADIUS)
            VISUALIZED_BASES.add(visualKey(claim))
            save()
            notifyTeam(server, teamName, "§b[Base] §fBase installée : 3×3 chunks protégés. Flèche active.")
            Vocaboom.broadcastTeams(server)
        }
    }

    private fun pruneMissingBases(server: MinecraftServer) {
        var changed = false
        for (entry in TEAMS.entries) {
            val base = entry.value.base ?: continue
            val world = world(server, base.dimension)
            val pos = BlockPos(base.x, base.y, base.z)
            if (world != null && world.isLoaded(pos) && !isClaimStandard(world.getBlockState(pos))) {
                entry.setValue(entry.value.copy(base = null))
                changed = true
            } else if (world != null && world.isLoaded(pos) && VISUALIZED_BASES.add(visualKey(base))) {
                synchronizeStandardAppearance(world, pos, base.radius)
            }
        }
        if (changed) {
            save()
            Vocaboom.broadcastTeams(server)
        }
    }

    private fun detectIntruders(server: MinecraftServer) {
        val now = System.currentTimeMillis()
        for (intruder in server.playerList.players) {
            val claim = claimAt(intruder.level(), intruder.blockPosition()) ?: continue
            val own = intruder.team
            if (own == null || own.name != claim.key) {
                val cooldownKey = "${claim.key}:${intruder.uuid}"
                if (INTRUSION_COOLDOWNS.getOrDefault(cooldownKey, 0L) <= now) {
                    INTRUSION_COOLDOWNS[cooldownKey] = now + 30000L
                    notifyTeam(
                        server,
                        claim.key,
                        "§c[ALERTE BASE] §fIntrusion de ${intruder.gameProfile.name} dans votre claim !",
                    )
                    TeamPingManager.broadcast(
                        claim.key,
                        intruder.gameProfile.name,
                        "INTRUSION",
                        intruder.level(),
                        intruder.blockPosition(),
                        30,
                    )
                }
            }
        }
        INTRUSION_COOLDOWNS.values.removeIf { it + 60000L < now }
    }

    private fun beforeBlockBreak(rawPlayer: Player, world: Level, pos: BlockPos): Boolean {
        val player = rawPlayer as? ServerPlayer ?: return true
        val claim = claimAt(world, pos) ?: return true
        if (!canModify(player, world, pos)) {
            deny(player, "Vous ne pouvez pas casser dans ce claim ennemi")
            return false
        }
        if (isBasePosition(claim.value.base, world, pos) && !player.permissions().hasPermission(Permissions.COMMANDS_GAMEMASTER) && !isLeader(claim.key, player)) {
            deny(player, "Seul le chef peut retirer la bannière de base")
            return false
        }
        return true
    }

    private fun afterBlockBreak(rawPlayer: Player, world: Level, pos: BlockPos, brokenState: BlockState) {
        val server = world.server
        if (world.isClientSide || server == null) {
            return
        }
        var removed = ""
        for (entry in TEAMS.entries) {
            if (isBasePosition(entry.value.base, world, pos)) {
                entry.setValue(entry.value.copy(base = null))
                removed = entry.key
                break
            }
        }
        if (removed.isEmpty()) {
            return
        }
        if (brokenState.`is`(ModContent.CLAIM_STANDARD_BLOCK) && rawPlayer is ServerPlayer) {
            rawPlayer.inventory.placeItemBackInInventory(createBaseStandard(removed), Prediction.SERVER_ONLY)
            rawPlayer.containerMenu.broadcastChanges()
        }
        save()
        notifyTeam(server, removed, "§e[Base] §fBannière retirée : le claim est désactivé.")
        Vocaboom.broadcastTeams(server)
    }

    private fun canModify(player: ServerPlayer, world: Level, pos: BlockPos): Boolean {
        if (player.permissions().hasPermission(Permissions.COMMANDS_GAMEMASTER)) {
            return true
        }
        val claim = claimAt(world, pos) ?: return true
        val team = player.team
        return team != null && team.name == claim.key
    }

    private fun claimAt(world: Level, pos: BlockPos): Map.Entry<String, TeamData>? {
        val dimension = dimension(world)
        val chunk = ChunkPos.containing(pos)
        return TEAMS.entries.firstOrNull { (teamName, data) ->
            val base = data.base
            base != null &&
                world.scoreboard.getPlayerTeam(teamName) != null &&
                base.dimension == dimension &&
                abs(chunk.x - base.chunkX) <= base.radius &&
                abs(chunk.z - base.chunkZ) <= base.radius
        }
    }

    private fun overlappingTeam(ownTeam: String, dimension: String, chunkX: Int, chunkZ: Int, radius: Int): String =
        TEAMS.entries.firstOrNull { (teamName, data) ->
            val base = data.base
            teamName != ownTeam &&
                base != null &&
                base.dimension == dimension &&
                abs(chunkX - base.chunkX) <= radius + base.radius &&
                abs(chunkZ - base.chunkZ) <= radius + base.radius
        }?.key ?: ""

    private fun isBasePosition(base: BaseClaim?, world: Level, pos: BlockPos): Boolean =
        base != null && base.dimension == dimension(world) && base.x == pos.x && base.y == pos.y && base.z == pos.z

    private fun dimension(world: Level): String = world.dimension().identifier().toString()

    private fun isClaimStandard(state: BlockState): Boolean =
        state.`is`(ModContent.CLAIM_STANDARD_BLOCK) || state.block is AbstractBannerBlock

    private fun synchronizeStandardAppearance(world: ServerLevel, pos: BlockPos, radius: Int) {
        val state = world.getBlockState(pos)
        if (state.`is`(ModContent.CLAIM_STANDARD_BLOCK)) {
            val tier = radius.coerceIn(MIN_CLAIM_RADIUS, MAX_CLAIM_RADIUS)
            if (state.getValue(ClaimStandardBlock.TIER) != tier) {
                world.setBlock(pos, state.setValue(ClaimStandardBlock.TIER, tier), Block.UPDATE_ALL)
            }
        } else if (state.block is AbstractBannerBlock) {
            BaseBannerVisuals.applyToPlacedBanner(world, pos, radius)
        }
    }

    private fun visualKey(base: BaseClaim): String = "${base.dimension}:${base.x}:${base.y}:${base.z}:${base.radius}"

    private fun world(server: MinecraftServer, dimension: String): ServerLevel? =
        server.allLevels.firstOrNull { dimension(it) == dimension }

    private fun deny(player: ServerPlayer, reason: String) {
        player.sendOverlayMessage(Component.literal("§c[Claim] §f$reason."))
    }

    fun notifyTeam(server: MinecraftServer, teamName: String, message: String) {
        val team = server.scoreboard.getPlayerTeam(teamName) ?: return
        for (member in team.players) {
            server.playerList.getPlayerByName(member)?.sendSystemMessage(Component.literal(message))
        }
    }

    private fun consume(player: ServerPlayer, item: Item, amount: Int): Boolean {
        val inventory = player.inventory
        var available = 0
        for (slot in 0 until inventory.containerSize) {
            val stack = inventory.getItem(slot)
            if (stack.`is`(item)) {
                available += stack.count
            }
        }
        if (available < amount) {
            return false
        }
        var remaining = amount
        for (slot in 0 until inventory.containerSize) {
            if (remaining <= 0) {
                break
            }
            val stack = inventory.getItem(slot)
            if (stack.`is`(item)) {
                val removed = minOf(remaining, stack.count)
                stack.shrink(removed)
                remaining -= removed
            }
        }
        player.containerMenu.broadcastChanges()
        return true
    }

    private fun data(teamName: String): TeamData = TEAMS[teamName] ?: TeamData("", "", emptySet(), VOICE_OPEN, null)

    private fun normalizeVoiceMode(mode: String?): String {
        val normalized = mode?.uppercase() ?: VOICE_OPEN
        return when (normalized) {
            VOICE_ISOLATED, VOICE_PROXIMITY -> normalized
            else -> VOICE_OPEN
        }
    }

    private fun load(server: MinecraftServer) {
        TEAMS.clear()
        VISUALIZED_BASES.clear()
        val path = server.getWorldPath(LevelResource.ROOT).resolve("vocaboom-teams.json")
        savePath = path
        if (!Files.isRegularFile(path)) {
            return
        }
        try {
            val root = JsonParser.parseString(Files.readString(path, StandardCharsets.UTF_8)).asJsonObject
            val teams = if (root.has("teams")) root.getAsJsonObject("teams") else JsonObject()
            for ((teamName, element) in teams.entrySet()) {
                val teamJson = element.asJsonObject
                val leaderUuid = string(teamJson, "leader_uuid")
                val leaderName = string(teamJson, "leader_name")
                val officers = LinkedHashSet<String>()
                if (teamJson.has("officers") && teamJson.get("officers").isJsonArray) {
                    teamJson.getAsJsonArray("officers").forEach { officers.add(it.asString) }
                }
                val voiceMode =
                    if (teamJson.has("voice_mode")) normalizeVoiceMode(teamJson.get("voice_mode").asString) else VOICE_OPEN
                val base = if (teamJson.has("base") && teamJson.get("base").isJsonObject) {
                    GSON.fromJson(teamJson.get("base"), BaseClaim::class.java)
                } else {
                    null
                }
                TEAMS[teamName] = TeamData(leaderUuid, leaderName, officers.toSet(), voiceMode, base)
            }
        } catch (exception: Exception) {
            Vocaboom.LOGGER.error("Impossible de lire les claims d'équipe, copie gardée dans {}", path.keepBrokenCopy(), exception)
        }
    }

    private fun save() {
        val path = savePath ?: return
        val root = JsonObject()
        root.addProperty("format", 2)
        val teams = JsonObject()
        TEAMS.entries.sortedBy { it.key }.forEach { (teamName, data) ->
            val teamJson = JsonObject()
            teamJson.addProperty("leader_uuid", data.leaderUuid)
            teamJson.addProperty("leader_name", data.leaderName)
            val officers = JsonArray()
            data.officers.sortedWith(String.CASE_INSENSITIVE_ORDER).forEach { officers.add(it) }
            teamJson.add("officers", officers)
            teamJson.addProperty("voice_mode", data.voiceMode)
            if (data.base != null) {
                teamJson.add("base", GSON.toJsonTree(data.base))
            }
            teams.add(teamName, teamJson)
        }
        root.add("teams", teams)
        try {
            path.writeStringAtomically(GSON.toJson(root))
        } catch (exception: IOException) {
            Vocaboom.LOGGER.error("Impossible d'enregistrer les claims d'équipe", exception)
        }
    }

    private fun string(json: JsonObject, key: String): String {
        val value: JsonElement? = json.get(key)
        return if (value != null && !value.isJsonNull) value.asString else ""
    }

    private data class TeamData(
        val leaderUuid: String,
        val leaderName: String,
        val officers: Set<String>,
        val voiceMode: String,
        val base: BaseClaim?,
    )

    private data class PendingPlacement(val teamName: String, val leaderUuid: UUID, val dimension: String, val target: BlockPos)

    data class TeamSnapshot(val leaderName: String, val officers: Set<String>, val voiceMode: String, val base: BaseClaim?)

    @JvmRecord
    data class BaseClaim(
        val dimension: String,
        val x: Int,
        val y: Int,
        val z: Int,
        val chunkX: Int,
        val chunkZ: Int,
        val radius: Int,
    )

    data class UpgradeResult(val success: Boolean, val message: String, val radius: Int)
}
