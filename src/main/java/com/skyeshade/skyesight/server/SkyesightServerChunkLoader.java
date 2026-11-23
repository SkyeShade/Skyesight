package com.skyeshade.skyesight.server;

import com.skyeshade.skyesight.Skyesight;
import com.skyeshade.skyesight.api.PortalRegionDefinition;
import com.skyeshade.skyesight.network.SkyesightChunkRequestPayload;
import com.skyeshade.skyesight.server.portal.PortalRegionManager;
import com.skyeshade.skyesight.server.portal.TraversalPortalManager;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.TicketType;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

import java.util.*;

/**
 * Server-thread scheduler shared by portals, regions and cameras. Never waits for generation.
 */
@EventBusSubscriber(modid = Skyesight.MODID)
public final class SkyesightServerChunkLoader {
    private static final TicketType<String> TERRAIN = TicketType.create("skyesight_terrain", Comparator.<String>naturalOrder());
    private static final Map<ViewKey, LoadedView> VIEWS = new LinkedHashMap<>();
    private static final ArrayDeque<Release> RELEASES = new ArrayDeque<>();
    // Global limits, not multiplied by observers; backpressure also bounds generation workers.
    static final int ADDS_PER_TICK = 4, SENDS_PER_TICK = 8, REMOVES_PER_TICK = 64, MAX_IN_FLIGHT = 32;
    private static final long WORK_NANOS = 2_000_000;
    private static int turn, lastAdds, lastSends;
    private static int budgetTick = Integer.MIN_VALUE;
    private static long deadline;

    private SkyesightServerChunkLoader() {
    }

    public static void updateLoadedView(ServerPlayer player, ResourceLocation id, ServerLevel level, int x, int z, int radius) {
        updateLoadedView(player, id, level, x, z, radius, 0, 0);
    }

    public static void updateLoadedView(ServerPlayer player, ResourceLocation id, ServerLevel level,
                                        int x, int z, int radius, long generation, long sequence) {
        if (radius < 0 || radius > PortalRegionDefinition.MAX_RENDER_RADIUS
                || Math.abs((long) x) > 1_875_000 || Math.abs((long) z) > 1_875_000)
            throw new IllegalArgumentException("Remote demand exceeds world/128-chunk safety bounds");
        var key = new ViewKey(player.getUUID(), id);
        var v = VIEWS.get(key);
        if (v != null && (!v.dimension.equals(level.dimension()) || v.generation != generation)) {
            retire(key, v);
            VIEWS.remove(key);
            v = null;
        }
        if (v == null) {
            v = new LoadedView(level.dimension(), generation, key.player + "/" + id + "/" + generation);
            VIEWS.put(key, v);
        }
        v.lastRequestTick = player.server.getTickCount();
        int priorityX = x, priorityZ = z;
        var region = PortalRegionManager.forView(id);
        if (region != null) {
            if (id.getPath().endsWith("/b")) region = region.reversed();
            if (region.source().dimension().equals(player.level().dimension())) {
                var mapped = net.minecraft.core.BlockPos.containing(region.mapPosition(player.getEyePosition()));
                priorityX = Math.max(x - radius, Math.min(x + radius, mapped.getX() >> 4));
                priorityZ = Math.max(z - radius, Math.min(z + radius, mapped.getZ() >> 4));
            }
        }
        int loadRadius=region==null?radius:Math.max(radius,region.simulationRadiusChunks()+1);
        if (v.radius == radius && v.x == x && v.z == z && v.priorityX == priorityX && v.priorityZ == priorityZ) return;
        if (v.radius >= 0 && (v.x != x || v.z != z)) PortalSimulationCoordinator.remove(player, id);
        v.x = x;
        v.z = z;
        v.radius = radius;
        v.priorityX = priorityX;
        v.priorityZ = priorityZ;
        v.order = new RemoteChunkRings(x, z, loadRadius, priorityX, priorityZ);
        v.pending.keySet().removeIf(p -> !within(p, x, z, radius));
        var iterator = v.owned.iterator();
        while (iterator.hasNext()) {
            var p = iterator.next();
            if (!within(p, x, z, loadRadius)) {
                RELEASES.add(new Release(v.dimension, p, v.ticket));
                iterator.remove();
                v.inFlight.remove(p);
                v.delivered.remove(p);
            }
        }
        v.delivered.removeIf(p->!within(p,x,z,radius));
        v.deliveryOrder.clear();
        v.deliveryOrder.addAll(v.pending.keySet());
        if (generation != 0)
            SkyesightServerViewTracker.updateWatch(player, id, generation, level.dimension(), x, z, radius, v.delivered);
    }

