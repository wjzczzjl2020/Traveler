package com.traveler.network;

import com.traveler.TravelerMod;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

public record CommandScepterModePayload(int direction) implements CustomPacketPayload {
    public static final Type<CommandScepterModePayload> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(TravelerMod.MOD_ID, "command_scepter_mode"));
    public static final StreamCodec<RegistryFriendlyByteBuf, CommandScepterModePayload> STREAM_CODEC =
            StreamCodec.composite(ByteBufCodecs.VAR_INT, CommandScepterModePayload::direction,
                    CommandScepterModePayload::new);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
