package com.skyeshade.skyesight.client.network;

import com.skyeshade.skyesight.client.portal.PortalPairClient;
import com.skyeshade.skyesight.client.portal.PortalRegionClient;
import com.skyeshade.skyesight.client.portal.SecondaryBlockCracks;
import com.skyeshade.skyesight.client.world.SkyesightClientDimensionMetadata;
import com.skyeshade.skyesight.network.*;

/** Handlers for every clientbound payload, installed by the client entry point. */
public final class SkyesightClientPayloads {
    private SkyesightClientPayloads() {}

    public static void install() {
        ClientboundPayloadHandlers.install(SkyesightPortalRegionPayload.TYPE, PortalRegionClient::receive);
        ClientboundPayloadHandlers.install(SkyesightLevelEventPayload.TYPE, SkyesightClientLevelEventHandler::handle);
        ClientboundPayloadHandlers.install(SkyesightPortalBreakPayload.TYPE, SkyesightClientLevelEventHandler::handlePortalBreak);
        ClientboundPayloadHandlers.install(SkyesightPortalMiningPayload.TYPE, SecondaryBlockCracks::receive);
        ClientboundPayloadHandlers.install(SkyesightPortalPairPayload.TYPE, PortalPairClient::receive);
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
