package me.oddlyoko.vocaboom.network

import me.oddlyoko.vocaboom.Vocaboom
import net.minecraft.network.RegistryFriendlyByteBuf
import net.minecraft.network.codec.ByteBufCodecs
import net.minecraft.network.codec.StreamCodec
import net.minecraft.network.protocol.common.custom.CustomPacketPayload
import net.minecraft.resources.ResourceLocation

data class TeamStatePayload(val json: String) : CustomPacketPayload {
    override fun type(): CustomPacketPayload.Type<out CustomPacketPayload> = ID

    companion object {
        val ID = CustomPacketPayload.Type<TeamStatePayload>(ResourceLocation.fromNamespaceAndPath(Vocaboom.MOD_ID, "team_state"))
        val CODEC: StreamCodec<RegistryFriendlyByteBuf, TeamStatePayload> =
            StreamCodec.composite(ByteBufCodecs.STRING_UTF8, TeamStatePayload::json, ::TeamStatePayload)
    }
}
