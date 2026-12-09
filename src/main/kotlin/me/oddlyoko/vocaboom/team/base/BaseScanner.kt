package me.oddlyoko.vocaboom.team.base

import me.oddlyoko.vocaboom.content.ModContent
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents
import net.fabricmc.fabric.api.event.player.UseItemCallback
import net.minecraft.ChatFormatting
import net.minecraft.core.BlockPos
import net.minecraft.core.component.DataComponents
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.network.chat.Component
import net.minecraft.server.MinecraftServer
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.sounds.SoundEvents
import net.minecraft.world.Container
import net.minecraft.world.InteractionResultHolder
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.entity.player.Player
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import net.minecraft.world.level.ChunkPos
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.entity.BlockEntity
import net.minecraft.world.phys.AABB
import kotlin.math.atan2
import kotlin.math.sqrt

object BaseScanner {
    private const val MARKER = "vocaboom_base_scanner"
    private const val CHUNK_RADIUS = 3
    private const val TOTAL_CHUNKS = 49
    private const val AUTO_SCAN_TICKS = 40
    private const val MANUAL_COOLDOWN_TICKS = 10
    private val EXTRA_DETECTOR_BLOCKS: Set<Block> = setOf(Blocks.BEACON, Blocks.ENCHANTING_TABLE, Blocks.RESPAWN_ANCHOR)
    private val MODDED_STORAGE_KEYWORDS = setOf(
        "chest", "barrel", "crate", "drawer", "storage", "cabinet", "locker",
        "furnace", "smelter", "machine", "hopper", "tank", "vault",
    )
    private var autoScanTicks = 0

    fun initialize() {
        UseItemCallback.EVENT.register { player, world, hand ->
            val stack = player.getItemInHand(hand)
            if (!world.isClientSide && player is ServerPlayer && isScanner(stack)) {
                scan(player, true)
                InteractionResultHolder.success(stack)
            } else {
                InteractionResultHolder.pass(stack)
            }
        }
        ServerTickEvents.END_SERVER_TICK.register(::automaticScan)
    }

    private fun isScanner(stack: ItemStack): Boolean {
        if (stack.`is`(ModContent.UNCLAIM_FINDER_ITEM)) {
            return true
        }
        if (!stack.`is`(Items.RECOVERY_COMPASS)) {
            return false
        }
        val data = stack.get(DataComponents.CUSTOM_DATA)
        return data != null && data.contains(MARKER) && data.unsafe.getBoolean(MARKER)
    }

    private fun automaticScan(server: MinecraftServer) {
        if (++autoScanTicks >= AUTO_SCAN_TICKS) {
            autoScanTicks = 0
            for (player in server.playerList.players) {
                if (!player.isSpectator && heldScanner(player) != null) {
                    scan(player, false)
                }
            }
        }
    }

    private fun heldScanner(player: ServerPlayer): ItemStack? {
        val main = player.mainHandItem
        if (isScanner(main)) {
            return main
        }
        val off = player.offhandItem
        return if (isScanner(off)) off else null
    }

    private fun scan(player: ServerPlayer, manual: Boolean) {
        val stack = heldScanner(player) ?: return
        if (manual && player.cooldowns.isOnCooldown(stack.item)) {
            return
        }
        if (manual) {
            player.cooldowns.addCooldown(stack.item, MANUAL_COOLDOWN_TICKS)
        }
        val result = measure(player)
        player.displayClientMessage(result.message, true)
        if (manual) {
            val pitch = 0.8f + minOf(0.8f, result.percentage / 100.0f)
            player.playSound(SoundEvents.AMETHYST_BLOCK_RESONATE, 0.9f, pitch)
        }
    }

    private fun measure(player: ServerPlayer): ScanResult {
        val world = player.serverLevel()
        val originChunk = player.chunkPosition()
        val signals = HashMap<ChunkPos, MutableSignal>()
        var loadedChunks = 0
        for (chunkX in originChunk.x - CHUNK_RADIUS..originChunk.x + CHUNK_RADIUS) {
            for (chunkZ in originChunk.z - CHUNK_RADIUS..originChunk.z + CHUNK_RADIUS) {
                val chunk = world.chunkSource.getChunkNow(chunkX, chunkZ) ?: continue
                loadedChunks++
                val chunkPos = ChunkPos(chunkX, chunkZ)
                if (isClaimed(world, chunkPos, player.blockY)) {
                    continue
                }
                val signal = signals.computeIfAbsent(chunkPos) { MutableSignal() }
                for (blockEntity in chunk.blockEntities.values) {
                    if (isDetectorTarget(blockEntity)) {
                        signal.addTarget(blockEntity.blockPos)
                    }
                }
            }
        }
        addEntityDensity(player, world, originChunk, signals)
        val detectedBlocks = signals.values.sumOf { it.targets }
        val entities = signals.values.sumOf { it.entities }
        val percentage = minOf(100, detectedBlocks)
        val strongest = signals.entries.filter { it.value.targets > 0 }.maxByOrNull { it.value.targets }
        if (strongest == null) {
            val message = Component.literal("◆ ").withStyle(ChatFormatting.DARK_PURPLE)
                .append(Component.literal("UNCLAIM FINDER ").withStyle(ChatFormatting.LIGHT_PURPLE, ChatFormatting.BOLD))
                .append(Component.literal("0% ").withStyle(ChatFormatting.GRAY, ChatFormatting.BOLD))
                .append(
                    Component.literal("│ aucun stockage détecté │ zone $loadedChunks/$TOTAL_CHUNKS")
                        .withStyle(ChatFormatting.DARK_GRAY),
                )
            return ScanResult(0, message)
        }
        val signal = strongest.value
        val targetX = signal.averageX(strongest.key)
        val targetY = signal.averageY(player.y)
        val targetZ = signal.averageZ(strongest.key)
        val dx = targetX - player.x
        val dy = targetY - player.y
        val dz = targetZ - player.z
        val distance = Math.round(sqrt(dx * dx + dy * dy + dz * dz)).toInt()
        val direction = direction(dx, dy, dz)
        val percentageColor = when {
            percentage >= 30 -> ChatFormatting.RED
            percentage >= 15 -> ChatFormatting.GOLD
            percentage >= 5 -> ChatFormatting.YELLOW
            else -> ChatFormatting.GREEN
        }
        val message = Component.literal("◆ ").withStyle(ChatFormatting.DARK_PURPLE)
            .append(Component.literal("UNCLAIM FINDER ").withStyle(ChatFormatting.AQUA, ChatFormatting.BOLD))
            .append(Component.literal("$percentage% ").withStyle(percentageColor, ChatFormatting.BOLD))
            .append(
                Component.literal(
                    "│ $direction · ~$distance m │ blocs $detectedBlocks · entités $entities │ zone $loadedChunks/$TOTAL_CHUNKS",
                ).withStyle(ChatFormatting.GRAY),
            )
        return ScanResult(percentage, message)
    }

