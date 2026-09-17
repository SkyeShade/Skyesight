package com.skyeshade.skyesight.client.portal;

import com.skyeshade.skyesight.api.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.*;
import net.minecraft.world.phys.Vec3;
import java.util.List;

/** Immutable snapshot read by vanilla and Sodium mesh workers; no renderer thread-local dependency. */
public final class PortalSeamFaces {
    public interface Dimension { ResourceKey<Level> skyesight$dimension(); }
    private static volatile List<PortalRegionDefinition> regions=List.of();
    public static void update(List<PortalRegionDefinition> definitions) { regions=List.copyOf(definitions); }
    public static boolean preserve(BlockGetter view,BlockPos block,Direction face) {
        if(face.getAxis()!=Direction.Axis.Y || regions.isEmpty())return false;
        ResourceKey<Level> dimension=view instanceof Level level?level.dimension():view instanceof Dimension d?d.skyesight$dimension():null;
        if(dimension==null)return false;
        for(var d:regions)if(d.source().dimension().equals(dimension) && touches(d,block,face))return true;
        return false;
    }
    public static boolean touches(PortalRegionDefinition d,BlockPos block,Direction face) {
        if(face.getAxis()!=Direction.Axis.Y || Math.abs(d.source().normal().y)<1-1e-6)return false;
        var center=Vec3.atCenterOf(block).add(face.getStepX()*.5,face.getStepY()*.5,face.getStepZ()*.5);
        var local=d.source().local(center);
        // Inclusive face contact; block ownership itself is determined from its half-open cell interior.
        return Math.abs(local.z)<=1e-7 && d.shape().contains(local.x,local.y);
    }
}
