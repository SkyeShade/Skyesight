package com.skyeshade.skyesight.portal;

import com.skyeshade.skyesight.api.*;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.*;
import java.util.function.Predicate;

/** Region membership on canonical frames, independent of the moving render window. */
public record PortalRegionAperture(PortalRegionDefinition definition) implements Predicate<Vec3> {
    @Override public boolean test(Vec3 local) { return definition.shape().contains(local.x,local.y); }
    public VoxelShape half(AABB query,int side) {
        var frame=definition.source();
        var local=PortalCollisionMath.map(query,frame::local);
        VoxelShape result=Shapes.empty();
        for(var s:definition.shape().intersecting(local.minX,local.minY,local.maxX,local.maxY)) {
            var box=new AABB(Math.max(local.minX,s.minU()),Math.max(local.minY,s.minV()),side>0?local.minZ:0,
                    Math.min(local.maxX,s.maxU()),Math.min(local.maxY,s.maxV()),side>0?0:local.maxZ);
            result=Shapes.joinUnoptimized(result,Shapes.create(PortalCollisionMath.map(box,p->frame.world(p.x,p.y,p.z))),BooleanOp.OR);
        }
        return result;
    }
    public static SkyesightPortalRaycast.Link link(PortalRegionDefinition d,net.minecraft.resources.ResourceLocation view,long revision) {
        return new SkyesightPortalRaycast.Link(view,revision,d.source().endpoint(view.toString(),d.source().origin(),64),
                d.destination().endpoint(com.skyeshade.skyesight.network.SkyesightPortalRegionPayload.viewId(d.id(),!view.getPath().endsWith("/b")).toString(),d.destination().origin(),64),true,new PortalRegionAperture(d),d.sidedness());
    }
}
