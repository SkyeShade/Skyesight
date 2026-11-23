package com.skyeshade.skyesight.api.client;

import com.skyeshade.skyesight.api.*;

import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;

import java.util.Optional;

/**
 * The simple way to get a world view rendered into a texture, for screens, lenses, monitors and the like.
 * Call on the render thread. Views last until you destroy them or the player leaves the world; recreate them as
 * needed, nothing is saved.
 */
public final class SkyesightCameraApi {
    private SkyesightCameraApi() {}

    /**
     * A view with a 70 degree field of view, 8 chunks of terrain and default options. An open view with the
     * same id is closed and replaced, so look it up with {@link #get} first if you want to keep it.
     */
    public static SkyesightCameraView create(
            ResourceLocation id,
            ResourceKey<Level> dimension,
            Vec3 position,
            Quaternionf rotation,
            int width,
            int height
    ) {
        return create(
                id,
                dimension,
                position,
                rotation,
                width,
                height,
                70.0F,
                8,
                SkyesightViewRenderOptions.defaults()
        );
    }

    /**
     * A view with every setting given. {@code fov} is the vertical field of view in degrees. An open view
     * with the same id is closed and replaced.
     */
    public static SkyesightCameraView create(
            ResourceLocation id,
            ResourceKey<Level> dimension,
            Vec3 position,
            Quaternionf rotation,
            int width,
            int height,
            float fov,
            int renderDistanceChunks,
            SkyesightViewRenderOptions options
    ) {
        return SkyesightApi.get().createView(new SkyesightViewSpec(
                id,
                dimension,
                position,
                rotation,
                renderDistanceChunks,
                width,
                height,
                fov,
                SkyesightRenderMode.WORLD,
                options
        ));
    }

    /** The view with this id, if it's open. */
    public static Optional<SkyesightCameraView> get(ResourceLocation id) {
        return SkyesightApi.get().getView(id).map(view -> view);
    }

    /** Closes the view. False if there was no such view. */
    public static boolean destroy(ResourceLocation id) {
        return SkyesightApi.get().destroyView(id);
    }
}
