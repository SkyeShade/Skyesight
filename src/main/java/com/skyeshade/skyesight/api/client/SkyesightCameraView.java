package com.skyeshade.skyesight.api.client;

import com.skyeshade.skyesight.api.*;

import com.mojang.blaze3d.pipeline.TextureTarget;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;

/**
 * A camera that renders a world view into a texture it owns. Render thread only.
 * <p>
 * Call {@link #render} once per frame you want a fresh image, then sample {@link #output()}. The backing target
 * can be recreated after a resize, so fetch the output each time instead of keeping the target.
 */
public interface SkyesightCameraView extends AutoCloseable {
    /** The id the view was created with. */
    ResourceLocation id();

    /** The dimension it renders. */
    ResourceKey<Level> dimension();

    /** The camera pose, which you can change between renders. */
    SkyesightViewCamera camera();

    /** Moves and turns the camera in one call. */
    default void setCamera(Vec3 position, Quaternionf rotation) {
        camera().setPosition(position);
        camera().setRotation(rotation);
    }

    /** Switches the rendered dimension. Chunks for the new one stream in over the next frames. */
    void setDimension(ResourceKey<Level> dimension);

    /** Terrain draw distance in chunks. */
    int renderDistanceChunks();

    /**
     * Sets the secondary terrain draw distance for available chunks (minimum 1).
     * Applied on the next render, including growth and shrink; chunk loading is asynchronous.
     * Does not change the player's render-distance option.
     */
    void setRenderDistance(int renderDistanceChunks);

    /**
     * Caps this camera's remote load radius, including its preload ring. Minimum 1.
     * Defaults to unlimited; does not change other views or the terrain draw distance.
     */
    void setRemoteLoadRadiusLimit(int radiusChunks);

    /** Vertical field of view in degrees. */
    float fov();

    /** Changes the field of view. */
    void setFov(float fov);

    /** What the view draws. */
    SkyesightViewRenderOptions renderOptions();

    /** Changes what the view draws. */
    void setRenderOptions(SkyesightViewRenderOptions options);

    /** Changes the output size in pixels. The backing target is recreated on the render thread. */
    void resize(int width, int height);

    /** Output width in pixels. */
    int width();

    /** Output height in pixels. */
    int height();

    /**
     * Renders the view for the current client frame and returns the current
     * backing target.
     *
     * <p>The returned target is owned by Skyesight and may be recreated after a
     * resize or renderer lifecycle change. Prefer {@link #output()} for stable
     * texture sampling metadata.
     */
    TextureTarget render(float partialTick);

    /**
     * Returns the current backing target, or {@code null} before the view has
     * created one. Skyesight owns this target; callers must not destroy or
     * resize it.
     */
    TextureTarget textureTarget();

    /**
     * Returns a stable read-only view of the current output texture metadata.
     */
    SkyesightViewOutput output();

    /** True once the view has been closed. */
    boolean isClosed();

    /**
     * Closes the view and frees its target. Destroying it through {@link SkyesightCameraApi#destroy} does this and
     * also forgets the id.
     */
    @Override
    void close();
}
