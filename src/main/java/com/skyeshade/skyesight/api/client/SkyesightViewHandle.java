package com.skyeshade.skyesight.api.client;

import com.skyeshade.skyesight.api.SkyesightClipPlane;
import com.skyeshade.skyesight.api.SkyesightRenderMode;
import org.joml.Matrix4f;

/**
 * A camera view created through {@link SkyesightApi}, with the extra controls portal-style effects need: a clip
 * plane and a projection override. Same threading as {@link SkyesightCameraView}: render thread only.
 */
public interface SkyesightViewHandle extends SkyesightCameraView {
    /** The mode the view was created with. */
    SkyesightRenderMode renderMode();

    /**
     * Uses {@code clipPlane} as the near plane (an oblique projection), so only what lies on its positive side is
     * drawn. Keep the camera on the negative side. This is how a portal view hides what's behind the exit.
     */
    void setClipPlane(SkyesightClipPlane clipPlane);

    /** Stops clipping. */
    void clearClipPlane();

    /** The current clip plane, or null. */
    SkyesightClipPlane clipPlane();

    /** Renders with {@code projectionMatrix} instead of the one derived from fov and size, e.g. an oblique frustum. */
    void setProjectionOverride(Matrix4f projectionMatrix);

    /** Goes back to the projection derived from fov and size. */
    void clearProjectionOverride();

    /** The current override, or null when the view uses its own projection. */
    Matrix4f projectionOverride();
}
