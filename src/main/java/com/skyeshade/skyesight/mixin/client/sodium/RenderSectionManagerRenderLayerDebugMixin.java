package com.skyeshade.skyesight.mixin.client.sodium;

import com.skyeshade.skyesight.client.compat.sodium.SodiumForcedRenderList;
import it.unimi.dsi.fastutil.longs.Long2ReferenceMap;
import net.caffeinemc.mods.sodium.client.render.chunk.RenderSection;
import net.caffeinemc.mods.sodium.client.render.chunk.RenderSectionManager;
import net.caffeinemc.mods.sodium.client.render.chunk.lists.SortedRenderLists;
import net.caffeinemc.mods.sodium.client.render.viewport.Viewport;
import net.minecraft.client.Camera;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Sodium 0.6, where createTerrainRenderList returns void. The 0.8 twin is {@link RenderSectionManagerRenderLayerDebugMixin08}. */
@Mixin(value = RenderSectionManager.class, remap = false)
public abstract class RenderSectionManagerRenderLayerDebugMixin {
    @Shadow
    private SortedRenderLists renderLists;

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
            CallbackInfo ci
    ) {
        SortedRenderLists lists = SodiumForcedRenderList.afterCreateTerrainRenderList(
                (RenderSectionManager) (Object) this, this.sectionByPosition, viewport, frame);
        if (lists != null) {
            this.renderLists = lists;
        }
    }
}
