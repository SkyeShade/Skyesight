package com.skyeshade.skyesight.network;

import com.skyeshade.skyesight.api.PortalAperture;
import com.skyeshade.skyesight.api.PortalEndpoint;
import com.skyeshade.skyesight.api.PortalPairSettings;
import io.netty.buffer.Unpooled;
import net.minecraft.core.Direction;
import net.minecraft.core.RegistryAccess;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;

class SkyesightPortalPairPayloadTest {
    @Test void definitionCarriesBothDimensionsAndEndpointBases() {
        UUID owner = UUID.randomUUID();
        var a = PortalEndpoint.of("pair", Level.OVERWORLD, new Vec3(.5, 102.5, .5), Direction.NORTH, 2, 3);
        var b = PortalEndpoint.of("pair", Level.NETHER, new Vec3(1200.5, 102.5, .5), Direction.WEST, 2, 3);
        var packet = SkyesightPortalPairPayload.define(owner, 41, a, b, PortalPairSettings.defaults());
        assertEquals(packet, roundTrip(packet));
    }
    @Test void textureApertureAndSurfaceRotationSurviveTheWire() {
        var floor = PortalEndpoint.onSurface("blue", Level.OVERWORLD, new Vec3(.5, 64.01, 1), Direction.UP, Direction.SOUTH, 1, 2);
        var wall = PortalEndpoint.onSurface("orange", Level.END, new Vec3(9, 70, .5), Direction.WEST, Direction.UP, 1, 2);
        var settings = PortalPairSettings.defaults().withApertures(
                PortalAperture.texture(ResourceLocation.parse("aperture_innovations:block/portal/mask")),
                PortalAperture.grid(".#.", "###").withTexture(ResourceLocation.parse("mymod:textures/mask.png")));
        var packet = SkyesightPortalPairPayload.define(UUID.randomUUID(), 3, floor, wall, settings);
        assertEquals(packet, roundTrip(packet));
    }
    @Test void removalCarriesOnlyOwnerAndRevision() {
        var packet = SkyesightPortalPairPayload.remove(UUID.randomUUID(), 82);
        assertEquals(packet, roundTrip(packet));
    }
    private static SkyesightPortalPairPayload roundTrip(SkyesightPortalPairPayload value) {
        var buffer = new RegistryFriendlyByteBuf(Unpooled.buffer(), RegistryAccess.EMPTY);
        try {
            SkyesightPortalPairPayload.STREAM_CODEC.encode(buffer, value);
            var result = SkyesightPortalPairPayload.STREAM_CODEC.decode(buffer);
            assertEquals(0, buffer.readableBytes());
            return result;
        } finally { buffer.release(); }
    }
}
