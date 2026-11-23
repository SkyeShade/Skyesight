package com.skyeshade.skyesight.client.portal;

import com.skyeshade.skyesight.api.internal.*;
import com.skyeshade.skyesight.api.*;
import com.skyeshade.skyesight.client.render.RecursivePortalRenderer;
import com.skyeshade.skyesight.client.render.entity.PortalSpliceLink;
import com.skyeshade.skyesight.client.render.entity.PortalSpliceLinks;
import com.skyeshade.skyesight.network.SkyesightPortalPairPayload;
import com.skyeshade.skyesight.Skyesight;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;

import java.util.*;

/** Client mirror of the server pair registry; each pair becomes two view-only portal directions. */
@EventBusSubscriber(modid = Skyesight.MODID, value = Dist.CLIENT)
public final class PortalPairClient {
    private record Pair(PortalEndpoint a, PortalEndpoint b, PortalPairSettings settings) {}
    private static final Map<UUID, Long> REVISIONS = new HashMap<>();
    private static final Map<UUID, Pair> DEFINITIONS = new HashMap<>();
    private PortalPairClient() {}

    public static PortalSidedness sides(RegisteredPortalView portal) {
        var regionSides = PortalRegionClient.sides(portal.id());
        if (regionSides != null) return regionSides;
        for (var entry : DEFINITIONS.entrySet()) {
            for (boolean fromA : new boolean[]{true, false})
                if (portal.id().toString().equals(SkyesightPortalPairPayload.portalId(entry.getKey(), fromA)))
                    return entry.getValue().settings.sides(fromA);
        }
        return portal.renderBackface() ? PortalSidedness.BOTH : PortalSidedness.FRONT_ONLY;
    }

    public static boolean anySplicing() {
        for (var pair : DEFINITIONS.values()) if (pair.settings.entitySplicing()) return true;
        return false;
    }

    /** Directions of splicing pairs whose source is in {@code dimension}; exit-only directions on request. */
    public static void spliceLinks(ResourceKey<Level> dimension, boolean includeExits, List<PortalSpliceLink> out) {
        DEFINITIONS.forEach((owner, pair) -> {
            if (!pair.settings.entitySplicing()) return;
            for (boolean fromA : new boolean[]{true, false}) {
                if (!includeExits && !pair.settings.directionality().allows(fromA)) continue;
                var source = fromA ? pair.a : pair.b;
                if (!source.dimension().equals(dimension)) continue;
                out.add(PortalSpliceLink.finite(ResourceLocation.parse(SkyesightPortalPairPayload.portalId(owner, fromA)),
                        ResourceLocation.parse(SkyesightPortalPairPayload.portalId(owner, !fromA)),
                        source, fromA ? pair.b : pair.a, pair.settings.aperture(fromA), pair.settings.sides(fromA)));
            }
        });
    }

    public static void receive(SkyesightPortalPairPayload message) {
        UUID owner = message.owner();
        String a = SkyesightPortalPairPayload.portalId(owner, true), b = SkyesightPortalPairPayload.portalId(owner, false);
        if (message.action() == SkyesightPortalPairPayload.DEFINE) {
            if (message.revision() <= REVISIONS.getOrDefault(owner, -1L)) return;
            var settings = message.settings();
            var old = DEFINITIONS.put(owner, new Pair(message.a(), message.b(), settings));
            REVISIONS.put(owner, message.revision());
            PortalSpliceLinks.invalidate();
            // Splicing is render-only and read per frame. Re-registering the views for it would restart
            // their streams, and entities already tracked by the server would not be sent to them again.
            if (old != null && old.a.equals(message.a()) && old.b.equals(message.b())
                    && old.settings.withEntitySplicing(settings.entitySplicing()).equals(settings)) return;
            PortalViews.registerPortalPair(a, message.a(), b, message.b(),
                    settings.renderA().withStencilMask(PortalStencilMask.aperture(settings.apertureA())),
                    settings.renderB().withStencilMask(PortalStencilMask.aperture(settings.apertureB())),
                    true, settings.directionality().allows(false), settings.sourceTag(), true, settings.renderBackface());
            return;
        } else if (message.action() == SkyesightPortalPairPayload.REMOVE) {
            if (message.revision() < REVISIONS.getOrDefault(owner, -1L)) return;
            // Keep a tombstone even if REMOVE precedes DEFINE. An old definition cannot revive it.
            REVISIONS.put(owner, message.revision());
            DEFINITIONS.remove(owner);
            PortalViews.removePortalPair(a, b);
        }
        PortalSpliceLinks.invalidate();
    }

    @SubscribeEvent public static void logout(ClientPlayerNetworkEvent.LoggingOut event) {
        RecursivePortalRenderer.close();
        for (UUID id : REVISIONS.keySet())
            PortalViews.removePortalPair(SkyesightPortalPairPayload.portalId(id, true), SkyesightPortalPairPayload.portalId(id, false));
        DEFINITIONS.clear(); REVISIONS.clear();
        PortalSpliceLinks.invalidate();
    }
}
