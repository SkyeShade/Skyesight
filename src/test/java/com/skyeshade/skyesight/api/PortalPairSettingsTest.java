package com.skyeshade.skyesight.api;

import com.skyeshade.skyesight.network.SkyesightPortalPairPayload;
import io.netty.buffer.Unpooled;
import net.minecraft.core.*;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.*;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class PortalPairSettingsTest {
    @Test
    void rectangleDecompositionPreservesSteppedOpeningWithoutPerCellDraws() {
        var shape = PortalAperture.grid(".###.", "#####", "#####", "#####", ".###.");
        assertEquals(3, shape.rectangles().size());
        assertEquals(21.0 / 25, shape.rectangles().stream().mapToDouble(r -> (r.right() - r.left()) * (r.bottom() - r.top())).sum(), 1e-9);
        assertEquals(1, PortalAperture.grid("###", "###", "###").rectangles().size());
    }

    @Test
    void fullDefinitionSurvivesNetwork() {
        var shape = PortalAperture.grid(".###.", "#####", "#####", "#####", ".###.");
        var a = PortalEndpoint.of("a", Level.OVERWORLD, new Vec3(13, 81, -9), Direction.EAST, 5, 5);
        var b = PortalEndpoint.of("b", Level.NETHER, new Vec3(1000, 70, 4), Direction.NORTH, 5, 5);
        var settings = PortalPairSettings.defaults().withApertures(shape, shape)
                .withSides(PortalSidedness.BACK_ONLY, PortalSidedness.FRONT_ONLY)
                .withDirectionality(PortalDirectionality.A_TO_B).withEntitySplicing(true);
        var p = SkyesightPortalPairPayload.define(UUID.randomUUID(), 47, a, b, settings);
        var buf = new RegistryFriendlyByteBuf(Unpooled.buffer(), RegistryAccess.EMPTY);
        try {
            SkyesightPortalPairPayload.STREAM_CODEC.encode(buf, p);
            assertEquals(p, SkyesightPortalPairPayload.STREAM_CODEC.decode(buf));
            assertEquals(0, buf.readableBytes());
        } finally {
            buf.release();
        }
    }

    @Test
    void closedCellsAreNotOpen() {
        var shape = PortalAperture.grid("###", "#.#", "###");
        var e = PortalEndpoint.of("e", Level.OVERWORLD, Vec3.ZERO, Direction.SOUTH, 3, 3);
        assertFalse(shape.contains(e, Vec3.ZERO));
        assertTrue(shape.contains(e, new Vec3(-1.2, 1.2, 0)));
    }
}
