package com.skyeshade.skyesight.api;

import java.util.Objects;
import java.util.UUID;

/**
 * A complete portal pair: its UUID, both endpoints and its settings. This is the thing you persist and hand
 * to {@link SkyesightPortalApi#register} on every server start. Endpoints are copied in and out, so the definition
 * can't change under you.
 */
public record PortalDefinition(UUID id, PortalEndpoint endpointA, PortalEndpoint endpointB, PortalPairSettings settings) {
    public PortalDefinition {
        Objects.requireNonNull(id); Objects.requireNonNull(endpointA); Objects.requireNonNull(endpointB); Objects.requireNonNull(settings);
        endpointA = copy(endpointA); endpointB = copy(endpointB);
    }
    private static PortalEndpoint copy(PortalEndpoint p) {
        return new PortalEndpoint(p.id(), p.dimension(), p.center(), p.facing(), p.rotation(), p.width(), p.height());
    }
    /** Starts a definition. Pick a UUID that stays the same for this pair across restarts. */
    @Override public PortalEndpoint endpointA() { return copy(endpointA); }
    @Override public PortalEndpoint endpointB() { return copy(endpointB); }
    public static Builder builder(UUID id) { return new Builder(id); }
    /** A builder preloaded with this definition, for changing one thing. */
    public Builder toBuilder() { return builder(id).endpointA(endpointA).endpointB(endpointB).settings(settings); }

    /**
     * Builds a {@link PortalDefinition}. Both endpoints are required; settings default to {@link PortalPairSettings#defaults()}.
     */
    public static final class Builder {
        private final UUID id;
        private PortalEndpoint a, b;
        private PortalPairSettings settings = PortalPairSettings.defaults();
        private Builder(UUID id) { this.id = Objects.requireNonNull(id); }
        /** The first endpoint. */
        public Builder endpointA(PortalEndpoint endpoint) { a = copy(endpoint); return this; }
        /** The second endpoint. */
        public Builder endpointB(PortalEndpoint endpoint) { b = copy(endpoint); return this; }
        /** The same sidedness on both endpoints. */
        public Builder sides(PortalSidedness sides) { return sides(sides, sides); }
        /** Sidedness per endpoint. */
        public Builder sides(PortalSidedness a, PortalSidedness b) { settings = settings.withSides(a, b); return this; }
        /** Which directions are open. */
        public Builder directionality(PortalDirectionality direction) { settings = settings.withDirectionality(direction); return this; }
        /** Draw entities poking through one endpoint coming out of the other. Render-only, off by default. */
        public Builder entitySplicing(boolean enabled) { settings = settings.withEntitySplicing(enabled); return this; }
        /** What players can do through the windows. {@link PortalInteraction#NONE} by default. */
        public Builder interaction(PortalInteraction interaction) { settings = settings.withInteraction(interaction); return this; }
        /** The same aperture on both endpoints. */
        public Builder aperture(PortalAperture aperture) { return apertures(aperture, aperture); }
        /** An aperture per endpoint. */
        public Builder apertures(PortalAperture a, PortalAperture b) { settings = settings.withApertures(a, b); return this; }
        /** Replaces all settings at once. Calls made before this one are overwritten. */
        public Builder settings(PortalPairSettings settings) { this.settings = Objects.requireNonNull(settings); return this; }
        /** The finished definition. Throws if an endpoint is missing. */
        public PortalDefinition build() { return new PortalDefinition(id, a, b, settings); }
    }
}
