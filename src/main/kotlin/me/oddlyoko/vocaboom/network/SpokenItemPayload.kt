package me.oddlyoko.vocaboom.network

import me.oddlyoko.vocaboom.Vocaboom
import net.minecraft.network.RegistryFriendlyByteBuf
import net.minecraft.network.codec.ByteBufCodecs
import net.minecraft.network.codec.StreamCodec
import net.minecraft.network.protocol.common.custom.CustomPacketPayload
import net.minecraft.resources.ResourceLocation

data class SpokenItemPayload(val targetType: String, val targetId: String) : CustomPacketPayload {
    override fun type(): CustomPacketPayload.Type<out CustomPacketPayload> = ID

    companion object {
        val ID = CustomPacketPayload.Type<SpokenItemPayload>(ResourceLocation.fromNamespaceAndPath(Vocaboom.MOD_ID, "spoken_item"))
        val CODEC: StreamCodec<RegistryFriendlyByteBuf, SpokenItemPayload> =
            StreamCodec.composite(
                ByteBufCodecs.STRING_UTF8, SpokenItemPayload::targetType,
                ByteBufCodecs.STRING_UTF8, SpokenItemPayload::targetId,
                ::SpokenItemPayload,
            )
    }
}
