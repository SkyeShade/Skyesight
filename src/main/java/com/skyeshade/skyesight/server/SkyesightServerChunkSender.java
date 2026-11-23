package com.skyeshade.skyesight.server;

import com.skyeshade.skyesight.network.SkyesightChunkDataPayload;
import com.skyeshade.skyesight.network.SkyesightChunkRequestPayload;
import com.skyeshade.skyesight.remote.SkyesightRemoteRadiusPolicy;
import com.skyeshade.skyesight.server.portal.PortalRegionManager;
import net.minecraft.network.protocol.game.ClientboundLevelChunkPacketData;
import net.minecraft.network.protocol.game.ClientboundLightUpdatePacketData;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.chunk.LevelChunk;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import net.neoforged.neoforge.network.PacketDistributor;

public final class SkyesightServerChunkSender {
    private SkyesightServerChunkSender() {
    }

    public static void handleChunkRequest(SkyesightChunkRequestPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (!(context.player() instanceof ServerPlayer player)) return;
            var registration = SkyesightServerRemoteViewRegistry.resolve(player, payload.viewId()).orElse(null);
            if (registration == null || registration.generation() != payload.viewGeneration()
                    || !registration.targetDimension().equals(payload.dimension())) return;
            var level = player.server.getLevel(payload.dimension());
            if (level == null || payload.radius() < 0 || Math.abs((long) payload.centerChunkX()) > 1_875_000
                    || Math.abs((long) payload.centerChunkZ()) > 1_875_000) return;
            var region = PortalRegionManager.forView(payload.viewId());
            // Server-authored regions authorize their own range, independent of vanilla player view distance.
            int maximum = region == null ? Math.max(0, Math.min(32, player.server.getPlayerList().getViewDistance())) : region.renderRadiusChunks();
            int radius = SkyesightRemoteRadiusPolicy.accepted(payload.radius(), maximum);
            SkyesightServerChunkLoader.request(player, level, new SkyesightChunkRequestPayload(payload.viewId(),
                    payload.viewGeneration(), payload.requestSequence(), payload.dimension(), payload.centerChunkX(),
                    payload.centerChunkZ(), radius, payload.chunks(), payload.restHeld()));
        });
    }

    /**
     * Called only by the budgeted scheduler after a nonblocking loaded-chunk lookup.
     */
    static void send(ServerPlayer player, ResourceLocation id, long generation, long sequence, ServerLevel level,
                     int x, int z, int radius, LevelChunk chunk) {
        PacketDistributor.sendToPlayer(player, new SkyesightChunkDataPayload(id, generation, sequence, level.dimension(),
                x, z, radius, chunk.getPos().x, chunk.getPos().z, new ClientboundLevelChunkPacketData(chunk),
                new ClientboundLightUpdatePacketData(chunk.getPos(), level.getLightEngine(), null, null)));
    }
}