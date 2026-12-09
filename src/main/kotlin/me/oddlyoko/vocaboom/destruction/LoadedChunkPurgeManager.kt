package me.oddlyoko.vocaboom.destruction

import me.oddlyoko.vocaboom.network.ManagerSettingsPayload
import me.oddlyoko.vocaboom.team.base.TeamClaimManager
import net.minecraft.core.BlockPos
import net.minecraft.server.MinecraftServer
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.Container
import net.minecraft.world.Containers
import net.minecraft.world.level.ChunkPos
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.chunk.LevelChunk
import net.minecraft.world.level.chunk.status.ChunkStatus
import java.util.ArrayDeque
import java.util.Queue
import java.util.UUID

object LoadedChunkPurgeManager {
    private const val SCAN_BUDGET_PER_TICK = 65536
    private const val REMOVAL_BUDGET_PER_TICK = 2048
    private const val MAX_CHUNKS_PER_JOB = 256
    private val JOBS = HashMap<MinecraftServer, Queue<PurgeJob>>()

    /**
     * Queues the removal of [blocks] in the loaded chunks around the speaker, or around every online player when
     * [allPlayers] is set. Containers spill their contents on the ground when [dropContents] is set, otherwise the
     * contents are destroyed with the block. A purge already queued for the same blocks and the same scope is not queued twice.
     */
    fun schedule(server: MinecraftServer, initiator: ServerPlayer, blocks: Set<Block>, chunkRadius: Int, allPlayers: Boolean, dropContents: Boolean) {
        val jobs = JOBS.getOrPut(server) { ArrayDeque() }
        val scope = if (allPlayers) null else initiator.uuid
        if (jobs.any { it.blocks == blocks && it.scope == scope }) {
            return
        }
        val players = if (allPlayers) server.playerList.players.sortedBy { if (it.uuid == initiator.uuid) 0 else 1 } else listOf(initiator)
        val chunks = loadedChunksAround(players, chunkRadius)
        if (chunks.isNotEmpty()) {
            jobs.add(PurgeJob(initiator.uuid, scope, blocks.toSet(), chunks, dropContents))
        }
    }

    /** Drops pending purges, which hold the stopping server and its worlds. */
    fun serverStopping(server: MinecraftServer) {
        JOBS.remove(server)
    }

    fun tick(server: MinecraftServer) {
        val jobs = JOBS[server]
        if (jobs.isNullOrEmpty()) {
            return
        }
        val job = jobs.peek()
        job.processTick()
        if (job.finished()) {
            jobs.remove()
        }
        if (jobs.isEmpty()) {
            JOBS.remove(server)
        }
    }

    /** Closest chunks first, round-robin over [players], capped at [MAX_CHUNKS_PER_JOB]; unloaded chunks are skipped. */
    private fun loadedChunksAround(players: List<ServerPlayer>, requestedRadius: Int): List<LoadedChunk> {
        val radius = requestedRadius.coerceIn(ManagerSettingsPayload.CHUNK_RADIUS_RANGE)
        val result = ArrayList<LoadedChunk>()
        val positions = HashSet<ChunkKey>()
        val offsets = ArrayList<ChunkOffset>()
        for (dz in -radius..radius) {
            for (dx in -radius..radius) {
                offsets.add(ChunkOffset(dx, dz))
            }
        }
        offsets.sortBy { it.distanceSquared() }
        for (offset in offsets) {
            for (player in players) {
                val world = player.level()
                val center = player.chunkPosition()
                val position = ChunkPos(center.x + offset.x, center.z + offset.z)
                if (positions.add(ChunkKey(world, position.x, position.z))) {
                    val chunk = world.chunkSource.getChunk(position.x, position.z, ChunkStatus.FULL, false)
                    if (chunk is LevelChunk) {
                        result.add(LoadedChunk(world, chunk))
                        if (result.size >= MAX_CHUNKS_PER_JOB) {
                            return result
                        }
                    }
                }
            }
        }
        return result
    }

    private data class LoadedChunk(val world: ServerLevel, val chunk: LevelChunk)

    private data class ChunkKey(val world: ServerLevel, val x: Int, val z: Int)

    private data class ChunkOffset(val x: Int, val z: Int) {
        fun distanceSquared(): Int = x * x + z * z
    }

    private class PurgeJob(
        private val initiatorUuid: UUID,
        val scope: UUID?,
        val blocks: Set<Block>,
        private val chunks: List<LoadedChunk>,
        private val dropContents: Boolean,
    ) {
        private val cursor = BlockPos.MutableBlockPos()
        private var chunkIndex = 0
        private var localX = 0
        private var localZ = 0
        private var y = chunks.first().world.minY

        fun processTick() {
            var scannedThisTick = 0
            var removedThisTick = 0
            while (!finished() && scannedThisTick < SCAN_BUDGET_PER_TICK && removedThisTick < REMOVAL_BUDGET_PER_TICK) {
                val loaded = chunks[chunkIndex]
                val blockX = loaded.chunk.pos.minBlockX + localX
                val blockZ = loaded.chunk.pos.minBlockZ + localZ
                cursor.set(blockX, y, blockZ)
                advance(loaded.world)
                scannedThisTick++
                if (loaded.chunk.getBlockState(cursor).block !in blocks) {
                    continue
                }
                val initiator = loaded.world.server.playerList.getPlayer(initiatorUuid)
                if (initiator == null) {
                    if (TeamClaimManager.claimTeamAt(loaded.world, cursor).isNotEmpty()) {
                        continue
                    }
                } else if (!TeamClaimManager.canVoiceDestroy(initiator, loaded.world, cursor)) {
                    continue
                }
                val blockEntity = loaded.world.getBlockEntity(cursor)
                if (blockEntity is Container) {
                    if (dropContents) {
                        Containers.dropContents(loaded.world, cursor, blockEntity)
                    }
                    blockEntity.clearContent()
                    blockEntity.setChanged()
                }
                if (loaded.world.setBlock(cursor, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS or Block.UPDATE_KNOWN_SHAPE or Block.UPDATE_SUPPRESS_DROPS)) {
                    removedThisTick++
                }
            }
        }

        private fun advance(world: ServerLevel) {
            localX++
            if (localX >= 16) {
                localX = 0
                localZ++
                if (localZ >= 16) {
                    localZ = 0
                    y++
                    if (y > world.maxY) {
                        chunkIndex++
                        if (!finished()) {
                            y = chunks[chunkIndex].world.minY
                        }
                    }
                }
            }
        }

        fun finished(): Boolean = chunkIndex >= chunks.size
    }
}
