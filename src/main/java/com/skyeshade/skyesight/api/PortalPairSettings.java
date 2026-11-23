package com.skyeshade.skyesight.api;

import java.util.Objects;

/**
 * Everything about a pair besides where its endpoints are. Build it with {@link #defaults()} and the
 * {@code with...} methods, or through {@link PortalDefinition.Builder}.
 * <p>
 * {@code renderBackface} is derived from the sidedness and kept for older callers. {@code sourceTag} is a free-form
 * label (at most 256 characters) for your own bookkeeping. {@code entitySplicing} draws the part of an entity
 * that pokes through one endpoint coming out of the other; it's render-only and off by default.
 * {@code interaction} says what players can do through the windows; {@link PortalInteraction#NONE} by default.
 */
public record PortalPairSettings(PortalAperture apertureA, PortalAperture apertureB,
                                 PortalRenderSettings renderA, PortalRenderSettings renderB,
                                 boolean renderBackface, String sourceTag,
                                 PortalSidedness sidednessA, PortalSidedness sidednessB,
                                 PortalDirectionality directionality, boolean entitySplicing,
                                 PortalInteraction interaction) {
    /** Everything except interaction, which stays {@link PortalInteraction#NONE}. */
    public PortalPairSettings(PortalAperture apertureA, PortalAperture apertureB,
                              PortalRenderSettings renderA, PortalRenderSettings renderB,
                              boolean renderBackface, String sourceTag,
                              PortalSidedness sidednessA, PortalSidedness sidednessB,
                              PortalDirectionality directionality, boolean entitySplicing) {
        this(apertureA, apertureB, renderA, renderB, renderBackface, sourceTag, sidednessA, sidednessB, directionality,
                entitySplicing, PortalInteraction.NONE);
    }
    /** Everything except entity splicing and interaction, which stay off. */
    public PortalPairSettings(PortalAperture apertureA, PortalAperture apertureB,
                              PortalRenderSettings renderA, PortalRenderSettings renderB,
                              boolean renderBackface, String sourceTag,
                              PortalSidedness sidednessA, PortalSidedness sidednessB,
                              PortalDirectionality directionality) {
        this(apertureA, apertureB, renderA, renderB, renderBackface, sourceTag, sidednessA, sidednessB, directionality, false);
    }
    /** Both endpoints {@code renderBackface ? BOTH : FRONT_ONLY}, two-way, no splicing. */
    public PortalPairSettings(PortalAperture apertureA, PortalAperture apertureB,
                              PortalRenderSettings renderA, PortalRenderSettings renderB,
                              boolean renderBackface, String sourceTag) {
        this(apertureA, apertureB, renderA, renderB, renderBackface, sourceTag,
                renderBackface ? PortalSidedness.BOTH : PortalSidedness.FRONT_ONLY,
                renderBackface ? PortalSidedness.BOTH : PortalSidedness.FRONT_ONLY, PortalDirectionality.TWO_WAY);
    }
    public PortalPairSettings {
        Objects.requireNonNull(apertureA);
        Objects.requireNonNull(apertureB);
        Objects.requireNonNull(renderA);
        Objects.requireNonNull(renderB);
        Objects.requireNonNull(sourceTag);
        Objects.requireNonNull(sidednessA);
        Objects.requireNonNull(sidednessB);
        Objects.requireNonNull(directionality);
        Objects.requireNonNull(interaction);
        // Compatibility accessor; endpoint sidedness is authoritative.
        renderBackface = sidednessA != PortalSidedness.FRONT_ONLY || sidednessB != PortalSidedness.FRONT_ONLY;
        if (sourceTag.length() > 256) throw new IllegalArgumentException("Source tag too long");
        if (renderA.stencilMask() != null || renderB.stencilMask() != null)
            throw new IllegalArgumentException("Server pairs use PortalAperture, not a client-only texture mask");
    }

    /** Rectangular, two-way, both sides open, default render settings, splicing off. */
    public static PortalPairSettings defaults() {
        return new PortalPairSettings(PortalAperture.RECTANGLE, PortalAperture.RECTANGLE,
                PortalRenderSettings.defaults(), PortalRenderSettings.defaults(), true, "api");
    }

    /** A copy with an aperture for each endpoint. */
    public PortalPairSettings withApertures(PortalAperture a, PortalAperture b) {
        return new PortalPairSettings(a, b, renderA, renderB, renderBackface, sourceTag, sidednessA, sidednessB, directionality, entitySplicing, interaction);
    }

    /** A copy with render settings for each direction. Masks aren't allowed here. */
    public PortalPairSettings withRenderSettings(PortalRenderSettings a, PortalRenderSettings b) {
        return new PortalPairSettings(apertureA, apertureB, a, b, renderBackface, sourceTag, sidednessA, sidednessB, directionality, entitySplicing, interaction);
    }

    /** A copy with a different label. */
    public PortalPairSettings withSourceTag(String sourceTag) {
        return new PortalPairSettings(apertureA, apertureB, renderA, renderB, renderBackface, sourceTag, sidednessA, sidednessB, directionality, entitySplicing, interaction);
    }

    /** Shorthand for {@link #withSides} with BOTH (true) or FRONT_ONLY (false) on both endpoints. */
    public PortalPairSettings withRenderBackface(boolean renderBackface) {
        return withSides(renderBackface ? PortalSidedness.BOTH : PortalSidedness.FRONT_ONLY,
                renderBackface ? PortalSidedness.BOTH : PortalSidedness.FRONT_ONLY);
    }

    /** Sidedness of endpoint A ({@code fromA}) or B. */
    public PortalSidedness sides(boolean fromA) { return fromA ? sidednessA : sidednessB; }

    /** Aperture of endpoint A ({@code fromA}) or B. */
    public PortalAperture aperture(boolean fromA) { return fromA ? apertureA : apertureB; }

    /** A copy with sidedness for each endpoint. */
    public PortalPairSettings withSides(PortalSidedness a, PortalSidedness b) {
        return new PortalPairSettings(apertureA, apertureB, renderA, renderB,
                a != PortalSidedness.FRONT_ONLY || b != PortalSidedness.FRONT_ONLY, sourceTag, a, b, directionality, entitySplicing, interaction);
    }

    /** A copy with different open directions. */
    public PortalPairSettings withDirectionality(PortalDirectionality directionality) {
        return new PortalPairSettings(apertureA, apertureB, renderA, renderB, renderBackface,
                sourceTag, sidednessA, sidednessB, directionality, entitySplicing, interaction);
    }

    /** A copy with entity splicing switched on or off. */
    public PortalPairSettings withEntitySplicing(boolean entitySplicing) {
        return new PortalPairSettings(apertureA, apertureB, renderA, renderB, renderBackface,
                sourceTag, sidednessA, sidednessB, directionality, entitySplicing, interaction);
    }

    /** A copy with a different interaction level. */
    public PortalPairSettings withInteraction(PortalInteraction interaction) {
        return new PortalPairSettings(apertureA, apertureB, renderA, renderB, renderBackface,
                sourceTag, sidednessA, sidednessB, directionality, entitySplicing, interaction);
    }
}
