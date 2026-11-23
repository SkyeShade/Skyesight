package com.skyeshade.skyesight.client.debug;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.skyeshade.skyesight.Skyesight;
import com.skyeshade.skyesight.SkyesightNativeVisualEntityRoutingDebug;
import com.skyeshade.skyesight.api.internal.RegisteredPortalView;
import com.skyeshade.skyesight.client.portal.PortalDirectStencilRenderer;
import com.skyeshade.skyesight.client.world.SkyesightMultipartEntityDebug;
import com.skyeshade.skyesight.client.world.SkyesightPortalEntityPool;
import com.skyeshade.skyesight.client.world.SkyesightVisualParticleWatch;
import com.skyeshade.skyesight.client.world.SkyesightVisualWorldManager;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RegisterClientCommandsEvent;

/** Debug reports about this client's visual worlds; they never existed on a dedicated server. */
@EventBusSubscriber(modid = Skyesight.MODID, value = Dist.CLIENT)
public final class SkyesightClientDebugCommands {
    private static final SkyesightNativeVisualEntityRoutingDebug.LiveCounts LIVE = new SkyesightNativeVisualEntityRoutingDebug.LiveCounts() {
        @Override public boolean poolRenderingEnabled() {
            return PortalDirectStencilRenderer.portalEntityPoolRenderingEnabled();
        }

        @Override public int portalEntityPoolCount(RegisteredPortalView view) {
            return SkyesightPortalEntityPool.count(view.id(), view.target().dimension());
        }

        @Override public int snapshotStoreCount(ResourceLocation viewId) {
            var world = SkyesightVisualWorldManager.get(viewId);
            if (world == null || world.isClosed()) return 0;
            int count = 0;
            for (var visual : world.entityStore().entities())
                if (visual != null && visual.entity() != null && !visual.entity().isRemoved()) count++;
            return count;
        }
    };

    private SkyesightClientDebugCommands() {}

    @SubscribeEvent
    public static void register(RegisterClientCommandsEvent event) {
        var particleWatchBlock = Commands.argument("z", IntegerArgumentType.integer())
                .executes(context -> report(context, "particle-watch-block", SkyesightVisualParticleWatch.set(
                        ResourceLocation.parse(StringArgumentType.getString(context, "viewId")),
                        new BlockPos(IntegerArgumentType.getInteger(context, "x"), IntegerArgumentType.getInteger(context, "y"),
                                IntegerArgumentType.getInteger(context, "z")))));
        var particleWatch = Commands.literal("particle-watch-block")
                .then(Commands.literal("clear")
                        .executes(context -> report(context, "particle-watch-block", SkyesightVisualParticleWatch.clear())))
                .then(Commands.argument("viewId", StringArgumentType.word())
                        .then(Commands.argument("x", IntegerArgumentType.integer())
                                .then(Commands.argument("y", IntegerArgumentType.integer()).then(particleWatchBlock))));
        event.getDispatcher().register(Commands.literal("skyesightclient")
                .then(Commands.literal("debug")
                        .then(Commands.literal("portal-entity-pool")
                                .then(Commands.literal("status").executes(context -> report(context, "portal-entity-pool",
                                        SkyesightNativeVisualEntityRoutingDebug.status(LIVE)))))
                        .then(Commands.literal("multipart-entities")
                                .then(Commands.literal("status").executes(context -> report(context, "multipart-entities",
                                        SkyesightMultipartEntityDebug.status()))))
                        .then(particleWatch)));
    }

    private static int report(CommandContext<CommandSourceStack> context, String name, String status) {
        context.getSource().sendSuccess(() -> Component.literal("[Skyesight] Debug " + name + ": " + status), false);
        Skyesight.LOGGER.info("[Skyesight] Debug {}: {}", name, status);
        return 1;
    }
}
