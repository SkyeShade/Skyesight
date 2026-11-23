package com.skyeshade.skyesight.server.portal;

import com.skyeshade.skyesight.api.internal.SkyesightPortalRaycast;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;

import java.util.ArrayList;
import java.util.List;

/** Server-side portal directions players may act through: pairs and regions whose interaction isn't NONE. */
public final class PortalInteractionLinks {
    private PortalInteractionLinks() {}

    public static List<SkyesightPortalRaycast.Link> links(ResourceKey<Level> dimension) {
        var result = new ArrayList<SkyesightPortalRaycast.Link>();
        PortalPairManager.interactionLinks(dimension, result);
        PortalRegionManager.interactionLinks(dimension, result);
        return result;
    }
}
