package com.skyeshade.skyesight.server.portal;

import com.skyeshade.skyesight.api.*;
import com.skyeshade.skyesight.network.SkyesightPortalPairPayload;
import com.skyeshade.skyesight.server.SkyesightRemoteViewLifecycleHandler;
import com.skyeshade.skyesight.server.SkyesightServerChunkLoader;
import com.skyeshade.skyesight.Skyesight;
import com.skyeshade.skyesight.api.internal.SkyesightPortalRaycast;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.MinecraftServer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.*;

/** Canonical session-scoped server pair registry, synchronized to every client as view-only portals. */
@EventBusSubscriber(modid = Skyesight.MODID)
public final class PortalPairManager {
    private record Pair(long revision, PortalEndpoint a, PortalEndpoint b, PortalPairSettings settings) {}
    private static final Map<UUID, Pair> PAIRS = new LinkedHashMap<>();
    private static long revision;
    private PortalPairManager() {}

    public static boolean ownsView(ResourceLocation id) {
        if (PortalRegionManager.forView(id) != null) return true;
        for (UUID owner : PAIRS.keySet()) {
            if (id.toString().equals(SkyesightPortalPairPayload.portalId(owner, true))
                    || id.toString().equals(SkyesightPortalPairPayload.portalId(owner, false))) return true;
        }
        return false;
    }
    /** Open directions of pairs with interaction on, whose source is in {@code dimension}. */
    static void interactionLinks(ResourceKey<Level> dimension, List<SkyesightPortalRaycast.Link> out) {
        PAIRS.forEach((owner, pair) -> {
            if (pair.settings.interaction() == PortalInteraction.NONE) return;
            for (boolean fromA : new boolean[]{true, false}) {
                if (!pair.settings.directionality().allows(fromA)) continue;
                var source = fromA ? pair.a : pair.b;
                if (!source.dimension().equals(dimension)) continue;
                var aperture = pair.settings.aperture(fromA);
                out.add(new SkyesightPortalRaycast.Link(ResourceLocation.parse(SkyesightPortalPairPayload.portalId(owner, fromA)),
                        pair.revision, source, fromA ? pair.b : pair.a, local -> aperture.contains(source, local),
                        pair.settings.sides(fromA), pair.settings.interaction()));
            }
        });
    }
    public static PortalDefinition definition(UUID id) {
        var pair = PAIRS.get(id);
        return pair == null ? null : new PortalDefinition(id, pair.a, pair.b, pair.settings);
    }
    public static void registerPair(MinecraftServer server, UUID owner, PortalEndpoint a, PortalEndpoint b) {
        registerPair(server, owner, a, b, PortalPairSettings.defaults());
    }
    public static void registerPair(MinecraftServer server, UUID owner, PortalEndpoint a, PortalEndpoint b, PortalPairSettings settings) {
        if (!server.isSameThread()) throw new IllegalStateException("Portal mutation requires the server thread");
        var old = PAIRS.get(owner);
        if (old != null && old.a.equals(a) && old.b.equals(b) && old.settings.equals(settings)) return;
        var pair = new Pair(++revision, a, b, settings);
        PAIRS.put(owner, pair);
        PacketDistributor.sendToAllPlayers(definition(owner, pair));
    }
    public static void removePair(MinecraftServer server, UUID owner) {
        if (!server.isSameThread()) throw new IllegalStateException("Portal registration requires the server thread");
        Pair pair = PAIRS.remove(owner);
        if (pair == null) return;
        for (var player : server.getPlayerList().getPlayers()) {
            SkyesightRemoteViewLifecycleHandler.removeView(player, ResourceLocation.parse(SkyesightPortalPairPayload.portalId(owner, true)));
            SkyesightRemoteViewLifecycleHandler.removeView(player, ResourceLocation.parse(SkyesightPortalPairPayload.portalId(owner, false)));
        }
        PacketDistributor.sendToAllPlayers(SkyesightPortalPairPayload.remove(owner, pair.revision));
    }
    private static SkyesightPortalPairPayload definition(UUID owner, Pair pair) {
        return SkyesightPortalPairPayload.define(owner, pair.revision, pair.a, pair.b, pair.settings);
    }
    @SubscribeEvent public static void login(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer player)
            PAIRS.forEach((owner, pair) -> PacketDistributor.sendToPlayer(player, definition(owner, pair)));
    }
    @SubscribeEvent public static void stopped(ServerStoppedEvent event) {
        PAIRS.clear(); revision = 0;
    }
    @SubscribeEvent public static void tick(ServerTickEvent.Post event) {
        SkyesightServerChunkLoader.expireIdleViews(event.getServer());
    }
}
