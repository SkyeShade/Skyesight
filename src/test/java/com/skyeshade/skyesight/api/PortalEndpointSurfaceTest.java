package com.skyeshade.skyesight.api;

import net.minecraft.core.Direction;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class PortalEndpointSurfaceTest {
    @Test void wallMatchesTheFacingRotation() {
        for (Direction normal : Direction.Plane.HORIZONTAL) {
            var surface = PortalEndpoint.rotationFor(normal, Direction.UP);
            var facing = PortalEndpoint.rotationForFacing(normal.getOpposite());
            assertVec(local(facing, 0, 0, 1), local(surface, 0, 0, 1));
            assertVec(local(facing, 1, 0, 0), local(surface, 1, 0, 0));
            assertVec(local(facing, 0, 1, 0), local(surface, 0, 1, 0));
        }
    }

    @Test void floorAndCeilingPointTheirTopWhereTold() {
        for (Direction normal : new Direction[]{Direction.UP, Direction.DOWN})
            for (Direction up : Direction.Plane.HORIZONTAL) {
                var endpoint = PortalEndpoint.onSurface("p", Level.OVERWORLD, Vec3.ZERO, normal, up, 1, 2);
                assertEquals(normal.getOpposite(), endpoint.facing());
                assertVec(normal.step(), local(endpoint.rotation(), 0, 0, 1));
                assertVec(up.step(), local(endpoint.rotation(), 0, 1, 0));
                // Right-handed: right = up x normal.
                assertVec(new Vector3f(up.step()).cross(normal.step()), local(endpoint.rotation(), 1, 0, 0));
            }
    }

    @Test void upAlongTheNormalIsRejected() {
        assertThrows(IllegalArgumentException.class,
                () -> PortalEndpoint.onSurface("p", Level.OVERWORLD, Vec3.ZERO, Direction.UP, Direction.DOWN, 1, 2));
    }

    private static Vector3f local(org.joml.Quaternionf rotation, float x, float y, float z) {
        return new Vector3f(x, y, z).rotate(rotation);
    }

    private static void assertVec(Vector3f expected, Vector3f actual) {
        assertEquals(expected.x, actual.x, 1e-5, "x of " + actual);
        assertEquals(expected.y, actual.y, 1e-5, "y of " + actual);
        assertEquals(expected.z, actual.z, 1e-5, "z of " + actual);
    }
}
