package com.skyeshade.skyesight.client.portal;

import com.skyeshade.skyesight.api.internal.SkyesightPortalRaycast;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Portal directions the local player may act through, per dimension, rebuilt when a pair or region changes. Empty
 * and never built while every pair and region has interaction NONE, so the input hooks cost one boolean check.
 */
public final class PortalInteractionLinksClient {
    private static final Map<ResourceKey<Level>, List<SkyesightPortalRaycast.Link>> LINKS = new HashMap<>();
    private static boolean any;
    private PortalInteractionLinksClient() {}

    public static boolean any() { return any; }

    public static List<SkyesightPortalRaycast.Link> links(ResourceKey<Level> dimension) {
        return any ? LINKS.computeIfAbsent(dimension, PortalInteractionLinksClient::build) : List.of();
    }

    public static void invalidate() {
        LINKS.clear();
        any = PortalPairClient.anyInteraction() || PortalRegionClient.anyInteraction();
    }

    private static List<SkyesightPortalRaycast.Link> build(ResourceKey<Level> dimension) {
        var result = new ArrayList<SkyesightPortalRaycast.Link>();
        PortalPairClient.interactionLinks(dimension, result);
        PortalRegionClient.interactionLinks(dimension, result);
        return List.copyOf(result);
    }
}
