package com.skyeshade.skyesight.client.render.entity;

import com.mojang.blaze3d.vertex.PoseStack;
import com.skyeshade.skyesight.api.PortalBehavior;
import com.skyeshade.skyesight.api.PortalRegionDefinition;
import com.skyeshade.skyesight.api.PortalRegionFrame;
import com.skyeshade.skyesight.api.PortalRegionShape;
import com.skyeshade.skyesight.api.PortalSidedness;
import com.skyeshade.skyesight.api.SkyesightPortalRaycast;
import com.skyeshade.skyesight.network.SkyesightPortalRegionPayload;
import com.skyeshade.skyesight.portal.PortalRegionAperture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;
import org.joml.Vector4f;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * A horizontal PortalRegion must feed the finite-portal entity slicing path the same way a finite aperture
 * does. Its endpoint is only a 64x64 stand-in centred on the region origin, so anything that reads
 * width/height instead of the strip set silently mis-clips entities far along the plane.
 */
class PortalRegionEntitySplicingTest {
    private static final double PLANE_Y = -64;

    /** U = world X, V = world Z, normal = -Y: the canonical horizontal region frame. */
    private static PortalRegionDefinition region(List<PortalRegionShape.Strip> strips) {
        var rotation = new Quaternionf().rotateX((float) Math.PI / 2);
        return new PortalRegionDefinition(ResourceLocation.parse("test:slice"),
                new PortalRegionFrame(Level.OVERWORLD, new Vec3(0, PLANE_Y, 0), rotation),
                new PortalRegionFrame(Level.NETHER, new Vec3(0, 64, 0), new Quaternionf(rotation).rotateY((float) Math.PI)),
                new PortalRegionShape(strips), PortalSidedness.BOTH, true, 64, 8, 4)
                .withBehavior(PortalBehavior.TRAVERSABLE);
    }

    private static SkyesightPortalRaycast.Link link(PortalRegionDefinition d) {
        return PortalRegionAperture.link(d, SkyesightPortalRegionPayload.viewId(d.id(), false), 1);
    }

    /** Local AABB in the endpoint frame: X is U, Y is V, Z is the signed distance along the normal. */
    private static AABB local(double u0, double v0, double u1, double v1) {
        return new AABB(u0, v0, -1, u1, v1, 1);
    }

    @Test
    void broadPhaseFollowsTheStripSetRatherThanTheEndpointRectangle() {
        var d = region(List.of(new PortalRegionShape.Strip(-20000, -20, 20000, 20)));
        var link = link(d);
        // Far beyond the 64x64 endpoint stand-in: the rectangle fallback would reject this outright.
        assertTrue(PortalEntitySplicing.overlapsAperture(link, local(5000, -1, 5001, 1)));
        assertTrue(PortalEntitySplicing.overlapsAperture(link, local(-19999, -1, -19998, 1)));
        // Outside the strip in V, even though it is well inside a 64x64 rectangle around the origin.
        assertFalse(PortalEntitySplicing.overlapsAperture(link, local(0, 21, 1, 22)));
    }

    @Test
    void broadPhaseRejectsGapsBetweenStrips() {
        var d = region(List.of(new PortalRegionShape.Strip(0, -8, 16, 8),
                new PortalRegionShape.Strip(32, -8, 48, 8)));
        var link = link(d);
        assertTrue(PortalEntitySplicing.overlapsAperture(link, local(1, -1, 2, 1)));
        assertTrue(PortalEntitySplicing.overlapsAperture(link, local(33, -1, 34, 1)));
        assertFalse(PortalEntitySplicing.overlapsAperture(link, local(20, -1, 24, 1)));
    }

    /** With an identity pose and the camera at the origin, a plane evaluates to n.(p - centre) + offset. */
    private static boolean inside(List<Vector4f> opening, Vec3 world) {
        return opening.stream().allMatch(pl ->
                pl.x * world.x + pl.y * world.y + pl.z * world.z + pl.w >= -1e-4);
    }

    @Test
    void eachStripBecomesExactlyOneConvexOpening() {
        var d = region(List.of(new PortalRegionShape.Strip(0, -8, 16, 8),
                new PortalRegionShape.Strip(32, -8, 48, 8)));
        var link = link(d);
        var openings = PortalEntitySplicing.aperturePlanes(link, 1, Vec3.ZERO, new PoseStack(),
                local(-100, -100, 100, 100));
        assertEquals(2, openings.size());

        // Keep side +1 is the half-space the endpoint normal points into; the normal here is -Y, so
        // "inside" means below the plane. A point inside strip one must satisfy that opening only.
        var inFirst = new Vec3(8, PLANE_Y - 1, 0);
        var inSecond = new Vec3(40, PLANE_Y - 1, 0);
        var inGap = new Vec3(24, PLANE_Y - 1, 0);
        var aboveFirst = new Vec3(8, PLANE_Y + 1, 0);

        assertEquals(1, openings.stream().filter(o -> inside(o, inFirst)).count());
        assertEquals(1, openings.stream().filter(o -> inside(o, inSecond)).count());
        assertTrue(openings.stream().noneMatch(o -> inside(o, inGap)));
        // Wrong side of the portal plane is excluded by the plane half-space itself.
        assertTrue(openings.stream().noneMatch(o -> inside(o, aboveFirst)));
    }

    @Test
    void onlyStripsNearTheEntityAreTurnedIntoOpenings() {
        var strips = new java.util.ArrayList<PortalRegionShape.Strip>();
        for (int i = 0; i < 1200; i++) strips.add(new PortalRegionShape.Strip(i * 32, -8, i * 32 + 16, 8));
        var link = link(region(strips));
        // An entity is a few blocks wide, so a 1200-strip region must still yield a handful of openings.
        var openings = PortalEntitySplicing.aperturePlanes(link, 1, Vec3.ZERO, new PoseStack(),
                local(578, -2, 582, 2));
        assertEquals(1, openings.size());
        assertTrue(inside(openings.getFirst(), new Vec3(580, PLANE_Y - 1, 0)));
    }

    @Test
    void regionLinkNamesItsOppositeViewSoTheReverseDirectionResolves() {
        var d = region(List.of(new PortalRegionShape.Strip(-64, -8, 64, 8)));
        var forward = PortalRegionAperture.link(d, SkyesightPortalRegionPayload.viewId(d.id(), false), 1);
        var backward = PortalRegionAperture.link(d.reversed(), SkyesightPortalRegionPayload.viewId(d.id(), true), 1);
        // projections() recovers the opposite direction from the target endpoint id; without this the
        // through-portal half of a region slice is never drawn at all.
        assertEquals(backward.id().toString(), forward.target().id());
        assertEquals(forward.id().toString(), backward.target().id());
    }
}
