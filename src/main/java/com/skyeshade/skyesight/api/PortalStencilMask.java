package com.skyeshade.skyesight.api;

import net.minecraft.resources.ResourceLocation;

/**
 * The mask a portal view is drawn through. Pairs set this from their {@link PortalAperture} for you and
 * reject a mask in their render settings, so you'll only meet this type if you read settings back. Exactly one of
 * a texture mask, an aperture or a rectangle list is in use.
 */
public record PortalStencilMask(ResourceLocation texture, boolean alphaBinary, PortalAperture aperture,
                                java.util.List<PortalAperture.Rectangle> rectangles) {
    /** A mask made of rectangles in 0..1 coordinates. Regions use this for their moving window. */
    public static PortalStencilMask rectangles(java.util.List<PortalAperture.Rectangle> rectangles) {
        return new PortalStencilMask(ResourceLocation.parse("skyesight:region_mask"),true,null,rectangles);
    }

    /** A mask following an aperture grid. */
    public static PortalStencilMask aperture(PortalAperture shape) {
        return new PortalStencilMask(ResourceLocation.parse("skyesight:server_aperture"), true, shape, null);
    }

    public PortalStencilMask {
        if(rectangles!=null) rectangles=java.util.List.copyOf(rectangles);
        if (texture == null) {
            throw new IllegalArgumentException("Portal stencil mask texture cannot be null");
        }
    }

    /** A mask from a texture: pixels with alpha are open. Client-local debug portals only. */
    public static PortalStencilMask alphaBinary(ResourceLocation texture) {
        return new PortalStencilMask(texture, true, null, null);
    }
}
