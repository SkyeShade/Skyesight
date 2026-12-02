package com.skyeshade.skyesight.api.client;

import java.util.Objects;
import java.util.UUID;

/**
 * Lets a mod tell each client how far open a pair's endpoint is, so the view can open with the mod's own portal
 * animation instead of appearing at full size at once. 1 is fully open (the default), 0 hides the view, and anything
 * between shrinks the view about the endpoint's centre. Asked every frame for each visible view, so keep it cheap.
 * <pre>{@code SkyesightPortalOpenings.provider((pair, endpointA) -> MyPortals.openingProgress(pair, endpointA));}</pre>
 */
public final class SkyesightPortalOpenings {
    /** How open endpoint A ({@code endpointA}) or B of the pair with id {@code pairId} is, from 0 to 1. */
    @FunctionalInterface
    public interface Provider {
        float opening(UUID pairId, boolean endpointA);
    }

    private static volatile Provider provider = (pair, endpointA) -> 1F;

    private SkyesightPortalOpenings() {
    }

    /** Replaces the provider. One per game; the last call wins. */
    public static void provider(Provider provider) {
        SkyesightPortalOpenings.provider = Objects.requireNonNull(provider);
    }

    /** How open the endpoint is right now, clamped to 0..1; 1 if the provider fails. */
    public static float opening(UUID pairId, boolean endpointA) {
        try {
            float value = provider.opening(pairId, endpointA);
            return Float.isNaN(value) ? 1F : Math.max(0F, Math.min(1F, value));
        } catch (RuntimeException e) {
            return 1F;
        }
    }
}
