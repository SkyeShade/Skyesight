package com.skyeshade.skyesight.portal;

import com.skyeshade.skyesight.api.internal.PortalTraversalMath;
import com.skyeshade.skyesight.client.portal.PortalRegionWindow;
import com.skyeshade.skyesight.api.PortalEndpoint;
import net.minecraft.core.Direction;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class PortalTraversalMathTest {
    private final PortalEndpoint a = PortalEndpoint.of("a", Level.OVERWORLD, Vec3.ZERO, Direction.NORTH, 2, 3);
    @Test void transformsRoundTripAndPreserveMomentumForEveryUprightFacing() {
        for (Direction facing : Direction.Plane.HORIZONTAL) {
            var b = PortalEndpoint.of("b", Level.NETHER, new Vec3(1000, 50, -500), facing, 2, 3);
            var position = new Vec3(.4, -.5, .1);
            var out = PortalTraversalMath.position(a, b, position);
            assertTrue(PortalTraversalMath.position(b, a, out).distanceTo(position) < 1e-5);
            var velocity = new Vec3(.1, .42, -.25);
            var transformed = PortalTraversalMath.rotate(velocity, PortalTraversalMath.rotation(a.rotation(), b.rotation()));
            assertEquals(velocity.length(), transformed.length(), 1e-6);
            assertEquals(velocity.y, transformed.y, 1e-6);
            assertTrue(PortalTraversalMath.rotate(transformed, PortalTraversalMath.rotation(b.rotation(), a.rotation())).distanceTo(velocity) < 1e-6);
        }
    }
    @Test void feetTransformProducesTheRenderedEyeForStandingAndCrouching() {
        for (Direction facing : Direction.Plane.HORIZONTAL) {
            var b = PortalEndpoint.of("b", Level.NETHER, new Vec3(4000, 102.5, -500), facing, 2, 3);
            for (double eyeHeight : new double[]{1.62, 1.27}) {
                var feet = new Vec3(.4, -1.5, -.125);
                var transformedFeet = PortalTraversalMath.position(a, b, feet);
                var renderedEye = PortalTraversalMath.position(a, b, feet.add(0, eyeHeight, 0));
                assertTrue(renderedEye.distanceTo(transformedFeet.add(0, eyeHeight, 0)) < 1e-6);
            }
        }
    }
}