    private fun isClaimed(world: ServerLevel, chunk: ChunkPos, sampleY: Int): Boolean {
        val sample = BlockPos(chunk.minBlockX + 8, sampleY, chunk.minBlockZ + 8)
        return TeamClaimManager.claimTeamAt(world, sample).isNotEmpty()
    }

    private fun isDetectorTarget(blockEntity: BlockEntity): Boolean {
        val state = blockEntity.blockState
        if (state.`is`(Blocks.ENDER_CHEST) || state.`is`(ModContent.CLAIM_STANDARD_BLOCK)) {
            return false
        }
        if (blockEntity is Container || state.block in EXTRA_DETECTOR_BLOCKS) {
            return true
        }
        val path = BuiltInRegistries.BLOCK.getKey(state.block).path.lowercase()
        return MODDED_STORAGE_KEYWORDS.any { path.contains(it) }
    }

    private fun addEntityDensity(
        player: ServerPlayer,
        world: ServerLevel,
        origin: ChunkPos,
        signals: MutableMap<ChunkPos, MutableSignal>,
    ) {
        val minX = (origin.x - CHUNK_RADIUS) shl 4
        val minZ = (origin.z - CHUNK_RADIUS) shl 4
        val maxX = (origin.x + CHUNK_RADIUS + 1) shl 4
        val maxZ = (origin.z + CHUNK_RADIUS + 1) shl 4
        val box = AABB(
            minX.toDouble(),
            world.minBuildHeight.toDouble(),
            minZ.toDouble(),
            maxX.toDouble(),
            world.maxBuildHeight.toDouble(),
            maxZ.toDouble(),
        )
        for (entity in world.getEntities(player, box) { it is LivingEntity && it !is Player }) {
            val chunk = entity.chunkPosition()
            if (world.chunkSource.hasChunk(chunk.x, chunk.z) && !isClaimed(world, chunk, entity.blockY)) {
                signals.computeIfAbsent(chunk) { MutableSignal() }.addEntity()
            }
        }
    }

    private fun direction(dx: Double, dy: Double, dz: Double): String {
        val horizontal = sqrt(dx * dx + dz * dz)
        val vertical = if (dy > 14.0) " ↑" else if (dy < -14.0) " ↓" else ""
        if (horizontal < 6.0) {
            return if (dy >= 0.0) "AU-DESSUS ↑" else "EN DESSOUS ↓"
        }
        val degrees = (Math.toDegrees(atan2(dz, dx)) + 360.0) % 360.0
        val horizontalDirection = when {
            degrees >= 337.5 || degrees < 22.5 -> "EST"
            degrees < 67.5 -> "SUD-EST"
            degrees < 112.5 -> "SUD"
            degrees < 157.5 -> "SUD-OUEST"
            degrees < 202.5 -> "OUEST"
            degrees < 247.5 -> "NORD-OUEST"
            degrees < 292.5 -> "NORD"
            else -> "NORD-EST"
        }
        return "$horizontalDirection$vertical"
    }

    private class MutableSignal {
        var targets = 0
        var entities = 0
        private var targetX = 0L
        private var targetY = 0L
        private var targetZ = 0L

        fun addTarget(pos: BlockPos) {
            targets++
            targetX += pos.x
            targetY += pos.y
            targetZ += pos.z
        }

        fun addEntity() {
            entities++
        }

        fun averageX(chunk: ChunkPos): Double =
            if (targets == 0) chunk.minBlockX + 8.0 else targetX.toDouble() / targets

        fun averageY(fallback: Double): Double = if (targets == 0) fallback else targetY.toDouble() / targets

        fun averageZ(chunk: ChunkPos): Double =
            if (targets == 0) chunk.minBlockZ + 8.0 else targetZ.toDouble() / targets
    }

    private data class ScanResult(val percentage: Int, val message: Component)
}