    /**
     * Short server-owned approach lease; no packets or simulation, and no blocking getChunkAt.
     */
    public static void approach(ServerPlayer player, ResourceLocation id, ServerLevel level, net.minecraft.core.BlockPos pos) {
        updateLoadedView(player, ResourceLocation.fromNamespaceAndPath(id.getNamespace(), id.getPath() + "/approach"),
                level, pos.getX() >> 4, pos.getZ() >> 4, 1);
    }

    public static void request(ServerPlayer player, ServerLevel level, SkyesightChunkRequestPayload r) {
        updateLoadedView(player, r.viewId(), level, r.centerChunkX(), r.centerChunkZ(), r.radius(), r.viewGeneration(), r.requestSequence());
        var v = VIEWS.get(new ViewKey(player.getUUID(), r.viewId()));
        for (var p : r.chunks())
            if (within(p, v.x, v.z, v.radius)) {
                if (v.pending.put(p, r.requestSequence()) == null) v.deliveryOrder.add(p);
            }
        if (r.restHeld()) for (var p : held(v.x, v.z, v.radius, r.chunks(), v.pending.keySet()))
            if (v.delivered.add(p)) SkyesightServerViewTracker.addChunk(player, r.viewId(), p);
    }

    /**
     * Chunks of the square the client reports it already holds. Delivery is per generation and per lease, but
     * client terrain outlives both, so these count as delivered: entity snapshots and block updates wait on it.
     */
    static List<ChunkPos> held(int x, int z, int radius, Collection<ChunkPos> requested, Collection<ChunkPos> pending) {
        var asked = new HashSet<>(requested);
        var result = new ArrayList<ChunkPos>();
        for (int dz = -radius; dz <= radius; dz++)
            for (int dx = -radius; dx <= radius; dx++) {
                var p = new ChunkPos(x + dx, z + dz);
                if (!asked.contains(p) && !pending.contains(p)) result.add(p);
            }
        return result;
    }

