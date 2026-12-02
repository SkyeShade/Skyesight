package com.skyeshade.skyesight.client.portal;

import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector4f;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The screen rectangle a view is cut to must hold its whole aperture, and the crop must map it onto the screen. */
class PortalApertureScreenBoundsTest {
    private static final int WIDTH = 1920;
    private static final int HEIGHT = 1000;
    private static final Matrix4f PROJECTION = new Matrix4f()
            .setPerspective((float) Math.toRadians(70.0), (float) WIDTH / HEIGHT, 0.05F, 768.0F);
    /** Camera looking along -Z (the rotation-only model-view is identity). */
    private static final Matrix4f MODEL_VIEW = new Matrix4f();
    private static final Vec3 CAMERA = new Vec3(0.0, 0.0, 0.0);

    private static PortalFrame portal(double x, double y, double z, Quaternionf rotation) {
        return new PortalFrame(new Vec3(x, y, z), rotation, 1.0F, 2.0F);
    }

    @Test
    void boundsHoldEveryCornerOfTheAperture() {
        PortalFrame frame = portal(1.5, -0.5, -6.0, new Quaternionf().rotationY(0.6F));
        PortalApertureScreenBounds bounds = PortalApertureScreenBounds.compute(PROJECTION, MODEL_VIEW, CAMERA, frame,
                WIDTH, HEIGHT);
        assertNotNull(bounds);
        Matrix4f viewProjection = new Matrix4f(PROJECTION).mul(MODEL_VIEW);
        for (int corner = 0; corner < 4; corner++) {
            org.joml.Vector3f local = new org.joml.Vector3f((corner & 1) == 0 ? -0.5F : 0.5F,
                    (corner & 2) == 0 ? -1.0F : 1.0F, 0.0F);
            frame.rotation().transform(local);
            Vector4f clip = viewProjection.transform(new Vector4f(local.x + 1.5F, local.y - 0.5F, local.z - 6.0F, 1.0F));
            float x = clip.x / clip.w;
            float y = clip.y / clip.w;
            assertTrue(x > bounds.minX() && x < bounds.maxX(), "corner x " + x + " outside " + bounds);
            assertTrue(y > bounds.minY() && y < bounds.maxY(), "corner y " + y + " outside " + bounds);
        }
        assertTrue(bounds.maxX() - bounds.minX() < 0.5F, "a small far portal must give a small rectangle");
    }

    @Test
    void apertureBehindTheEyeMeansWholeScreen() {
        assertNull(PortalApertureScreenBounds.compute(PROJECTION, MODEL_VIEW, CAMERA,
                portal(0.0, 0.0, 6.0, new Quaternionf()), WIDTH, HEIGHT));
        // Straddling the eye: one side of the quad is behind it.
        assertNull(PortalApertureScreenBounds.compute(PROJECTION, MODEL_VIEW, CAMERA,
                portal(0.0, 0.0, 0.0, new Quaternionf().rotationY((float) Math.PI / 2)), WIDTH, HEIGHT));
    }

    @Test
    void cropMapsTheRectangleOntoTheWholeClipSpace() {
        PortalApertureScreenBounds bounds = new PortalApertureScreenBounds(-0.5F, 0.1F, 0.25F, 0.6F);
        Matrix4f cropped = bounds.crop(new Matrix4f());
        Vector4f low = cropped.transform(new Vector4f(-0.5F, 0.1F, 0.3F, 1.0F));
        Vector4f high = cropped.transform(new Vector4f(0.25F, 0.6F, 0.3F, 1.0F));
        assertEquals(-1.0F, low.x, 1.0E-5F);
        assertEquals(-1.0F, low.y, 1.0E-5F);
        assertEquals(1.0F, high.x, 1.0E-5F);
        assertEquals(1.0F, high.y, 1.0E-5F);
        assertEquals(0.3F, low.z, 1.0E-6F, "depth is left alone");
    }

    @Test
    void pixelCropMatchesThePixelsOfTheFullTarget() {
        int[] region = {640, 200, 320, 160};
        Matrix4f cropped = PortalApertureScreenBounds.cropToPixels(new Matrix4f(), region, WIDTH, HEIGHT);
        // The centre of full-target pixel (700, 250) must land on the centre of region pixel (60, 50).
        float ndcX = (700.5F / WIDTH) * 2.0F - 1.0F;
        float ndcY = (250.5F / HEIGHT) * 2.0F - 1.0F;
        Vector4f inRegion = cropped.transform(new Vector4f(ndcX, ndcY, 0.0F, 1.0F));
        assertEquals(60.5F, (inRegion.x * 0.5F + 0.5F) * region[2], 1.0E-3F);
        assertEquals(50.5F, (inRegion.y * 0.5F + 0.5F) * region[3], 1.0E-3F);
    }

    @Test
    void pixelRectRoundsOutward() {
        PortalApertureScreenBounds bounds = new PortalApertureScreenBounds(-0.125F, -0.25F, 0.125F, 0.25F);
        assertArrayEquals(new int[] {840, 375, 240, 250}, bounds.pixelRect(WIDTH, HEIGHT));
    }
}
