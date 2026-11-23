package com.skyeshade.skyesight.client.portal;

import com.skyeshade.skyesight.api.SkyesightClipPlane;
import com.skyeshade.skyesight.api.internal.PortalTraversalMath;
import net.minecraft.client.Camera;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * Math for the direct-stencil portal renderer.
 *
 * PortalFrameMath contains shared frame/projection helpers. This class models the
 * seamless/stencil path where the destination view is rendered directly into the
 * main framebuffer through an entrance aperture.
 */
public final class DirectStencilPortalMath {
    private static final double CLIP_PLANE_OFFSET = 0.001D;
    private static final double EXACT_SEAM_CLIP_BACKOFF = 0.002D;

    private DirectStencilPortalMath() {}

    public static PortalCameraPose transformCamera(
            Camera sourceCamera,
            PortalFrame entrancePortal,
            PortalFrame exitPortal
    ) {
        return transformPose(
                sourceCamera.getPosition(),
                sourceCamera.rotation(),
                entrancePortal,
                exitPortal
        );
    }

    public static PortalCameraPose transformPose(
            Vec3 sourcePosition,
            Quaternionf sourceRotation,
            PortalFrame entrancePortal,
            PortalFrame exitPortal
    ) {
        Quaternionf transform = PortalTraversalMath.rotation(
                entrancePortal.rotation(), exitPortal.rotation());
        Vec3 transformedPosition = exitPortal.position().add(
                PortalTraversalMath.rotate(
                        sourcePosition.subtract(entrancePortal.position()), transform));
        return new PortalCameraPose(transformedPosition, transform.mul(new Quaternionf(sourceRotation)).normalize());
    }
    public static SkyesightClipPlane exitClipPlane(PortalFrame exitPortal) {
        return exitClipPlane(exitPortal, 1);
    }

    /** Select from the physical eye before any exit push can cross the plane. */
    public static int viewingSide(PortalFrame entrancePortal, Vec3 sourcePosition) {
        return sourcePosition.subtract(entrancePortal.position()).dot(normal(entrancePortal)) >= 0 ? 1 : -1;
    }

    public static double apertureOffset(PortalFrame entrancePortal, Vec3 sourcePosition, double magnitude) {
        return entrancePortal.exactSeam() ? 0 : viewingSide(entrancePortal, sourcePosition) * magnitude;
    }

    public static Vec3 effectiveExitNormal(PortalFrame entrancePortal, PortalFrame exitPortal, Vec3 sourcePosition) {
        // The portal transform flips local Z. This normal points into the destination,
        // away from the unpushed virtual eye, on either side of the fixed aperture.
        return normal(exitPortal).scale(viewingSide(entrancePortal, sourcePosition));
    }

    public static PortalCameraPose pushThroughExit(PortalCameraPose pose, PortalFrame entrancePortal,
                                                  PortalFrame exitPortal, Vec3 sourcePosition, double magnitude) {
        return new PortalCameraPose(pose.position().add(
                effectiveExitNormal(entrancePortal, exitPortal, sourcePosition).scale(exitPortal.exactSeam()?0:magnitude)), pose.rotation());
    }

    public static SkyesightClipPlane exitClipPlane(PortalFrame entrancePortal, PortalFrame exitPortal, Vec3 sourcePosition) {
        return exitClipPlane(exitPortal, viewingSide(entrancePortal, sourcePosition));
    }

    private static SkyesightClipPlane exitClipPlane(PortalFrame exitPortal, int side) {
        Vec3 normal = normal(exitPortal).scale(side);
        // An ordinary portal pushes the clip plane into the destination so nothing behind the exit
        // leaks through. An exact seam is coplanar with the block faces along it, so a plane at the
        // seam itself clips exactly the faces that close the destination off: the top of a block
        // standing in the opening disappears and the block reads as hollow. Pull the plane back
        // toward the viewer instead, by less than anything visible, so those faces are kept.
        double offset = exitPortal.exactSeam() ? -EXACT_SEAM_CLIP_BACKOFF : CLIP_PLANE_OFFSET;
        return new SkyesightClipPlane(
                exitPortal.position().add(normal.x() * offset, normal.y() * offset, normal.z() * offset),
                normal
        );
    }

    public static Vec3 normal(PortalFrame portal) {
        return rotate(portal, 0.0F, 0.0F, 1.0F);
    }

    public static Vec3 right(PortalFrame portal) {
        return rotate(portal, 1.0F, 0.0F, 0.0F);
    }

    public static Vec3 up(PortalFrame portal) {
        return rotate(portal, 0.0F, 1.0F, 0.0F);
    }

    public static String localPositionSummary(
            Vec3 mainPosition,
            Vec3 secondaryPosition,
            PortalFrame entrancePortal,
            PortalFrame exitPortal
    ) {
        Vec3 entranceLocal = localPosition(mainPosition, entrancePortal);
        Vec3 exitLocal = localPosition(secondaryPosition, exitPortal);

        return "mainInEntrance="
                + formatVec3(entranceLocal)
                + " secondaryInExit="
                + formatVec3(exitLocal);
    }

    private static Vec3 localPosition(Vec3 worldPosition, PortalFrame portal) {
        Vector3f local = new Vector3f(
                (float) (worldPosition.x() - portal.position().x()),
                (float) (worldPosition.y() - portal.position().y()),
                (float) (worldPosition.z() - portal.position().z())
        );
        local.rotate(new Quaternionf(portal.rotation()).conjugate());

        return new Vec3(local.x(), local.y(), local.z());
    }

    private static Vec3 rotate(
            PortalFrame portal,
            float x,
            float y,
            float z
    ) {
        Vector3f vector = new Vector3f(x, y, z);
        vector.rotate(portal.rotation()).normalize();
        return PortalTraversalMath.rotate(new Vec3(x,y,z),portal.rotation());
    }

    private static String formatVec3(Vec3 value) {
        return String.format("%.2f,%.2f,%.2f", value.x(), value.y(), value.z());
    }

    public record PortalCameraPose(Vec3 position, Quaternionf rotation) {}
}
