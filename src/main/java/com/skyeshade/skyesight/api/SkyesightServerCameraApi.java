package com.skyeshade.skyesight.api;

import com.skyeshade.skyesight.server.SkyesightRemoteViewLifecycleHandler;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;

/**
 * Server-side cleanup for camera views a client opened through
 * {@link com.skyeshade.skyesight.api.client.SkyesightCameraApi}. Call on the server thread.
 */
public final class SkyesightServerCameraApi {
    private SkyesightServerCameraApi() {}
    /**
     * Drops the server's chunk and entity streaming for that player's view, e.g. when your item or
     * ability that opened it goes away. The client view itself is closed client-side.
     */
    public static void close(ServerPlayer player, ResourceLocation viewId) {
        if (player != null && viewId != null) SkyesightRemoteViewLifecycleHandler.removeView(player, viewId);
    }
}
