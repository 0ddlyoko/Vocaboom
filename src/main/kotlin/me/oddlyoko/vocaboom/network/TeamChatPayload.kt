package me.oddlyoko.vocaboom.network

import me.oddlyoko.vocaboom.Vocaboom
import net.minecraft.network.RegistryFriendlyByteBuf
import net.minecraft.network.codec.ByteBufCodecs
import net.minecraft.network.codec.StreamCodec
import net.minecraft.network.protocol.common.custom.CustomPacketPayload
import net.minecraft.resources.ResourceLocation

data class TeamChatPayload(val sender: String, val message: String) : CustomPacketPayload {
    override fun type(): CustomPacketPayload.Type<out CustomPacketPayload> = ID

    companion object {
        val ID = CustomPacketPayload.Type<TeamChatPayload>(ResourceLocation.fromNamespaceAndPath(Vocaboom.MOD_ID, "team_chat"))
        val CODEC: StreamCodec<RegistryFriendlyByteBuf, TeamChatPayload> =
            StreamCodec.composite(
                ByteBufCodecs.STRING_UTF8, TeamChatPayload::sender,
                ByteBufCodecs.STRING_UTF8, TeamChatPayload::message,
                ::TeamChatPayload,
            )
    }
}
