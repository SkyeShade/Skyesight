package com.skyeshade.skyesight.api.internal;

import com.skyeshade.skyesight.api.internal.SkyesightPortalRaycast.Link;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;

/** Cell ownership uses cell interiors, never floor(hitY +/- epsilon). */
public final class PortalSeamPlacement {
    public static BlockPos sourceCell(Link link,BlockPos destinationCell,Vec3 sourceEye) {
        if(!(link.aperture() instanceof PortalRegionAperture region)
                || Math.abs(region.definition().source().normal().y)<1-1e-6) return null;
        int side=PortalTraversalMath.local(link.source(),sourceEye).z>=0?1:-1;
        Vec3 center=Vec3.atCenterOf(destinationCell);
        if(PortalTraversalMath.local(link.target(),center).z*side>=0) return null;
        Vec3 mapped=PortalTraversalMath.position(link.target(),link.source(),center);
        if(!region.definition().containsWorld(mapped))return null;
        // Only exact grid-preserving mappings can redirect an entire vanilla block cell.
        if(Math.abs(mapped.x-.5-Math.rint(mapped.x-.5))>1e-7
                || Math.abs(mapped.y-.5-Math.rint(mapped.y-.5))>1e-7
                || Math.abs(mapped.z-.5-Math.rint(mapped.z-.5))>1e-7)return null;
        return BlockPos.containing(mapped);
    }
}
