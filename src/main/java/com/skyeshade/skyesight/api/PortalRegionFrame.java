package com.skyeshade.skyesight.api;

import com.skyeshade.skyesight.api.internal.PortalTraversalMath;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;

/**
 * A plane in one dimension: an origin and a rotation. Local X and Y are the region's U and V axes, local Z
 * is its normal. A rotation of {@code new Quaternionf().rotateX((float) Math.PI / 2)} lays the plane flat with the
 * normal pointing down.
 */
public record PortalRegionFrame(ResourceKey<Level> dimension, Vec3 origin, Quaternionf rotation) {
    public PortalRegionFrame {
        if (dimension == null || origin == null || !Double.isFinite(origin.lengthSqr())
                || rotation == null || !Float.isFinite(rotation.lengthSquared()) || rotation.lengthSquared() < 1e-12)
            throw new IllegalArgumentException("Finite region frame required");
        rotation = new Quaternionf(rotation).normalize();
    }
    /** A world point in frame coordinates (u, v, distance along the normal). */
    @Override public Quaternionf rotation() { return new Quaternionf(rotation); }
    public Vec3 local(Vec3 point) { return PortalTraversalMath.rotate(point.subtract(origin), rotation().conjugate()); }
    /** Frame coordinates back to a world point. */
    public Vec3 world(double u, double v, double n) { return origin.add(PortalTraversalMath.rotate(new Vec3(u,v,n), rotation)); }
    /** The U axis in world space. */
    public Vec3 tangentU() { return PortalTraversalMath.rotate(new Vec3(1,0,0), rotation); }
    /** The V axis in world space. */
    public Vec3 tangentV() { return PortalTraversalMath.rotate(new Vec3(0,1,0), rotation); }
    /** The normal in world space. */
    public Vec3 normal() { return PortalTraversalMath.rotate(new Vec3(0,0,1), rotation); }
    /** A square endpoint of side {@code size} on this plane, centred on {@code center}. */
    public PortalEndpoint endpoint(String id, Vec3 center, float size) {
        return new PortalEndpoint(id, dimension, center, Direction.NORTH, rotation, size, size);
    }
}
