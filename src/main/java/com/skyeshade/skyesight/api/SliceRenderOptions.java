package com.skyeshade.skyesight.api;

import net.minecraft.resources.ResourceLocation;

/**
 * How {@link com.skyeshade.skyesight.api.client.FrozenEntityVisual} draws the cut face of a sliced entity.
 * {@code cap} fills the cut with {@code texture}, which must tile; {@code tilesPerBlock} is how often it repeats
 * per block.
 */
public record SliceRenderOptions(boolean cap, ResourceLocation texture, float tilesPerBlock) {
    /** The glowing cut texture Skyesight ships. */
    public static final ResourceLocation ENERGY_TEXTURE = ResourceLocation.fromNamespaceAndPath("skyesight", "textures/entity/energy_cut.png");
    /** Leave cuts open, so you see into the model. */
    public static final SliceRenderOptions UNCAPPED = new SliceRenderOptions(false, ENERGY_TEXTURE, 2);
    /** Cap cuts with {@link #ENERGY_TEXTURE}. */
    public static final SliceRenderOptions ENERGY_CAP = new SliceRenderOptions(true, ENERGY_TEXTURE, 2);

    public SliceRenderOptions {
        java.util.Objects.requireNonNull(texture);
        if (!Float.isFinite(tilesPerBlock) || tilesPerBlock <= 0) throw new IllegalArgumentException("Positive finite texture density required");
    }
}
