package com.skyeshade.skyesight.client.render.vanilla;

import net.minecraft.client.Camera;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.culling.Frustum;
import org.joml.Matrix4f;

public interface LevelRendererSecondaryTerrainBridge {
    /**
     * @param frustum the view's full frustum, for the occlusion graph
     * @param apertureFrustum the frustum narrowed to the view's aperture, or {@code null}; when given it alone picks
     *                        the sections to draw
     * @param apertureCullMatrix the clip matrix behind {@code apertureFrustum}, to notice when it changes
     */
    void skyesight$setupSecondaryTerrain(Camera camera, Frustum frustum, Frustum apertureFrustum,
                                         Matrix4f apertureCullMatrix, boolean spectator);

    void skyesight$compileSecondarySections(Camera camera);

    void skyesight$renderSecondarySectionLayer(
            RenderType renderType,
            double cameraX,
            double cameraY,
            double cameraZ,
            Matrix4f modelView,
            Matrix4f projection
    );
}
