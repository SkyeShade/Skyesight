package com.skyeshade.skyesight.network;

import com.skyeshade.skyesight.api.PortalAperture;
import com.skyeshade.skyesight.api.PortalPairSettings;
import io.netty.buffer.Unpooled;
import net.minecraft.core.RegistryAccess;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class PortalPairWireTextureTest {
    @Test void textureAperturesSurviveTheWire() {
        var settings = PortalPairSettings.defaults().withApertures(
                PortalAperture.texture(ResourceLocation.parse("aperture_innovations:skyesight_mask/primary/a/b")),
                PortalAperture.grid(".#.", "###").withTexture(ResourceLocation.parse("mymod:textures/mask.png")));
        var buffer = new RegistryFriendlyByteBuf(Unpooled.buffer(), RegistryAccess.EMPTY);
        try {
            PortalPairWire.write(buffer, settings);
            assertEquals(settings, PortalPairWire.read(buffer));
            assertEquals(0, buffer.readableBytes());
        } finally { buffer.release(); }
    }
}
