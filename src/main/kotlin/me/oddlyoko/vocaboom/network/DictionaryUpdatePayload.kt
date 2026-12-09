package me.oddlyoko.vocaboom.network

import me.oddlyoko.vocaboom.Vocaboom
import net.minecraft.network.RegistryFriendlyByteBuf
import net.minecraft.network.codec.ByteBufCodecs
import net.minecraft.network.codec.StreamCodec
import net.minecraft.network.protocol.common.custom.CustomPacketPayload
import net.minecraft.resources.Identifier

data class DictionaryUpdatePayload(val json: String) : CustomPacketPayload {
    override fun type(): CustomPacketPayload.Type<out CustomPacketPayload> = ID

    companion object {
        val ID = CustomPacketPayload.Type<DictionaryUpdatePayload>(Identifier.fromNamespaceAndPath(Vocaboom.MOD_ID, "dictionary_update"))
        val CODEC: StreamCodec<RegistryFriendlyByteBuf, DictionaryUpdatePayload> =
            StreamCodec.composite(ByteBufCodecs.STRING_UTF8, DictionaryUpdatePayload::json, ::DictionaryUpdatePayload)
    }
}
