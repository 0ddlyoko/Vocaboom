package me.oddlyoko.vocaboom.network

import me.oddlyoko.vocaboom.Vocaboom
import net.minecraft.network.RegistryFriendlyByteBuf
import net.minecraft.network.codec.ByteBufCodecs
import net.minecraft.network.codec.StreamCodec
import net.minecraft.network.protocol.common.custom.CustomPacketPayload
import net.minecraft.resources.Identifier

data class ManagerSettingsPayload(
    val entityRadius: Int,
    val hostileSpawnCount: Int,
    val chunkRadius: Int,
    val flags: Int,
) : CustomPacketPayload {
    fun enabled(flag: Int): Boolean = (flags and flag) != 0

    override fun type(): CustomPacketPayload.Type<out CustomPacketPayload> = ID

    companion object {
        const val BLOCKS = 1
        const val INVENTORIES = 2
        const val GROUND_ITEMS = 4
        const val PASSIVE_ENTITIES = 8
        const val HOSTILE_ENTITIES = 16
        const val MICROPHONE_ENFORCEMENT = 32
        const val ALL_PLAYERS = 64
        const val DROP_CONTENTS = 128
        const val ALL_FLAGS = 255
        const val DEFAULT_FLAGS = ALL_FLAGS and ALL_PLAYERS.inv()

        // Accepted values, shared by the server config and the manager screen.
        val ENTITY_RADIUS_RANGE = 4..128
        val HOSTILE_SPAWN_RANGE = 1..20
        val CHUNK_RADIUS_RANGE = 0..6
        val DEFAULTS = ManagerSettingsPayload(32, 5, 2, DEFAULT_FLAGS)
        val ID = CustomPacketPayload.Type<ManagerSettingsPayload>(Identifier.fromNamespaceAndPath(Vocaboom.MOD_ID, "manager_settings"))
        val CODEC: StreamCodec<RegistryFriendlyByteBuf, ManagerSettingsPayload> =
            StreamCodec.composite(
                ByteBufCodecs.INT, ManagerSettingsPayload::entityRadius,
                ByteBufCodecs.INT, ManagerSettingsPayload::hostileSpawnCount,
                ByteBufCodecs.INT, ManagerSettingsPayload::chunkRadius,
                ByteBufCodecs.INT, ManagerSettingsPayload::flags,
                ::ManagerSettingsPayload,
            )
    }
}
