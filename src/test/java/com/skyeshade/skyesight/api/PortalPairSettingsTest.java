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
                .withDirectionality(PortalDirectionality.A_TO_B).withEntitySplicing(true)
                .withInteraction(PortalInteraction.ENTITIES);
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
    void interactionIsOffUnlessAsked() {
        assertEquals(PortalInteraction.NONE, PortalPairSettings.defaults().interaction());
        var a = PortalEndpoint.of("a", Level.OVERWORLD, Vec3.ZERO, Direction.SOUTH, 2, 3);
        var b = PortalEndpoint.of("b", Level.OVERWORLD, new Vec3(0, 0, 20), Direction.SOUTH, 2, 3);
        assertEquals(PortalInteraction.NONE, PortalDefinition.builder(UUID.randomUUID()).endpointA(a).endpointB(b)
                .build().settings().interaction());
        var full = PortalDefinition.builder(UUID.randomUUID()).endpointA(a).endpointB(b)
                .interaction(PortalInteraction.FULL).entitySplicing(true).build().settings();
        assertEquals(PortalInteraction.FULL, full.interaction());
        assertEquals(PortalInteraction.FULL,
                full.withEntitySplicing(false).withSides(PortalSidedness.FRONT_ONLY, PortalSidedness.BOTH).interaction());
        for (var level : PortalInteraction.values()) {
            var p = SkyesightPortalPairPayload.define(UUID.randomUUID(), 3, a, b, PortalPairSettings.defaults().withInteraction(level));
            var buf = new RegistryFriendlyByteBuf(Unpooled.buffer(), RegistryAccess.EMPTY);
            try {
                SkyesightPortalPairPayload.STREAM_CODEC.encode(buf, p);
                assertEquals(p, SkyesightPortalPairPayload.STREAM_CODEC.decode(buf));
                assertEquals(0, buf.readableBytes());
            } finally {
                buf.release();
            }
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
