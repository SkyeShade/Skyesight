package com.skyeshade.skyesight.portal;

import com.skyeshade.skyesight.api.*;
import com.skyeshade.skyesight.client.portal.PortalSeamFaces;
import net.minecraft.core.*;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.*;
import net.minecraft.world.phys.shapes.*;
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
                PortalRegionShape.rectangle(-20000,-20,20000,20),PortalSidedness.BOTH,true,64,8,4).withBehavior(PortalBehavior.TRAVERSABLE);
    }
    @Test void exactGridAndNegativeCells() {
        for(int y:new int[]{10,-64,-65}) {
            var d=region(y);var link=PortalRegionAperture.link(d,d.id(),1);
            assertEquals(0,d.source().world(19999,19,0).y-y,0);
            assertEquals(new BlockPos(0,y,0),PortalSeamPlacement.sourceCell(link,new BlockPos(1000,100,1000),new Vec3(.5,y+1,.5)));
            assertNull(PortalSeamPlacement.sourceCell(link,new BlockPos(1000,99,1000),new Vec3(.5,y+1,.5)));
            assertEquals(new Vec3(.5,y+.5,.5),d.inversePosition(new Vec3(1000.5,100.5,1000.5)));
            assertTrue(PortalSeamFaces.touches(d,new BlockPos(0,y-1,0),Direction.UP));
            assertTrue(PortalSeamFaces.touches(d,new BlockPos(0,y,0),Direction.DOWN));
            assertFalse(PortalSeamFaces.touches(d,new BlockPos(0,y-2,0),Direction.UP));
        }
    }
    @Test void localCollisionSupportsCubeSlabAndStairWithoutCarvingOutsideAperture() {
        var d=region(-64);var link=PortalRegionAperture.link(d,d.id(),1);
        assertTrue(PortalCollisionMath.supported(link.source()));
        var query=new AABB(.1,-65,.1,.9,-62,.9);
        var half=((PortalRegionAperture)link.aperture()).half(query,-1);
        for(var shape:List.of(Shapes.box(1000,99,1000,1001,100,1001),
                Shapes.box(1000,99.5,1000,1001,100,1001),
                Shapes.or(Shapes.box(1000,99,1000,1001,99.5,1001),Shapes.box(1000,99.5,1000,1001,100,1000.5)))) {
            var projected=Shapes.joinUnoptimized(PortalCollisionMath.transform(shape,link.target(),link.source()),half,BooleanOp.AND);
            assertEquals(-64,projected.max(Direction.Axis.Y),0);
            assertFalse(projected.isEmpty());
        }
        assertTrue(((PortalRegionAperture)link.aperture()).half(new AABB(0,-65,21,1,-62,22),-1).isEmpty());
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

    @Test void sourceSolidBehindBoundaryDoesNotStealRemoteFaceHit() {
        var d=region(-64);var link=PortalRegionAperture.link(d,d.id(),7);
        var access=new SkyesightPortalRaycast.WorldAccess() {
            public boolean available(net.minecraft.resources.ResourceKey<Level> dimension,Vec3 from,Vec3 to) { return true; }
            public Iterable<SkyesightPortalRaycast.Link> portals(net.minecraft.resources.ResourceKey<Level> dimension) { return dimension==Level.OVERWORLD?List.of(link):List.of(); }
            public HitResult nearestHit(net.minecraft.resources.ResourceKey<Level> dimension,Vec3 from,Vec3 to) {
                return dimension==Level.OVERWORLD?new BlockHitResult(to,Direction.UP,new BlockPos(0,-65,0),false)
                        :new BlockHitResult(from,Direction.UP,new BlockPos(1000,99,1000),false);
            }
        };
        var ray=SkyesightPortalRaycast.trace(access,Level.OVERWORLD,new Vec3(.5,-62,.5),new Vec3(0,-1,0),5,1);
        assertEquals(Level.NETHER,ray.dimension());assertEquals(1,ray.chain().size());
        assertEquals(2,ray.distance(),0);assertEquals(new BlockPos(1000,99,1000),((BlockHitResult)ray.hit()).getBlockPos());
    }
}
