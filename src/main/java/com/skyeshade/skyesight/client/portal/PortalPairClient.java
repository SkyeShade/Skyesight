package com.skyeshade.skyesight.client.portal;

import com.skyeshade.skyesight.api.*;
import com.skyeshade.skyesight.client.render.RecursivePortalRenderer;
import com.skyeshade.skyesight.network.SkyesightPortalPairPayload;
import com.skyeshade.skyesight.Skyesight;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;

import java.util.*;

/** Client mirror of the server pair registry; each pair becomes two view-only portal directions. */
@EventBusSubscriber(modid = Skyesight.MODID, value = Dist.CLIENT)
public final class PortalPairClient {
    private static final Map<UUID, Long> REVISIONS = new HashMap<>();
    private static final Map<UUID, PortalPairSettings> DEFINITIONS = new HashMap<>();
    private PortalPairClient() {}

    public static PortalSidedness sides(RegisteredPortalView portal) {
        var regionSides = PortalRegionClient.sides(portal.id());
        if (regionSides != null) return regionSides;
        for (var entry : DEFINITIONS.entrySet()) {
            for (boolean fromA : new boolean[]{true, false})
                if (portal.id().toString().equals(SkyesightPortalPairPayload.portalId(entry.getKey(), fromA)))
                    return entry.getValue().sides(fromA);
        }
        return portal.renderBackface() ? PortalSidedness.BOTH : PortalSidedness.FRONT_ONLY;
    }

    public static void receive(SkyesightPortalPairPayload message) {
        UUID owner = message.owner();
        String a = SkyesightPortalPairPayload.portalId(owner, true), b = SkyesightPortalPairPayload.portalId(owner, false);
        if (message.action() == SkyesightPortalPairPayload.DEFINE) {
            if (message.revision() <= REVISIONS.getOrDefault(owner, -1L)) return;
            var settings = message.settings();
            DEFINITIONS.put(owner, settings);
            SkyesightPortalApi.registerPortalPair(a, message.a(), b, message.b(),
                    settings.renderA().withStencilMask(PortalStencilMask.aperture(settings.apertureA())),
                    settings.renderB().withStencilMask(PortalStencilMask.aperture(settings.apertureB())),
                    true, settings.directionality().allows(false), settings.sourceTag(), true, settings.renderBackface());
            REVISIONS.put(owner, message.revision());
        } else if (message.action() == SkyesightPortalPairPayload.REMOVE) {
            if (message.revision() < REVISIONS.getOrDefault(owner, -1L)) return;
            // Keep a tombstone even if REMOVE precedes DEFINE. An old definition cannot revive it.
            REVISIONS.put(owner, message.revision());
            DEFINITIONS.remove(owner);
            SkyesightPortalApi.removePortalPair(a, b);
        }
    }

    @SubscribeEvent public static void logout(ClientPlayerNetworkEvent.LoggingOut event) {
        RecursivePortalRenderer.close();
        for (UUID id : REVISIONS.keySet())
            SkyesightPortalApi.removePortalPair(SkyesightPortalPairPayload.portalId(id, true), SkyesightPortalPairPayload.portalId(id, false));
        DEFINITIONS.clear(); REVISIONS.clear();
    }
}
