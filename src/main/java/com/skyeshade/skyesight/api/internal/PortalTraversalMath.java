package com.skyeshade.skyesight.api.internal;

import com.skyeshade.skyesight.api.PortalEndpoint;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaterniond;
import org.joml.Quaternionf;
import org.joml.Vector3d;

/** Common-side rigid portal transform, also consumed by the scene renderer. */
public final class PortalTraversalMath {
    private PortalTraversalMath() {}
    private record RotationKey(float x,float y,float z,float w) {}
    private static final ThreadLocal<java.util.LinkedHashMap<RotationKey,double[]>> BASES = ThreadLocal.withInitial(java.util.LinkedHashMap::new);
    public static Quaternionf rotation(Quaternionf source, Quaternionf target) {
        return new Quaternionf(target).rotateY((float) Math.PI)
                .mul(new Quaternionf(source).conjugate()).normalize();
    }
    public static Vec3 rotate(Vec3 vector, Quaternionf rotation) {
        var key=new RotationKey(rotation.x,rotation.y,rotation.z,rotation.w);
        var cache=BASES.get(); var m=cache.get(key);
        if(m==null) {
            var q=new Quaterniond(rotation).normalize();
            var x=new Vector3d(1,0,0).rotate(q);var y=new Vector3d(0,1,0).rotate(q);var z=new Vector3d(0,0,1).rotate(q);
            m=new double[]{x.x,x.y,x.z,y.x,y.y,y.z,z.x,z.y,z.z};
            // Cardinal rotations encoded as floats must not tilt an exact block-grid plane.
            boolean cardinal=true;
            for(double c:m)if(Math.abs(c-Math.rint(c))>1e-6)cardinal=false;
            if(cardinal)for(int i=0;i<m.length;i++)m[i]=Math.rint(m[i]);
            if(cache.size()>=128)cache.remove(cache.keySet().iterator().next());
            cache.put(key,m);
        }
        return new Vec3(m[0]*vector.x+m[3]*vector.y+m[6]*vector.z,
                m[1]*vector.x+m[4]*vector.y+m[7]*vector.z,m[2]*vector.x+m[5]*vector.y+m[8]*vector.z);
    }
    public static Vec3 local(PortalEndpoint endpoint, Vec3 point) {
        return rotate(point.subtract(endpoint.center()), new Quaternionf(endpoint.rotation()).conjugate());
    }
    public static Vec3 normal(PortalEndpoint endpoint) {
        return rotate(new Vec3(0, 0, 1), endpoint.rotation());
    }
    public static Vec3 position(PortalEndpoint source, PortalEndpoint target, Vec3 point) {
        return target.center().add(rotate(point.subtract(source.center()), rotation(source.rotation(), target.rotation())));
    }
    /** A player pose carried through a portal: where an interaction acts from on the far side. */
    public record Pose(Vec3 position, Vec3 velocity, float yaw, float pitch) {}
    public static Pose transform(PortalEndpoint source, PortalEndpoint target, Vec3 position,
                                 Vec3 velocity, float yaw, float pitch) {
        var rotation = rotation(source.rotation(), target.rotation());
        double y = Math.toRadians(yaw), p = Math.toRadians(pitch);
        var look = rotate(new Vec3(-Math.sin(y) * Math.cos(p), -Math.sin(p), Math.cos(y) * Math.cos(p)), rotation);
        return new Pose(position(source, target, position), rotate(velocity, rotation), yaw(look), pitch(look));
    }
    /** Bounds of a box's corners carried through a portal. */
    public static net.minecraft.world.phys.AABB transform(net.minecraft.world.phys.AABB box, PortalEndpoint source, PortalEndpoint target) {
        double minX = Double.POSITIVE_INFINITY, minY = minX, minZ = minX, maxX = -minX, maxY = -minX, maxZ = -minX;
        for (double x : new double[]{box.minX, box.maxX})
            for (double y : new double[]{box.minY, box.maxY})
                for (double z : new double[]{box.minZ, box.maxZ}) {
                    Vec3 q = position(source, target, new Vec3(x, y, z));
                    minX = Math.min(minX, q.x); minY = Math.min(minY, q.y); minZ = Math.min(minZ, q.z);
                    maxX = Math.max(maxX, q.x); maxY = Math.max(maxY, q.y); maxZ = Math.max(maxZ, q.z);
                }
        return new net.minecraft.world.phys.AABB(minX, minY, minZ, maxX, maxY, maxZ);
    }
    public static float yaw(Vec3 direction) {
        return (float) Math.toDegrees(Math.atan2(-direction.x, direction.z));
    }
    public static float pitch(Vec3 direction) {
        return (float) Math.toDegrees(Math.atan2(-direction.y, Math.hypot(direction.x, direction.z)));
    }
}
