package com.skyeshade.skyesight.client.portal;

import com.skyeshade.skyesight.api.client.SkyesightPortalOpenings;
import net.minecraft.resources.ResourceLocation;

import java.util.UUID;

/** The opening of the endpoint a pair view is drawn in; views that aren't pair views are always fully open. */
final class PairViewOpenings {
    private static final String PREFIX = "pair_";

    private PairViewOpenings() {
    }

    /** Pair view ids are {@code skyesight:pair_<uuid>_a} for the view drawn in endpoint A, {@code _b} for B. */
    static float opening(ResourceLocation viewId) {
        if (viewId == null || !"skyesight".equals(viewId.getNamespace())) return 1F;
        String path = viewId.getPath();
        if (!path.startsWith(PREFIX) || path.length() < PREFIX.length() + 38) return 1F;
        boolean endpointA = path.endsWith("_a");
        if (!endpointA && !path.endsWith("_b")) return 1F;
        try {
            return SkyesightPortalOpenings.opening(UUID.fromString(path.substring(PREFIX.length(), path.length() - 2)), endpointA);
        } catch (IllegalArgumentException e) {
            return 1F;
        }
    }
}
