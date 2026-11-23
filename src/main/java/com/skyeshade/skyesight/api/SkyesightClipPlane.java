package com.skyeshade.skyesight.api;

import net.minecraft.world.phys.Vec3;

/**
 * An immutable world-space plane given by a point on it and a normal. The normal is normalised on
 * construction; positive signed distance is the side it points to.
 */
public record SkyesightClipPlane(Vec3 point, Vec3 normal) {
    public SkyesightClipPlane {
        java.util.Objects.requireNonNull(point, "point");
        java.util.Objects.requireNonNull(normal, "normal");
        double length = normal.length();
        if (!Double.isFinite(point.x) || !Double.isFinite(point.y) || !Double.isFinite(point.z)
                || !Double.isFinite(length) || length < 1e-12)
            throw new IllegalArgumentException("Plane requires a finite point and nonzero finite normal");
        normal = normal.scale(1 / length);
    }

    /** Distance from the plane, positive on the normal's side. */
    public double signedDistance(Vec3 position) { return position.subtract(point).dot(normal); }
    /** Whether {@code position} survives clipping to {@code side}. Points on the plane always survive. */
    public boolean retains(Vec3 position, ClipSide side) {
        return side == ClipSide.NONE || (side == ClipSide.POSITIVE ? signedDistance(position) >= 0 : signedDistance(position) <= 0);
    }
    /** Same plane, normal reversed. */
    public SkyesightClipPlane flipped() { return new SkyesightClipPlane(point, normal.scale(-1)); }
    /** Same orientation, moved by {@code offset}. */
    public SkyesightClipPlane translated(Vec3 offset) { return new SkyesightClipPlane(point.add(offset), normal); }

    /**
     * The plane under an invertible affine transform. Normals go through the inverse transpose, so
     * non-uniform scale is handled.
     */
    public SkyesightClipPlane transformed(org.joml.Matrix4fc transform) {
        if (!transform.isAffine() || !Float.isFinite(transform.determinant()) || Math.abs(transform.determinant()) < 1e-12)
            throw new IllegalArgumentException("Expected an invertible affine transform");
        var p = transform.transformPosition(point.toVector3f());
        var n = new org.joml.Matrix3f(transform).invert().transpose().transform(normal.toVector3f());
        return new SkyesightClipPlane(new Vec3(p.x, p.y, p.z), new Vec3(n.x, n.y, n.z));
    }
}
