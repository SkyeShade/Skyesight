package com.skyeshade.skyesight.client.portal;

import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.joml.Vector4f;

/**
 * The part of the screen a portal's aperture can cover, as a normalised device rectangle. A view draws only inside
 * its stencil mask, and the mask lies inside the entrance quad, so nothing outside this rectangle can show: work for
 * a view (its sky, its depth reset, its culling frustum) can be cut down to it.
 *
 * <p>The rectangle is conservative: it bounds the entrance quad grown by {@link #EDGE_MARGIN_BLOCKS} on every side
 * and by {@link #DEPTH_MARGIN_BLOCKS} in front of and behind the plane (the mask is biased slightly toward the
 * viewer), plus a few pixels. When any corner lies behind the eye (the camera is in or passing through the
 * aperture) the projection of the quad is unbounded and {@link #compute} returns {@code null}: callers then use the
 * whole screen, as before.
 */
public record PortalApertureScreenBounds(float minX, float minY, float maxX, float maxY) {
    private static final float EDGE_MARGIN_BLOCKS = 0.0625F;
    private static final float DEPTH_MARGIN_BLOCKS = 0.02F;
    private static final float MIN_CLIP_W = 1.0E-3F;
    private static final int MARGIN_PIXELS = 2;

    /**
     * @param projection the main camera's projection (as the stencil mask was drawn with)
     * @param modelView the main camera's rotation-only model-view
     * @param cameraPosition the main camera's position
     * @param framebufferWidth width in pixels, for the pixel margin
     * @param framebufferHeight height in pixels, for the pixel margin
     */
    public static PortalApertureScreenBounds compute(Matrix4f projection, Matrix4f modelView, Vec3 cameraPosition,
                                                     PortalFrame portal, int framebufferWidth, int framebufferHeight) {
        if (projection == null || modelView == null || cameraPosition == null || portal == null
                || framebufferWidth <= 0 || framebufferHeight <= 0) {
            return null;
        }
        Matrix4f viewProjection = new Matrix4f(projection).mul(modelView);
        float halfWidth = portal.width() * 0.5F + EDGE_MARGIN_BLOCKS;
        float halfHeight = portal.height() * 0.5F + EDGE_MARGIN_BLOCKS;
        float relX = (float) (portal.position().x - cameraPosition.x);
        float relY = (float) (portal.position().y - cameraPosition.y);
        float relZ = (float) (portal.position().z - cameraPosition.z);
        float minX = Float.POSITIVE_INFINITY, minY = Float.POSITIVE_INFINITY;
        float maxX = Float.NEGATIVE_INFINITY, maxY = Float.NEGATIVE_INFINITY;
        Vector3f local = new Vector3f();
        Vector4f clip = new Vector4f();
        for (int corner = 0; corner < 8; corner++) {
            local.set((corner & 1) == 0 ? -halfWidth : halfWidth,
                    (corner & 2) == 0 ? -halfHeight : halfHeight,
                    (corner & 4) == 0 ? -DEPTH_MARGIN_BLOCKS : DEPTH_MARGIN_BLOCKS);
            portal.rotation().transform(local);
            clip.set(local.x + relX, local.y + relY, local.z + relZ, 1.0F);
            viewProjection.transform(clip);
            if (!(clip.w > MIN_CLIP_W)) {
                return null;
            }
            float x = clip.x / clip.w;
            float y = clip.y / clip.w;
            if (!Float.isFinite(x) || !Float.isFinite(y)) {
                return null;
            }
            minX = Math.min(minX, x);
            maxX = Math.max(maxX, x);
            minY = Math.min(minY, y);
            maxY = Math.max(maxY, y);
        }
        float marginX = 2.0F * MARGIN_PIXELS / framebufferWidth;
        float marginY = 2.0F * MARGIN_PIXELS / framebufferHeight;
        minX = Math.max(-1.0F, minX - marginX);
        minY = Math.max(-1.0F, minY - marginY);
        maxX = Math.min(1.0F, maxX + marginX);
        maxY = Math.min(1.0F, maxY + marginY);
        if (!(maxX > minX) || !(maxY > minY)) {
            return null;
        }
        return new PortalApertureScreenBounds(minX, minY, maxX, maxY);
    }

    /** {x, y, width, height} in framebuffer pixels (origin bottom left, as glScissor takes it). */
    public int[] pixelRect(int framebufferWidth, int framebufferHeight) {
        int x0 = clamp((int) Math.floor((this.minX * 0.5F + 0.5F) * framebufferWidth), framebufferWidth);
        int y0 = clamp((int) Math.floor((this.minY * 0.5F + 0.5F) * framebufferHeight), framebufferHeight);
        int x1 = clamp((int) Math.ceil((this.maxX * 0.5F + 0.5F) * framebufferWidth), framebufferWidth);
        int y1 = clamp((int) Math.ceil((this.maxY * 0.5F + 0.5F) * framebufferHeight), framebufferHeight);
        return new int[] {x0, y0, Math.max(0, x1 - x0), Math.max(0, y1 - y0)};
    }

    /**
     * {@code projection} narrowed to this rectangle: a clip-space x/y remap, so its side planes pass through the
     * rectangle's edges while its near and far planes stay those of {@code projection}. A frustum built from it
     * keeps exactly what can draw inside the rectangle.
     */
    public Matrix4f crop(Matrix4f projection) {
        float scaleX = 2.0F / (this.maxX - this.minX);
        float scaleY = 2.0F / (this.maxY - this.minY);
        Matrix4f crop = new Matrix4f()
                .m00(scaleX)
                .m11(scaleY)
                .m30(-(this.maxX + this.minX) / (this.maxX - this.minX))
                .m31(-(this.maxY + this.minY) / (this.maxY - this.minY));
        return crop.mul(projection);
    }

    /**
     * {@code projection} narrowed to the pixel region {x, y, width, height} of a {@code framebufferWidth} by
     * {@code framebufferHeight} target: drawn into a target of the region's size, every pixel matches the pixel
     * of the full-size target it stands for.
     */
    public static Matrix4f cropToPixels(Matrix4f projection, int[] region, int framebufferWidth, int framebufferHeight) {
        return new PortalApertureScreenBounds(
                2.0F * region[0] / framebufferWidth - 1.0F,
                2.0F * region[1] / framebufferHeight - 1.0F,
                2.0F * (region[0] + region[2]) / framebufferWidth - 1.0F,
                2.0F * (region[1] + region[3]) / framebufferHeight - 1.0F
        ).crop(projection);
    }

    private static int clamp(int value, int max) {
        return Math.max(0, Math.min(max, value));
    }
}
