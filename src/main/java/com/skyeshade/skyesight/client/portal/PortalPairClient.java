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

    public static boolean anyInteraction() {
        for (var pair : DEFINITIONS.values()) if (pair.settings.interaction() != PortalInteraction.NONE) return true;
        return false;
    }

    /** Open directions of pairs with interaction on, whose source is in {@code dimension}. Same ids and revisions as the server's. */
    public static void interactionLinks(ResourceKey<Level> dimension, List<com.skyeshade.skyesight.api.internal.SkyesightPortalRaycast.Link> out) {
        DEFINITIONS.forEach((owner, pair) -> {
            if (pair.settings.interaction() == PortalInteraction.NONE) return;
            for (boolean fromA : new boolean[]{true, false}) {
                if (!pair.settings.directionality().allows(fromA)) continue;
                var source = fromA ? pair.a : pair.b;
                if (!source.dimension().equals(dimension)) continue;
                var aperture = pair.settings.aperture(fromA);
                out.add(new com.skyeshade.skyesight.api.internal.SkyesightPortalRaycast.Link(
                        ResourceLocation.parse(SkyesightPortalPairPayload.portalId(owner, fromA)), REVISIONS.get(owner),
                        source, fromA ? pair.b : pair.a, opening(aperture, source),
                        pair.settings.sides(fromA), pair.settings.interaction()));
            }
        });
    }

    /**
     * Where a ray may pass: the drawn mask when the texture is loaded, so nothing is reached through the corners of an
     * oval. The server keeps the grid, which only ever allows more.
     */
    private static java.util.function.Predicate<net.minecraft.world.phys.Vec3> opening(
            com.skyeshade.skyesight.api.PortalAperture aperture, com.skyeshade.skyesight.api.PortalEndpoint source) {
        if (aperture.texture() != null) {
            var mask = PortalStencilMaskCache.get(PortalStencilMask.alphaBinary(
                    com.skyeshade.skyesight.api.client.SkyesightApertureTextures.resolve(aperture.texture())));
            if (mask != null) return local -> {
                double u = local.x / source.width() + .5, v = .5 - local.y / source.height();
                return u >= 0 && u < 1 && v >= 0 && v < 1 && mask.isSolid((int) (u * mask.width()), (int) (v * mask.height()));
            };
        }
        return local -> aperture.contains(source, local);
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

    /** A texture aperture draws through its texture when this client has it, and through its grid otherwise. */
    private static PortalStencilMask stencil(com.skyeshade.skyesight.api.PortalAperture aperture) {
        if (aperture.texture() != null) {
            var mask = PortalStencilMask.alphaBinary(
                    com.skyeshade.skyesight.api.client.SkyesightApertureTextures.resolve(aperture.texture()));
            if (PortalStencilMaskCache.get(mask) != null) return mask;
        }
        return PortalStencilMask.aperture(aperture);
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
            PortalInteractionLinksClient.invalidate();
            // Splicing and interaction are read per frame or per action. Re-registering the views for them would
            // restart their streams for nothing.
            if (old != null && old.a.equals(message.a()) && old.b.equals(message.b())
                    && old.settings.withEntitySplicing(settings.entitySplicing()).withInteraction(settings.interaction())
                    .equals(settings)) return;
            PortalViews.registerPortalPair(a, message.a(), b, message.b(),
                    settings.renderA().withStencilMask(stencil(settings.apertureA())),
                    settings.renderB().withStencilMask(stencil(settings.apertureB())),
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
        PortalInteractionLinksClient.invalidate();
    }

    @SubscribeEvent public static void logout(ClientPlayerNetworkEvent.LoggingOut event) {
        RecursivePortalRenderer.close();
        for (UUID id : REVISIONS.keySet())
            PortalViews.removePortalPair(SkyesightPortalPairPayload.portalId(id, true), SkyesightPortalPairPayload.portalId(id, false));
        DEFINITIONS.clear(); REVISIONS.clear();
        PortalSpliceLinks.invalidate();
        PortalInteractionLinksClient.invalidate();
    }
}
