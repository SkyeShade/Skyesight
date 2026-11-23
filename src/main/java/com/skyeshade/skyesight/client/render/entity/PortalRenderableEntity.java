package com.skyeshade.skyesight.client.render.entity;

import net.minecraft.client.Minecraft;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;

public record PortalRenderableEntity(
        Entity entity,
        ResourceKey<Level> dimension,
        String source,
        Runnable beforeRender,
        Runnable afterRender,
        boolean mainLevelBacked,
        boolean standalonePart,
        int parentEntityId
) {
    public PortalRenderableEntity(
            Entity entity,
            ResourceKey<Level> dimension,
            String source,
            Runnable beforeRender
    ) {
        this(entity, dimension, source, beforeRender, () -> {}, false, false, -1);
    }

    /** Local identity is never rendered from a delayed network sample, including stale old-dimension samples. */
    public static PortalRenderableEntity localPose(PortalRenderableEntity candidate, ResourceKey<Level> dimension) {
        var player = Minecraft.getInstance().player;
        if (player == null || candidate.entity() == null || !candidate.entity().getUUID().equals(player.getUUID())) return candidate;
        if (!player.level().dimension().equals(dimension)) return null;
        return new PortalRenderableEntity(player, dimension, "local-live", null, null, true, false, -1);
    }

    public void prepareForRender() {
        if (this.beforeRender != null) {
            this.beforeRender.run();
        }
    }

    public void finishRender() {
        if (this.afterRender != null) {
            this.afterRender.run();
        }
    }
}
