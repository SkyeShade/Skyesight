package com.skyeshade.skyesight.client.render.entity;

import com.skyeshade.skyesight.api.PortalAperture;
import com.skyeshade.skyesight.api.PortalEndpoint;
import com.skyeshade.skyesight.api.PortalRegionDefinition;
import com.skyeshade.skyesight.api.PortalSidedness;
import net.minecraft.resources.ResourceLocation;

import java.util.Objects;

/**
 * One portal direction entities can be spliced through: the opening on this side, where it maps to, and
 * the id of the opposite direction. Exactly one of {@code aperture} (finite pair) or {@code region} is set.
 * A region endpoint is only a 64x64 stand-in centred on the region origin; its real opening is the strip set.
 */
public record PortalSpliceLink(ResourceLocation id, ResourceLocation pairedId, PortalEndpoint source, PortalEndpoint target,
                               PortalAperture aperture, PortalRegionDefinition region, PortalSidedness sidedness) {
    public PortalSpliceLink {
        Objects.requireNonNull(id); Objects.requireNonNull(pairedId);
        Objects.requireNonNull(source); Objects.requireNonNull(target); Objects.requireNonNull(sidedness);
        if ((aperture == null) == (region == null)) throw new IllegalArgumentException("Exactly one opening kind");
    }

    public static PortalSpliceLink finite(ResourceLocation id, ResourceLocation pairedId, PortalEndpoint source,
                                          PortalEndpoint target, PortalAperture aperture, PortalSidedness sidedness) {
        return new PortalSpliceLink(id, pairedId, source, target, aperture, null, sidedness);
    }

    /** {@code d} is already oriented for this direction, i.e. the reversed definition for the return view. */
    public static PortalSpliceLink region(PortalRegionDefinition d, ResourceLocation view, ResourceLocation opposite) {
        return new PortalSpliceLink(view, opposite,
                d.source().endpoint(view.toString(), d.source().origin(), 64),
                d.destination().endpoint(opposite.toString(), d.destination().origin(), 64),
                null, d, d.sidedness());
    }
}
