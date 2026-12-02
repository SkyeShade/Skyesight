package com.skyeshade.skyesight.network;

import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/**
 * A block the receiving player broke through a portal into their own dimension. Their client skipped its own break
 * prediction, so it plays vanilla's break burst from this, at the real block.
 */
public record SkyesightPortalBreakPayload(BlockPos pos, int stateId) implements CustomPacketPayload {
    public static final Type<SkyesightPortalBreakPayload> TYPE = new Type<>(ResourceLocation.parse("skyesight:portal_break"));
    public static final StreamCodec<RegistryFriendlyByteBuf, SkyesightPortalBreakPayload> STREAM_CODEC = StreamCodec.of(
            (b, p) -> {
                b.writeBlockPos(p.pos);
                b.writeVarInt(p.stateId);
            },
            b -> new SkyesightPortalBreakPayload(b.readBlockPos(), b.readVarInt()));

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
