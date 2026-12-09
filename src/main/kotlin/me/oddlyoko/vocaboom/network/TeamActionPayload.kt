package me.oddlyoko.vocaboom.network

import me.oddlyoko.vocaboom.Vocaboom
import net.minecraft.network.RegistryFriendlyByteBuf
import net.minecraft.network.codec.ByteBufCodecs
import net.minecraft.network.codec.StreamCodec
import net.minecraft.network.protocol.common.custom.CustomPacketPayload
import net.minecraft.resources.ResourceLocation

data class TeamActionPayload(val action: String, val team: String, val player: String) : CustomPacketPayload {
    override fun type(): CustomPacketPayload.Type<out CustomPacketPayload> = ID

    companion object {
        val ID = CustomPacketPayload.Type<TeamActionPayload>(ResourceLocation.fromNamespaceAndPath(Vocaboom.MOD_ID, "team_action"))
        val CODEC: StreamCodec<RegistryFriendlyByteBuf, TeamActionPayload> =
            StreamCodec.composite(
                ByteBufCodecs.STRING_UTF8, TeamActionPayload::action,
                ByteBufCodecs.STRING_UTF8, TeamActionPayload::team,
                ByteBufCodecs.STRING_UTF8, TeamActionPayload::player,
                ::TeamActionPayload,
            )
    }
}
