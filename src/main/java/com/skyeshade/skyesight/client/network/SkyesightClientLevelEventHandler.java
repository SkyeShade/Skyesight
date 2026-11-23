package com.skyeshade.skyesight.client.network;

import com.skyeshade.skyesight.network.*;

import com.skyeshade.skyesight.client.world.*;
import com.skyeshade.skyesight.remote.SkyesightRemoteViewRegistry;
import com.skyeshade.skyesight.Skyesight;
import net.minecraft.client.Minecraft;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;

import java.util.LinkedHashSet;

/**
 * Native block-break effect in the watched world; no independent debris algorithm.
 */
@EventBusSubscriber(modid = Skyesight.MODID, value = Dist.CLIENT)
public final class SkyesightClientLevelEventHandler {
    private static final LinkedHashSet<String> MAIN_EVENTS = new LinkedHashSet<>();

    @SubscribeEvent
    public static void logout(ClientPlayerNetworkEvent.LoggingOut event) {
        MAIN_EVENTS.clear();
    }

    public static void handle(SkyesightLevelEventPayload payload) {
        if (!SkyesightRemoteViewRegistry.accepts(payload.viewId(), payload.generation(), payload.dimension()))
            return;
        var world = SkyesightVisualWorldManager.getIfCurrent(payload.viewId(), payload.dimension());
        if (world == null || world.isClosed() || payload.eventId() != 2001) return;
        world.destroyProgress().removeBlock(payload.pos());
        var state = Block.stateById(payload.eventParam());
        var mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null) return;
        var particles = SecondaryParticleViews.get(payload.viewId());
        boolean main = particles != null && particles.usesMainParticles();
        // Delivery to the physical engine and to an independent watched engine are separate
        // ownership decisions. A nearby physical event does not populate a visual-world manager.
        if (!payload.vanillaDelivered() && mc.level.dimension().equals(payload.dimension())
                && (main || mc.player.position().distanceToSqr(Vec3.atCenterOf(payload.pos())) < 64 * 64)) {
            String key = payload.dimension().location() + ":" + payload.eventSequence();
            if (MAIN_EVENTS.add(key)) mc.level.addDestroyBlockEffect(payload.pos(), state);
            if (MAIN_EVENTS.size() > 256) MAIN_EVENTS.remove(MAIN_EVENTS.iterator().next());
        }
        if (!main) try (var ignored = SecondaryParticleCapture.push(world.level(), world.particles())) {
            world.level().addDestroyBlockEffect(payload.pos(), state);
        }
    }
}
