package com.skyeshade.skyesight.portal;

import com.skyeshade.skyesight.api.*;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.*;
import net.minecraft.world.phys.shapes.*;
import org.joml.Quaternionf;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class PortalObstructionTest {
    /** Seam at {@code y} in the source, mapped to Y=100 at X/Z+1000, entered from above like the Rift. */
    private static SkyesightPortalRaycast.Link link(double y, PortalSidedness sides) {
        return link(y, 100, sides);
    }

    private static SkyesightPortalRaycast.Link link(double y, double destinationY, PortalSidedness sides) {
        var r = new Quaternionf().rotationX((float) (-Math.PI / 2));
        var d = new PortalRegionDefinition(ResourceLocation.parse("test:obstruction"),
                new PortalRegionFrame(Level.OVERWORLD, new Vec3(0, y, 0), r),
                new PortalRegionFrame(Level.NETHER, new Vec3(1000, destinationY, 1000), new Quaternionf(r).rotateY((float) Math.PI)),
                PortalRegionShape.rectangle(-20, -20, 20, 20), sides, true, 64, 8, 4)
                .withBehavior(PortalBehavior.TRAVERSABLE);
        return PortalRegionAperture.link(d, d.id(), 1);
    }

    private static AABB player(double feet) {
        return new AABB(.2, feet, .2, .8, feet + 1.8, .8);
    }

    private static VoxelShape cell(int y) {
        return Shapes.box(1000, y, 1000, 1001, y + 1, 1001);
    }

    @Test void legsThroughTheSeamBlockTheCellTheyStandIn() {
        var link = link(-64, PortalSidedness.BOTH);
        // Feet one block below the seam, eye above it: the legs fill destination cell 99.
        var body = player(-65);
        var eye = new Vec3(.5, -63.38, .5);
        assertTrue(PortalObstruction.intersects(link, body, eye, cell(99)));
        // The block being stood on only touches the feet.
        assertFalse(PortalObstruction.intersects(link, body, eye, cell(98)));
        // The cell above the seam holds the torso, but that part never went through.
        assertFalse(PortalObstruction.intersects(link, body, eye, cell(100)));
        // A neighbouring column is clear.
        assertFalse(PortalObstruction.intersects(link, body, eye, Shapes.box(1001, 99, 1000, 1002, 100, 1001)));
    }

    @Test void placementOpensAsSoonAsTheFeetClearTheCell() {
        var link = link(-64, PortalSidedness.BOTH);
        assertTrue(PortalObstruction.intersects(link, player(-64.9), new Vec3(.5, -63.28, .5), cell(99)));
        assertFalse(PortalObstruction.intersects(link, player(-64), new Vec3(.5, -62.38, .5), cell(99)));
        assertFalse(PortalObstruction.intersects(link, player(-63.5), new Vec3(.5, -61.88, .5), cell(99)));
    }

    @Test void aPlaneThroughTheMiddleOfACellCountsOnlyWhatIsPastIt() {
        // The plane is at 99.5 in the destination, halfway up cell 99; its far side is below.
        var link = link(-64.5, 99.5, PortalSidedness.BOTH);
        // Feet at 99.75 are short of the plane, so nothing of the body is on the far side yet.
        assertFalse(PortalObstruction.intersects(link, player(-64.25), new Vec3(.5, -62.63, .5), cell(99)));
        // Feet at 99.25 put a quarter block of leg past the plane, inside the cell.
        assertTrue(PortalObstruction.intersects(link, player(-64.75), new Vec3(.5, -63.13, .5), cell(99)));
        // That leg is inside a bottom slab there...
        assertTrue(PortalObstruction.intersects(link, player(-64.75), new Vec3(.5, -63.13, .5),
                Shapes.box(1000, 99, 1000, 1001, 99.5, 1001)));
        // ...but a top slab lies wholly short of the plane, where the body is still in the near world.
        assertFalse(PortalObstruction.intersects(link, player(-64.75), new Vec3(.5, -63.13, .5),
                Shapes.box(1000, 99.5, 1000, 1001, 100, 1001)));
    }

    @Test void anEntityOutsideTheApertureOrOnTheClosedSideDoesNotReachThrough() {
        var link = link(-64, PortalSidedness.BOTH);
        var outside = new AABB(30.2, -65, .2, 30.8, -63.2, .8);
        assertTrue(PortalObstruction.projected(link, outside, new Vec3(30.5, -63.38, .5)).isEmpty());
        // Wholly on one side of the plane: nothing straddles.
        assertTrue(PortalObstruction.projected(link, player(-64), new Vec3(.5, -62.38, .5)).isEmpty());
        // One-sided regions only pass entities that belong to their open side.
        var eyeAbove = new Vec3(.5, -63.38, .5);
        var open = PortalTraversalMath.local(link.source(), eyeAbove).z >= 0 ? PortalSidedness.FRONT_ONLY : PortalSidedness.BACK_ONLY;
        var closed = open == PortalSidedness.FRONT_ONLY ? PortalSidedness.BACK_ONLY : PortalSidedness.FRONT_ONLY;
        assertTrue(PortalObstruction.intersects(link(-64, open), player(-65), eyeAbove, cell(99)));
        assertFalse(PortalObstruction.intersects(link(-64, closed), player(-65), eyeAbove, cell(99)));
    }
}