    @SubscribeEvent
    public static void tick(ServerTickEvent.Post event) {
        var server = event.getServer();
        beginBudget(server);
        for (int i = 0; i < REMOVES_PER_TICK && !RELEASES.isEmpty() && System.nanoTime() < deadline; i++) {
            var r = RELEASES.removeFirst();
            boolean reacquired = VIEWS.values().stream().anyMatch(v -> v.ticket.equals(r.ticket)
                    && v.dimension.equals(r.dimension) && v.owned.contains(r.pos));
            if (!reacquired) release(server, r);
        }
        var entries = new ArrayList<>(VIEWS.entrySet());
        int inFlight = 0;
        for (var e : entries) {
            var level = server.getLevel(e.getValue().dimension);
            if (level != null)
                e.getValue().inFlight.removeIf(p -> level.getChunkSource().getChunkNow(p.x, p.z) != null);
            inFlight += e.getValue().inFlight.size();
        }
        if (entries.isEmpty()) return;
        int start = Math.floorMod(turn++, entries.size());
        // One operation per view per round gives concurrent cold views fair progress.
        for (int round = 0; round < Math.max(ADDS_PER_TICK, SENDS_PER_TICK) && System.nanoTime() < deadline; round++) {
            for (int i = 0; i < entries.size() && System.nanoTime() < deadline; i++) {
                var entry = entries.get((start + i) % entries.size());
                var key = entry.getKey();
                var v = entry.getValue();
                var player = server.getPlayerList().getPlayer(key.player);
                var level = server.getLevel(v.dimension);
                if (player == null || level == null) continue;
                if (lastAdds < ADDS_PER_TICK && inFlight < MAX_IN_FLIGHT && v.inFlight.size() < 9) {
                    ChunkPos next = null;
                    while (v.order.hasNext() && System.nanoTime() < deadline) {
                        var candidate = v.order.next();
                        if (!v.owned.contains(candidate)) {
                            next = candidate;
                            break;
                        }
                    }
                    if (next != null) {
                        // Distance 0 requests FULL (level 33), without ticking or persistent forced state.
                        level.getChunkSource().addRegionTicket(TERRAIN, next, 0, v.ticket);
                        v.owned.add(next);
                        lastAdds++;
                        if (level.getChunkSource().getChunkNow(next.x, next.z) == null) {
                            v.inFlight.add(next);
                            inFlight++;
                        }
                    }
                }
                if (lastSends < SENDS_PER_TICK && !v.deliveryOrder.isEmpty()) {
                    var p = v.deliveryOrder.peek();
                    var chunk = level.getChunkSource().getChunkNow(p.x, p.z);
                    if (v.owned.contains(p) && chunk != null) {
                        v.deliveryOrder.remove();
                        long sequence = v.pending.remove(p);
                        SkyesightServerChunkSender.send(player, key.view, v.generation, sequence, level, v.x, v.z, v.radius, chunk);
                        v.delivered.add(p);
                        SkyesightServerViewTracker.addChunk(player, key.view, p);
                        lastSends++;
                    }
                }
            }
        }
        for (var e : entries) {
            var key = e.getKey();
            var v = e.getValue();
            var player = server.getPlayerList().getPlayer(key.player);
            // The client treats a view as unusable until its first environment snapshot arrives, so a new
            // view must not also wait out the remainder of the one-second refresh interval for it.
            if (player != null && (server.getTickCount() % 20 == 0 || !v.environmentSent) && coreReady(player, key.view)) {
                PortalSimulationCoordinator.update(player, key.view, v.dimension, v.x, v.z, v.radius);
                var watch = SkyesightServerViewTracker.getWatch(player, key.view);
                if (watch != null) {
                    SkyesightServerEnvironmentSender.send(player, watch, server.getLevel(v.dimension));
                    v.environmentSent = true;
                }
            }
        }
        if (Boolean.getBoolean("skyesight.debug.remoteLoads") && server.getTickCount() % 20 == 0)
            Skyesight.LOGGER.info("REMOTE_WARMUP {}", status());
    }

    private static void beginBudget(MinecraftServer server) {
        if (budgetTick == server.getTickCount()) return;
        budgetTick = server.getTickCount();
        deadline = System.nanoTime() + WORK_NANOS;
        lastAdds = lastSends = 0;
    }

    /**
     * Simulation starts only in already-loaded terrain and shares the global ticket admission limit.
     */
    public static boolean admitSimulation(MinecraftServer server) {
        beginBudget(server);
        if (lastAdds >= ADDS_PER_TICK || System.nanoTime() >= deadline) return false;
        lastAdds++;
        return true;
    }

    public static boolean coreReady(ServerPlayer player, ResourceLocation id) {
        var v = VIEWS.get(new ViewKey(player.getUUID(), id));
        if (v == null) return false;
        for (int z = -Math.min(1, v.radius); z <= Math.min(1, v.radius); z++)
            for (int x = -Math.min(1, v.radius); x <= Math.min(1, v.radius); x++)
                if (!v.delivered.contains(new ChunkPos(v.priorityX + x, v.priorityZ + z))) return false;
        return true;
    }

    public static String status() {
        int owned = 0, pending = 0, cold = 0, delivered=0, replies=0;
        for (var v : VIEWS.values()) {
            owned += v.owned.size();
            pending += Math.max(0,v.order.size()-v.owned.size());
            cold += v.inFlight.size();
            delivered+=v.delivered.size();replies+=v.pending.size();
        }
        return "views=" + VIEWS.size() + " owned=" + owned + " pending=" + pending + " cold=" + cold
                + " delivered="+delivered+" replies="+replies
                + " added=" + lastAdds + " sent=" + lastSends + " retiring=" + RELEASES.size();
    }

