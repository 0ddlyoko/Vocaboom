package me.oddlyoko.vocaboom.network

import me.oddlyoko.vocaboom.Vocaboom
import net.minecraft.network.RegistryFriendlyByteBuf
import net.minecraft.network.codec.ByteBufCodecs
import net.minecraft.network.codec.StreamCodec
import net.minecraft.network.protocol.common.custom.CustomPacketPayload
import net.minecraft.resources.ResourceLocation

data class MicrophoneStatusPayload(val active: Boolean, val noMicrophone: Boolean) : CustomPacketPayload {
    override fun type(): CustomPacketPayload.Type<out CustomPacketPayload> = ID

    companion object {
        val ID = CustomPacketPayload.Type<MicrophoneStatusPayload>(ResourceLocation.fromNamespaceAndPath(Vocaboom.MOD_ID, "microphone_status"))
        val CODEC: StreamCodec<RegistryFriendlyByteBuf, MicrophoneStatusPayload> =
            StreamCodec.composite(
                ByteBufCodecs.BOOL, MicrophoneStatusPayload::active,
                ByteBufCodecs.BOOL, MicrophoneStatusPayload::noMicrophone,
                ::MicrophoneStatusPayload,
            )
    }
}
