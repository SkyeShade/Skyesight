package com.skyeshade.skyesight.client.render.entity;

import com.skyeshade.skyesight.client.portal.PortalPairClient;
import com.skyeshade.skyesight.client.portal.PortalRegionClient;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Per-dimension splice links, rebuilt only when a pair or region definition changes. Empty, and never
 * built, while no pair or region has splicing on, so the render hooks cost one boolean check.
 */
public final class PortalSpliceLinks {
    private static final Map<ResourceKey<Level>, List<PortalSpliceLink>> ENTERING = new HashMap<>();
    private static final Map<ResourceKey<Level>, List<PortalSpliceLink>> EXITS = new HashMap<>();
    private static boolean any;
    private PortalSpliceLinks() {}

    public static boolean any() { return any; }

    /** Directions an entity in {@code dimension} can poke into: open, and allowed by the pair's directionality. */
    public static List<PortalSpliceLink> entering(ResourceKey<Level> dimension) {
        return any ? ENTERING.computeIfAbsent(dimension, d -> build(d, false)) : List.of();
    }

    /** Every endpoint in {@code dimension} something can come out of, including exit-only ones. */
    public static List<PortalSpliceLink> exits(ResourceKey<Level> dimension) {
        return any ? EXITS.computeIfAbsent(dimension, d -> build(d, true)) : List.of();
    }

    public static void invalidate() {
        ENTERING.clear(); EXITS.clear();
        any = PortalPairClient.anySplicing() || PortalRegionClient.anySplicing();
    }

    private static List<PortalSpliceLink> build(ResourceKey<Level> dimension, boolean includeExits) {
        var result = new ArrayList<PortalSpliceLink>();
        PortalPairClient.spliceLinks(dimension, includeExits, result);
        PortalRegionClient.spliceLinks(dimension, includeExits, result);
        return List.copyOf(result);
    }
}
