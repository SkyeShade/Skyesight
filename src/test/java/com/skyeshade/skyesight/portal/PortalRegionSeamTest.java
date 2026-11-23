package com.skyeshade.skyesight.portal;

import com.skyeshade.skyesight.api.internal.PortalTraversalMath;
import com.skyeshade.skyesight.client.portal.PortalRegionWindow;
import com.skyeshade.skyesight.api.*;
import com.skyeshade.skyesight.client.portal.PortalSeamFaces;
import net.minecraft.core.*;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.*;
import org.joml.Quaternionf;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class PortalRegionSeamTest {
    static PortalRegionDefinition region(double y) {
        var r=new Quaternionf().rotateX((float)Math.PI/2);
        return new PortalRegionDefinition(ResourceLocation.parse("test:seam"),
                new PortalRegionFrame(Level.OVERWORLD,new Vec3(0,y,0),r),
                new PortalRegionFrame(Level.NETHER,new Vec3(1000,100,1000),new Quaternionf(r).rotateY((float)Math.PI)),
                PortalRegionShape.rectangle(-20000,-20,20000,20),PortalSidedness.BOTH,true,64,8,4);
    }
    @Test void exactGridAndNegativeCells() {
        for(int y:new int[]{10,-64,-65}) {
            var d=region(y);
            assertEquals(0,d.source().world(19999,19,0).y-y,0);
            assertEquals(new Vec3(.5,y+.5,.5),d.inversePosition(new Vec3(1000.5,100.5,1000.5)));
            assertTrue(PortalSeamFaces.touches(d,new BlockPos(0,y-1,0),Direction.UP));
            assertTrue(PortalSeamFaces.touches(d,new BlockPos(0,y,0),Direction.DOWN));
            assertFalse(PortalSeamFaces.touches(d,new BlockPos(0,y-2,0),Direction.UP));
        }
    }
    @Test void indexedMembershipMatchesUnionWithHolesAndNegativeEdges() {
        var strips=new ArrayList<PortalRegionShape.Strip>();
        for(int i=0;i<1200;i++)strips.add(new PortalRegionShape.Strip(i*32-19200,-8,i*32-19184,8));
        var shape=new PortalRegionShape(strips);
        for(int i=-19201;i<19200;i+=7) {
            final double u=i;
            assertEquals(strips.stream().anyMatch(s->s.contains(u,0)),shape.contains(u,0));
        }
        assertEquals(1,shape.intersecting(-19200,-1,-19184,1).size());
        assertFalse(shape.contains(-19184,0));
        assertFalse(shape.contains(-19200,8));
    }
    @Test void seamFacePreservedOnlyWhenThisWorldHasNoOccluderAcrossThePlane() {
        PortalSeamFaces.update(List.of(region(-64)));
        try {
            // Both faces meeting at the plane are kept when this world has nothing across it, which is
            // always the case at a dimension's own build-height boundary.
            assertTrue(PortalSeamFaces.preserve(Level.OVERWORLD, new BlockPos(0, -64, 0), Direction.DOWN, false));
            assertTrue(PortalSeamFaces.preserve(Level.OVERWORLD, new BlockPos(0, -65, 0), Direction.UP, false));
            // A region placed mid-world must not un-cull against a real solid neighbour of its own world.
            assertFalse(PortalSeamFaces.preserve(Level.OVERWORLD, new BlockPos(0, -65, 0), Direction.UP, true));
            assertFalse(PortalSeamFaces.preserve(Level.OVERWORLD, new BlockPos(0, -64, 0), Direction.DOWN, true));
            // Faces that do not touch the plane, wrong axis, or another dimension are never forced on.
            assertFalse(PortalSeamFaces.preserve(Level.OVERWORLD, new BlockPos(0, -66, 0), Direction.UP, false));
            assertFalse(PortalSeamFaces.preserve(Level.OVERWORLD, new BlockPos(0, -65, 0), Direction.NORTH, false));
            assertFalse(PortalSeamFaces.preserve(Level.NETHER, new BlockPos(0, -65, 0), Direction.UP, false));
            // Outside the shape's U/V footprint the seam owns nothing, so ordinary culling applies.
            assertFalse(PortalSeamFaces.preserve(Level.OVERWORLD, new BlockPos(0, -65, 21), Direction.UP, false));
        } finally {
            PortalSeamFaces.update(List.of());
        }
    }

}
