package com.skyeshade.skyesight.client.network;

import com.skyeshade.skyesight.client.portal.PortalInteractionClient;
import com.skyeshade.skyesight.client.portal.PortalRegionClient;
import com.skyeshade.skyesight.client.transition.TraversalPortalClient;
import com.skyeshade.skyesight.client.world.SkyesightClientDimensionMetadata;
import com.skyeshade.skyesight.network.*;

/** Handlers for every clientbound payload, installed by the client entry point. */
public final class SkyesightClientPayloads {
    private SkyesightClientPayloads() {}

    public static void install() {
        ClientboundPayloadHandlers.install(SkyesightRegionTraversalPayload.TYPE, PortalRegionClient::traverse);
        ClientboundPayloadHandlers.install(SkyesightPortalRegionPayload.TYPE, PortalRegionClient::receive);
        ClientboundPayloadHandlers.install(SkyesightLevelEventPayload.TYPE, SkyesightClientLevelEventHandler::handle);
        ClientboundPayloadHandlers.install(SkyesightPortalMiningPayload.TYPE, PortalInteractionClient::receive);
        ClientboundPayloadHandlers.install(SkyesightTraversalPayload.TYPE, TraversalPortalClient::receive);
        ClientboundPayloadHandlers.install(SkyesightChunkDataPayload.TYPE, SkyesightClientChunkHandler::handleChunkDataOnClient);
        ClientboundPayloadHandlers.install(SkyesightBlockUpdatesPayload.TYPE, SkyesightClientBlockUpdateHandler::handle);
        ClientboundPayloadHandlers.install(SkyesightLightDataPayload.TYPE, SkyesightClientLightDataHandler::handle);
        ClientboundPayloadHandlers.install(SkyesightEntitySnapshotPayload.TYPE, SkyesightClientEntityHandler::handle);
        ClientboundPayloadHandlers.install(SkyesightVisualEntityVanillaPacketPayload.TYPE, SkyesightPortalEntityPacketApplier::handle);
        ClientboundPayloadHandlers.install(SkyesightBlockEventPayload.TYPE, SkyesightClientBlockEventHandler::handle);
        ClientboundPayloadHandlers.install(SkyesightParticlePayload.TYPE, SkyesightClientParticleHandler::handle);
        ClientboundPayloadHandlers.install(SkyesightDimensionMetadataPayload.TYPE, SkyesightClientDimensionMetadata::accept);
        ClientboundPayloadHandlers.install(SkyesightEnvironmentPayload.TYPE, SkyesightClientEnvironmentHandler::handle);
    }
}
