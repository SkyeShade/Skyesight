package com.skyeshade.skyesight.client.compat.sodium;

import com.skyeshade.skyesight.client.render.PortalSecondaryWorldRenderer;
import com.skyeshade.skyesight.client.render.SkyesightViewDistanceScope;
import com.skyeshade.skyesight.client.render.sodium.SkyesightSodiumRenderContext;
import it.unimi.dsi.fastutil.longs.Long2ReferenceMap;
import net.caffeinemc.mods.sodium.client.render.chunk.RenderSection;
import net.caffeinemc.mods.sodium.client.render.chunk.RenderSectionManager;
import net.caffeinemc.mods.sodium.client.render.chunk.lists.SortedRenderLists;
import net.caffeinemc.mods.sodium.client.render.viewport.Viewport;
import net.minecraft.core.SectionPos;

/**
 * The secondary view's forced render list, shared by the Sodium 0.6 and 0.8 hooks on
 * createTerrainRenderList (0.8 made it return a boolean, so each version has its own mixin).
 */
public final class SodiumForcedRenderList {
    private SodiumForcedRenderList() {}

    /** @return lists the 0.6 hook stores in renderLists, or null when nothing needs storing */
    public static SortedRenderLists afterCreateTerrainRenderList(
            RenderSectionManager manager,
            Long2ReferenceMap<RenderSection> sectionByPosition,
            Viewport viewport,
            int frame
    ) {
        if (!SkyesightSodiumRenderContext.isActive()
                || !PortalSecondaryWorldRenderer.sodiumForceRemoteRenderListEnabled()) {
            return null;
        }

        SectionPos center = viewport.getChunkCoord();
        int radius = SkyesightViewDistanceScope.resolve(
                PortalSecondaryWorldRenderer.sodiumForceRemoteRenderListRadius());
        int forcedFrame = frame + 1_000_000;
        Object collector = SodiumSectionCollectors.create(forcedFrame);

        try (SkyesightSodiumRenderContext.Scope ignored =
                     SkyesightSodiumRenderContext.pushForceRenderListConstruction()) {
            for (RenderSection section : sectionByPosition.values()) {
                SectionPos position = section.getPosition();

                if (Math.abs(position.getX() - center.getX()) > radius
                        || Math.abs(position.getZ() - center.getZ()) > radius) {
                    continue;
                }

                if (section.isBuilt() && (section.getFlags() & 1) != 0) {
                    SodiumSectionCollectors.visit(collector, section);
                }
            }
        }

        return SodiumSectionCollectors.installForFrame(manager, collector, viewport);
    }
}
