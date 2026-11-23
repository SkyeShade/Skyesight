package com.skyeshade.skyesight.api.internal;

import com.skyeshade.skyesight.api.*;
import net.minecraft.world.phys.Vec3;
import java.util.function.Predicate;

/** Region membership on canonical frames, independent of the moving render window. */
public record PortalRegionAperture(PortalRegionDefinition definition) implements Predicate<Vec3> {
    @Override public boolean test(Vec3 local) { return definition.shape().contains(local.x,local.y); }
    /** {@code d} is already oriented for this direction; {@code opposite} is the reverse direction's view id. */
    public static SkyesightPortalRaycast.Link link(PortalRegionDefinition d,net.minecraft.resources.ResourceLocation view,
            net.minecraft.resources.ResourceLocation opposite,long revision) {
        return new SkyesightPortalRaycast.Link(view,revision,d.source().endpoint(view.toString(),d.source().origin(),64),
                d.destination().endpoint(opposite.toString(),d.destination().origin(),64),new PortalRegionAperture(d),d.sidedness(),d.interaction());
    }
}