    private static boolean within(ChunkPos p, int x, int z, int r) {
        return Math.abs((long) p.x - x) <= r && Math.abs((long) p.z - z) <= r;
    }

    public static void removeView(ServerPlayer player, ResourceLocation id, ServerLevel ignored) {
        var key = new ViewKey(player.getUUID(), id);
        var v = VIEWS.remove(key);
        if (v != null) retire(key, v);
        var approach = new ViewKey(player.getUUID(), ResourceLocation.fromNamespaceAndPath(id.getNamespace(), id.getPath() + "/approach"));
        var warming = VIEWS.remove(approach);
        if (warming != null) retire(approach, warming);
    }

    public static void removeView(MinecraftServer server, ResourceLocation id) {
        VIEWS.entrySet().removeIf(e -> {
            if (!e.getKey().view.equals(id) && !e.getKey().view.toString().equals(id + "/approach")) return false;
            retire(e.getKey(), e.getValue());
            return true;
        });
    }

    public static void removeAllForPlayer(ServerPlayer player, Map<ResourceKey<Level>, ServerLevel> ignored) {
        VIEWS.entrySet().removeIf(e -> {
            if (!e.getKey().player.equals(player.getUUID())) return false;
            retire(e.getKey(), e.getValue());
            return true;
        });
    }

    private static void retire(ViewKey key, LoadedView v) {
        for (var p : v.owned) RELEASES.add(new Release(v.dimension, p, v.ticket));
    }

    private static void release(MinecraftServer server, Release r) {
        var level = server.getLevel(r.dimension);
        if (level != null) level.getChunkSource().removeRegionTicket(TERRAIN, r.pos, 0, r.ticket);
    }

    public static void clear(MinecraftServer server) {
        VIEWS.forEach(SkyesightServerChunkLoader::retire);
        VIEWS.clear();
        while (!RELEASES.isEmpty()) release(server, RELEASES.removeFirst());
        turn = lastAdds = lastSends = 0;
        budgetTick = Integer.MIN_VALUE;
    }

    public static void expireTraversalStandby(MinecraftServer server) {
        var expired = VIEWS.entrySet().stream().filter(e -> (e.getValue().generation == 0 || TraversalPortalManager.ownsView(e.getKey().view)
                        || PortalRegionManager.forView(e.getKey().view) != null) && server.getTickCount() - e.getValue().lastRequestTick > 100)
                .map(Map.Entry::getKey).toList();
        for (var key : expired) {
            var player = server.getPlayerList().getPlayer(key.player);
            if (player != null) SkyesightRemoteViewLifecycleHandler.releaseWatch(player, key.view);
            else {
                var v = VIEWS.remove(key);
                if (v != null) retire(key, v);
            }
        }
    }

    private record ViewKey(UUID player, ResourceLocation view) {
    }

    private record Release(ResourceKey<Level> dimension, ChunkPos pos, String ticket) {
    }

    private static final class LoadedView {
        final ResourceKey<Level> dimension;
        final long generation;
        final String ticket;
        int x, z, priorityX, priorityZ, radius = -1, lastRequestTick;
        boolean environmentSent;
        RemoteChunkRings order;
        final Set<ChunkPos> owned = new HashSet<>(), inFlight = new HashSet<>(), delivered = new HashSet<>();
        final Map<ChunkPos, Long> pending = new HashMap<>();
        final PriorityQueue<ChunkPos> deliveryOrder = new PriorityQueue<>(Comparator
                .<ChunkPos>comparingInt(p -> Math.max(Math.abs(p.x - priorityX), Math.abs(p.z - priorityZ))).thenComparingLong(ChunkPos::toLong));

        LoadedView(ResourceKey<Level> dimension, long generation, String ticket) {
            this.dimension = dimension;
            this.generation = generation;
            this.ticket = ticket;
        }
    }
}
