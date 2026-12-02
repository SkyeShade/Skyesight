package com.skyeshade.skyesight.network;

import com.skyeshade.skyesight.server.portal.PortalInteractions;
import com.skyeshade.skyesight.server.portal.PortalProxyArmorStandDebugManager;
import com.skyeshade.skyesight.server.SkyesightParticleWatches;
import com.skyeshade.skyesight.server.SkyesightRemoteViewLifecycleHandler;
import com.skyeshade.skyesight.server.SkyesightServerChunkSender;
import com.skyeshade.skyesight.Skyesight;
import com.skyeshade.skyesight.SkyesightDebugConfig;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

public final class SkyesightPayloads {
    private SkyesightPayloads() {}

    public static void register(RegisterPayloadHandlersEvent event) {
        if (SkyesightDebugConfig.SOURCE_MAP) {
            Skyesight.LOGGER.info("[Skyesight] Registering network payloads");
        }

        PayloadRegistrar registrar = event.registrar(Skyesight.MODID)
                .versioned("17");

        registrar.playToClient(SkyesightRegionTraversalPayload.TYPE, SkyesightRegionTraversalPayload.STREAM_CODEC, ClientboundPayloadHandlers.dispatch(SkyesightRegionTraversalPayload.TYPE));

        registrar.playToClient(SkyesightPortalRegionPayload.TYPE, SkyesightPortalRegionPayload.STREAM_CODEC, ClientboundPayloadHandlers.dispatch(SkyesightPortalRegionPayload.TYPE));

        registrar.playToServer(SkyesightPortalInteractionPayload.TYPE, SkyesightPortalInteractionPayload.STREAM_CODEC,
                (payload, context) -> context.enqueueWork(() -> {
                    if (context.player() instanceof ServerPlayer player)
                        PortalInteractions.handle(player, payload);
                }));
        registrar.playToClient(SkyesightLevelEventPayload.TYPE, SkyesightLevelEventPayload.STREAM_CODEC, ClientboundPayloadHandlers.dispatch(SkyesightLevelEventPayload.TYPE));
        registrar.playToClient(SkyesightPortalMiningPayload.TYPE, SkyesightPortalMiningPayload.STREAM_CODEC, ClientboundPayloadHandlers.dispatch(SkyesightPortalMiningPayload.TYPE));

        registrar.playToClient(SkyesightTraversalPayload.TYPE, SkyesightTraversalPayload.STREAM_CODEC, ClientboundPayloadHandlers.dispatch(SkyesightTraversalPayload.TYPE));

        registrar.playToServer(SkyesightParticleWatchPayload.TYPE, SkyesightParticleWatchPayload.STREAM_CODEC,
                (payload, context) -> context.enqueueWork(() -> {
                    if (context.player() instanceof ServerPlayer player)
                        SkyesightParticleWatches.update(player, payload);
                }));

        registrar.playToServer(
                SkyesightChunkRequestPayload.TYPE,
                SkyesightChunkRequestPayload.STREAM_CODEC,
                SkyesightServerChunkSender::handleChunkRequest
        );
        registrar.playToServer(
                SkyesightRemoteViewLifecyclePayload.TYPE,
                SkyesightRemoteViewLifecyclePayload.STREAM_CODEC,
                SkyesightRemoteViewLifecycleHandler::handle
        );
        registrar.playToServer(
                SkyesightProxyMarkerPayload.TYPE,
                SkyesightProxyMarkerPayload.STREAM_CODEC,
                (payload, context) -> context.enqueueWork(
                        () -> {
                            if (context.player() instanceof ServerPlayer player) {
                                PortalProxyArmorStandDebugManager.handleMarker(payload, player);
                            }
                        }
                )
        );

        registrar.playToClient(SkyesightChunkDataPayload.TYPE, SkyesightChunkDataPayload.STREAM_CODEC, ClientboundPayloadHandlers.dispatch(SkyesightChunkDataPayload.TYPE));
        registrar.playToClient(SkyesightBlockUpdatesPayload.TYPE, SkyesightBlockUpdatesPayload.STREAM_CODEC, ClientboundPayloadHandlers.dispatch(SkyesightBlockUpdatesPayload.TYPE));
        registrar.playToClient(SkyesightLightDataPayload.TYPE, SkyesightLightDataPayload.STREAM_CODEC, ClientboundPayloadHandlers.dispatch(SkyesightLightDataPayload.TYPE));
        registrar.playToClient(SkyesightEntitySnapshotPayload.TYPE, SkyesightEntitySnapshotPayload.STREAM_CODEC, ClientboundPayloadHandlers.dispatch(SkyesightEntitySnapshotPayload.TYPE));
        registrar.playToClient(SkyesightVisualEntityVanillaPacketPayload.TYPE, SkyesightVisualEntityVanillaPacketPayload.STREAM_CODEC, ClientboundPayloadHandlers.dispatch(SkyesightVisualEntityVanillaPacketPayload.TYPE));
        registrar.playToClient(SkyesightBlockEventPayload.TYPE, SkyesightBlockEventPayload.STREAM_CODEC, ClientboundPayloadHandlers.dispatch(SkyesightBlockEventPayload.TYPE));
        registrar.playToClient(SkyesightParticlePayload.TYPE, SkyesightParticlePayload.STREAM_CODEC, ClientboundPayloadHandlers.dispatch(SkyesightParticlePayload.TYPE));
        registrar.playToClient(SkyesightDimensionMetadataPayload.TYPE, SkyesightDimensionMetadataPayload.STREAM_CODEC, ClientboundPayloadHandlers.dispatch(SkyesightDimensionMetadataPayload.TYPE));
        registrar.playToClient(SkyesightEnvironmentPayload.TYPE, SkyesightEnvironmentPayload.STREAM_CODEC, ClientboundPayloadHandlers.dispatch(SkyesightEnvironmentPayload.TYPE));
    }
}
