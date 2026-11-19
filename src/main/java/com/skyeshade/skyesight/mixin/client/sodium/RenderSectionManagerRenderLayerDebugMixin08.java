package com.skyeshade.skyesight.mixin.client.sodium;

import com.skyeshade.skyesight.client.compat.sodium.SodiumForcedRenderList;
import it.unimi.dsi.fastutil.longs.Long2ReferenceMap;
import net.caffeinemc.mods.sodium.client.render.chunk.RenderSection;
import net.caffeinemc.mods.sodium.client.render.chunk.RenderSectionManager;
import net.caffeinemc.mods.sodium.client.render.viewport.Viewport;
import net.minecraft.client.Camera;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Sodium 0.8, where createTerrainRenderList returns whether the graph needs another pass and the
 * render lists are built afterwards from sectionCollector, which the forced list replaces.
 */
@Mixin(value = RenderSectionManager.class, remap = false)
public abstract class RenderSectionManagerRenderLayerDebugMixin08 {
    @Shadow
    private Long2ReferenceMap<RenderSection> sectionByPosition;

    @Inject(
            method = "createTerrainRenderList",
            at = @At("RETURN")
    )
    private void skyesight$recordCreateTerrainRenderListReturn(
            Camera camera,
            Viewport viewport,
            int frame,
            boolean spectator,
            CallbackInfoReturnable<Boolean> cir
    ) {
        SodiumForcedRenderList.afterCreateTerrainRenderList(
                (RenderSectionManager) (Object) this, this.sectionByPosition, viewport, frame);
    }
}
