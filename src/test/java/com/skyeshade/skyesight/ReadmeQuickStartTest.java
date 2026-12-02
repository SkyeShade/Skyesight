package com.skyeshade.skyesight;

import com.skyeshade.skyesight.api.*;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The README quick start, kept compiling. Each method body matches a snippet in README.md; the builders run here,
 * the register calls need a server and are only compiled.
 */
class ReadmeQuickStartTest {
    // A pair.
    static PortalDefinition gardenWindow() {
        UUID id = UUID.fromString("6f1c2a52-8d39-4c1e-9a0e-3b2f7d1c5e00");
        return PortalDefinition.builder(id)
                .endpointA(PortalEndpoint.of("garden", Level.OVERWORLD, new Vec3(100.5, 66.5, 200.5), Direction.NORTH, 2, 3))
                .endpointB(PortalEndpoint.of("cavern", Level.NETHER, new Vec3(12.5, 71.5, 25.5), Direction.SOUTH, 2, 3))
                .build();
    }

    static void registerGardenWindow(MinecraftServer server) {
        SkyesightPortalApi.register(server, gardenWindow());
    }

    // A texture-shaped opening.
    static PortalDefinition ovalWindow(PortalDefinition window) {
        return window.toBuilder()
                .aperture(PortalAperture.texture(ResourceLocation.parse("mymod:block/portal_mask")))
                .build();
    }

    // Floors and ceilings.
    static PortalEndpoint floorEndpoint() {
        return PortalEndpoint.onSurface("blue", Level.OVERWORLD, new Vec3(4.5, 64.01, 7.0),
                Direction.UP, Direction.NORTH, 1, 2);
    }

    // A one-sided window set into a wall.
    static PortalDefinition wallWindow(PortalDefinition window) {
        return window.toBuilder()
                .sides(PortalSidedness.FRONT_ONLY)
                .build();
    }

    // A masked aperture.
    static PortalDefinition roundWindow(PortalDefinition window) {
        return window.toBuilder()
                .aperture(PortalAperture.grid(
                        ".###.",
                        "#####",
                        "#####",
                        "#####",
                        ".###."))
                .build();
    }

    // Entity splicing.
    static PortalDefinition splicingWindow(PortalDefinition window) {
        return window.toBuilder()
                .entitySplicing(true)
                .build();
    }

    // A horizontal region.
    static PortalRegionDefinition netherFloor() {
        var flat = new Quaternionf().rotateX((float) Math.PI / 2);
        return new PortalRegionDefinition(
                ResourceLocation.fromNamespaceAndPath("mymod", "nether_floor"),
                new PortalRegionFrame(Level.OVERWORLD, new Vec3(0, 60, 0), flat),
                new PortalRegionFrame(Level.NETHER, new Vec3(0, 100, 0), new Quaternionf(flat).rotateY((float) Math.PI)),
                PortalRegionShape.rectangle(-64, -64, 64, 64),
                PortalSidedness.BACK_ONLY,
                true,
                64, 8, 4);
    }

    static void registerNetherFloor(MinecraftServer server) {
        SkyesightPortalRegionApi.register(server, netherFloor());
    }

    @Test
    void quickStartDefinitionsAreValid() {
        var window = gardenWindow();
        assertEquals(PortalSidedness.FRONT_ONLY, wallWindow(window).settings().sidednessA());
        assertEquals(3, roundWindow(window).settings().apertureA().rectangles().size());
        assertTrue(splicingWindow(window).settings().entitySplicing());
        assertFalse(window.settings().entitySplicing());
        var floor = netherFloor();
        assertEquals(new Vec3(0, -1, 0).y, floor.source().normal().y, 1e-6);
        assertTrue(floor.containsWorld(new Vec3(10, 60, -10)));
    }
}
