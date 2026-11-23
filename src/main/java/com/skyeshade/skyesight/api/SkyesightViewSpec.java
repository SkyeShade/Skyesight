package com.skyeshade.skyesight.api;

import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;

/**
 * Everything needed to create a camera view with {@link com.skyeshade.skyesight.api.client.SkyesightApi}:
 * an id you choose, the dimension and pose to render from, the terrain distance in chunks, the output size in
 * pixels, the vertical field of view in degrees, the mode and what to draw.
 */
public record SkyesightViewSpec(
        ResourceLocation id,
        ResourceKey<Level> dimension,
        Vec3 position,
        Quaternionf rotation,
        int renderDistanceChunks,
        int width,
        int height,
        float fov,
        SkyesightRenderMode renderMode,
        SkyesightViewRenderOptions renderOptions
) {
}
