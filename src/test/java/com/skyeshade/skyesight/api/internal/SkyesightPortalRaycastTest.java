package com.skyeshade.skyesight.api.internal;

import com.skyeshade.skyesight.api.PortalEndpoint;
import com.skyeshade.skyesight.api.PortalInteraction;
import com.skyeshade.skyesight.api.PortalSidedness;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.*;
import org.junit.jupiter.api.Test;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

class SkyesightPortalRaycastTest {
    final PortalEndpoint a = PortalEndpoint.of("a", Level.OVERWORLD, Vec3.ZERO, Direction.SOUTH, 2, 3);
    final PortalEndpoint b = PortalEndpoint.of("b", Level.NETHER, new Vec3(100, 0, 0), Direction.EAST, 2, 3);
    final SkyesightPortalRaycast.Link link = SkyesightPortalRaycast.Link.rectangle(ResourceLocation.parse("test:a"), 7, a, b, PortalInteraction.FULL);
    static SkyesightPortalRaycast.WorldAccess empty(Iterable<SkyesightPortalRaycast.Link> links) {
        return new SkyesightPortalRaycast.WorldAccess() {
            public boolean available(ResourceKey<Level> d, Vec3 f, Vec3 t) { return true; }
            public Iterable<SkyesightPortalRaycast.Link> portals(ResourceKey<Level> d) { return links; }
            public HitResult nearestHit(ResourceKey<Level> d, Vec3 f, Vec3 t) { return null; }
        };
    }
    SkyesightPortalRaycast.WorldAccess world(Double sourceZ, Double targetX) {
        return new SkyesightPortalRaycast.WorldAccess() {
            public boolean available(ResourceKey<Level> d, Vec3 from, Vec3 to) { return true; }
            public Iterable<SkyesightPortalRaycast.Link> portals(ResourceKey<Level> d) { return d.equals(Level.OVERWORLD) ? List.of(link) : List.of(); }
            public HitResult nearestHit(ResourceKey<Level> d, Vec3 from, Vec3 to) {
                Double value = d.equals(Level.OVERWORLD) ? sourceZ : targetX;
                if (value == null) return null;
                double start = d.equals(Level.OVERWORLD) ? from.z : from.x;
                double end = d.equals(Level.OVERWORLD) ? to.z : to.x;
                double t = (value - start) / (end - start);
                if (t < 0 || t > 1 || !Double.isFinite(t)) return null;
                Vec3 hit = from.lerp(to, t);
                return new BlockHitResult(hit, Direction.UP, BlockPos.containing(hit), false);
            }
        };
    }
    SkyesightPortalRaycast.Result trace(Double source, Double target, double reach) {
        return SkyesightPortalRaycast.trace(world(source, target), Level.OVERWORLD,
                new Vec3(0, 0, 2), new Vec3(0, 0, -1), reach, 4);
    }
    @Test void sourceBlockBeforePortalWins() {
        var result = trace(1., 102., 5);
        assertEquals(Level.OVERWORLD, result.dimension()); assertEquals(1, result.distance(), 1e-6);
        assertTrue(result.chain().isEmpty());
    }
    @Test void rotatedDestinationUsesRemainingReachAndBeatsSourceBackstop() {
        var result = trace(-.1, 102., 5);
        assertEquals(SkyesightPortalRaycast.End.HIT, result.end());
        assertEquals(Level.NETHER, result.dimension()); assertEquals(4, result.distance(), 1e-5);
        assertEquals(1, result.remainingDistance(), 1e-5); assertEquals(7, result.chain().getFirst().revision());
        assertEquals(1, result.direction().x, 1e-5);
    }
    @Test void reachDoesNotResetAtPortal() {
        var result = trace(null, 103., 4);
        assertEquals(SkyesightPortalRaycast.End.MISS, result.end()); assertEquals(102, result.position().x, 1e-5);
    }
    @Test void rayOutsideApertureRemainsInSource() {
        var result = SkyesightPortalRaycast.trace(world(null, null), Level.OVERWORLD,
                new Vec3(1.1, 0, 2), new Vec3(0, 0, -1), 5, 4);
        assertEquals(Level.OVERWORLD, result.dimension()); assertTrue(result.chain().isEmpty());
    }
    @Test void reverseExitAtZeroDistanceDoesNotConsumeAnotherHop() {
        var reverse = SkyesightPortalRaycast.Link.rectangle(ResourceLocation.parse("test:b"), 7, b, a, PortalInteraction.FULL);
        var result = SkyesightPortalRaycast.trace(empty(List.of(link, reverse)), Level.OVERWORLD,
                new Vec3(0, 0, 2), new Vec3(0, 0, -1), 5, 4);
        assertEquals(SkyesightPortalRaycast.End.MISS, result.end());
        assertEquals(1, result.chain().size()); assertEquals(103, result.position().x, 1e-5);
    }
    @Test void maskedHoleAndClosedSideCannotIntercept() {
        var masked = new SkyesightPortalRaycast.Link(link.id(), 7, a, b, p -> p.x > .25, PortalSidedness.BOTH, PortalInteraction.FULL);
        var result = SkyesightPortalRaycast.trace(empty(List.of(masked)), Level.OVERWORLD,
                PortalTraversalMath.normal(a).scale(2), PortalTraversalMath.normal(a).scale(-1), 5, 4);
        assertTrue(result.chain().isEmpty());
        for (var side : List.of(PortalSidedness.FRONT_ONLY, PortalSidedness.BACK_ONLY)) {
            var oneSided = new SkyesightPortalRaycast.Link(link.id(), 7, a, b, link.aperture(), side, PortalInteraction.FULL);
            int through = 0;
            for (double s : new double[]{2, -2}) {
                var ray = SkyesightPortalRaycast.trace(empty(List.of(oneSided)), Level.OVERWORLD,
                        PortalTraversalMath.normal(a).scale(s), PortalTraversalMath.normal(a).scale(-s), 5, 4);
                through += ray.chain().size();
            }
            assertEquals(1, through, side + " should open exactly one approach");
        }
    }
    @Test void hopLimitStopsAtIntersectionAndInvalidRaysReject() {
        var result = SkyesightPortalRaycast.trace(world(null, null), Level.OVERWORLD,
                new Vec3(0, 0, 2), new Vec3(0, 0, -1), 5, 0);
        assertEquals(SkyesightPortalRaycast.End.HOP_LIMIT, result.end()); assertEquals(2, result.distance(), 1e-6);
        assertThrows(IllegalArgumentException.class, () -> SkyesightPortalRaycast.trace(world(null, null), Level.OVERWORLD, Vec3.ZERO, Vec3.ZERO, 5, 1));
    }
    @Test void unavailableDestinationReturnsTransformedRayWithoutLoadingIt() {
        var result = SkyesightPortalRaycast.trace(new SkyesightPortalRaycast.WorldAccess() {
            public boolean available(ResourceKey<Level> d, Vec3 f, Vec3 t) { return d.equals(Level.OVERWORLD); }
            public Iterable<SkyesightPortalRaycast.Link> portals(ResourceKey<Level> d) { return List.of(link); }
            public HitResult nearestHit(ResourceKey<Level> d, Vec3 f, Vec3 t) { return null; }
        }, Level.OVERWORLD, new Vec3(0, 0, 2), new Vec3(0, 0, -1), 5, 4);
        assertEquals(SkyesightPortalRaycast.End.UNAVAILABLE, result.end());
        assertEquals(Level.NETHER, result.dimension()); assertEquals(3, result.remainingDistance(), 1e-6);
    }
}
