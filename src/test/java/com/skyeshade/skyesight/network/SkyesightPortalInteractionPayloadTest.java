package com.skyeshade.skyesight.network;

import io.netty.buffer.Unpooled;
import net.minecraft.core.BlockPos;
import net.minecraft.core.RegistryAccess;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class SkyesightPortalInteractionPayloadTest {
    @Test void intentRoundTripsWithAndWithoutPredictedBlock() {
        var portal = ResourceLocation.parse("skyesight:pair/example_a");
        for (var action : SkyesightPortalInteractionPayload.Action.values()) {
            var bare = new SkyesightPortalInteractionPayload(portal, 12, 900, action);
            assertEquals(bare, roundTrip(bare));
            var withBlock = new SkyesightPortalInteractionPayload(portal, 12, 901, action, new BlockPos(-4, 70, 1200));
            assertEquals(withBlock, roundTrip(withBlock));
        }
    }
    private static SkyesightPortalInteractionPayload roundTrip(SkyesightPortalInteractionPayload value) {
        var buffer = new RegistryFriendlyByteBuf(Unpooled.buffer(), RegistryAccess.EMPTY);
        try {
            SkyesightPortalInteractionPayload.STREAM_CODEC.encode(buffer, value);
            var result = SkyesightPortalInteractionPayload.STREAM_CODEC.decode(buffer);
            assertEquals(0, buffer.readableBytes());
            return result;
        } finally { buffer.release(); }
    }
}
