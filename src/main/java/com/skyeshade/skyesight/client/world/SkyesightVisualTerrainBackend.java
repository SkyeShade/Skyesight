package com.skyeshade.skyesight.client.world;

import net.minecraft.client.Camera;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.core.BlockPos;
import org.joml.Matrix4f;

import java.util.Set;

public interface SkyesightVisualTerrainBackend extends AutoCloseable {
    void onChunkStatusAdded(int chunkX, int chunkZ);

    void onChunkStatusRemoved(int chunkX, int chunkZ);

    void scheduleTerrainUpdate();

    void scheduleBlockUpdate(BlockPos pos);

    void scheduleChunkRebuild(int chunkX, int chunkZ, boolean important);

    void renderTerrain(
            Camera camera,
            Frustum frustum,
            Matrix4f modelMatrix,
            Matrix4f projectionMatrix,
            int chunkRadius,
            boolean renderTranslucent
    );

    /**
     * As above, with the view's frustum narrowed to its aperture ({@code null} for the whole screen). Backends that
     * do not use it draw with {@code frustum} as before.
     */
    default void renderTerrain(
            Camera camera,
            Frustum frustum,
            Frustum apertureFrustum,
            Matrix4f apertureCullMatrix,
            Matrix4f modelMatrix,
            Matrix4f projectionMatrix,
            int chunkRadius,
            boolean renderTranslucent
    ) {
        renderTerrain(camera, frustum, modelMatrix, projectionMatrix, chunkRadius, renderTranslucent);
    }

    int visibleChunkCount();
    Set<BlockPos> visibleTerrainSections();

    @Override
    void close();
}
