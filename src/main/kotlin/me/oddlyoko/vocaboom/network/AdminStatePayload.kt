package me.oddlyoko.vocaboom.network

import me.oddlyoko.vocaboom.Vocaboom
import net.minecraft.network.RegistryFriendlyByteBuf
import net.minecraft.network.codec.ByteBufCodecs
import net.minecraft.network.codec.StreamCodec
import net.minecraft.network.protocol.common.custom.CustomPacketPayload
import net.minecraft.resources.ResourceLocation

data class AdminStatePayload(val canManage: Boolean) : CustomPacketPayload {
    override fun type(): CustomPacketPayload.Type<out CustomPacketPayload> = ID

    companion object {
        val ID = CustomPacketPayload.Type<AdminStatePayload>(ResourceLocation.fromNamespaceAndPath(Vocaboom.MOD_ID, "admin_state"))
        val CODEC: StreamCodec<RegistryFriendlyByteBuf, AdminStatePayload> =
            StreamCodec.composite(ByteBufCodecs.BOOL, AdminStatePayload::canManage, ::AdminStatePayload)
    }
}
