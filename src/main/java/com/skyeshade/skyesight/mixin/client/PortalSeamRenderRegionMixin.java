package com.skyeshade.skyesight.mixin.client;
import com.skyeshade.skyesight.client.portal.PortalSeamFaces;
import net.minecraft.client.renderer.chunk.RenderChunkRegion;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.*;
@Mixin(RenderChunkRegion.class)
public abstract class PortalSeamRenderRegionMixin implements PortalSeamFaces.Dimension {
    @Shadow @Final protected Level level;
    public ResourceKey<Level> skyesight$dimension() { return level.dimension(); }
}
