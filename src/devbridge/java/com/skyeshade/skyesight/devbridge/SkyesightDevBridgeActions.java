package com.skyeshade.skyesight.devbridge;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import com.skyeshade.mcdevbridge.api.DevBridgeAction;
import com.skyeshade.mcdevbridge.api.MinecraftDevBridgeApi;
import com.skyeshade.skyesight.Skyesight;
import com.skyeshade.skyesight.api.PortalRegionDefinition;
import com.skyeshade.skyesight.api.SkyesightPortalRegistry;
import com.skyeshade.skyesight.client.portal.PortalRegionClient;
import com.skyeshade.skyesight.client.world.SkyesightClientChunkRequester;
import com.skyeshade.skyesight.server.SkyesightServerChunkLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent;
import net.neoforged.neoforge.server.ServerLifecycleHooks;

/**
 * Read-only Skyesight probes exposed to MinecraftDevBridge.
 * <p>
 * This class lives in the dev-only {@code devbridge} source set, so it is compiled and loaded only when a
 * built MinecraftDevBridge jar sits next to the project. It is never packed into the mod jar, which is why
 * it can reference the bridge API directly instead of going through reflection.
 */
@EventBusSubscriber(modid = Skyesight.MODID, value = Dist.CLIENT)
public final class SkyesightDevBridgeActions {
    private SkyesightDevBridgeActions() {
    }

    @SubscribeEvent
    static void register(FMLClientSetupEvent event) {
        // Defensive: this source set is only on the classpath together with the bridge, but an explicit
        // check keeps the failure mode "no actions registered" rather than a class-loading error.
        if (!ModList.get().isLoaded("mcdevbridge")) return;
        MinecraftDevBridgeApi.registerAction(id("portal_region_status"),
                DevBridgeAction.sync((ctx, params) -> regionStatus()));
        MinecraftDevBridgeApi.registerAction(id("view_status"),
                DevBridgeAction.sync((ctx, params) -> viewStatus()));
        MinecraftDevBridgeApi.registerAction(id("warmup_status"),
                (ctx, params) -> ctx.onServer(() -> warmupStatus(params))
                        .thenApply(status -> (JsonElement) merge(status, clientDemand())));
        SkyesightDevBridgeRegions.register();
        SkyesightDevBridgeProbes.register();
        SkyesightDevBridgeTransition.register();
        Skyesight.LOGGER.info("[Skyesight] MinecraftDevBridge actions registered: skyesight:portal_region_status, skyesight:view_status, skyesight:warmup_status, skyesight:define_test_region, skyesight:secondary_block, skyesight:transition_status");
    }

    private static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath(Skyesight.MODID, path);
    }

    /**
     * Region geometry plus the observer signed distances to the exact portal plane, which is what
     * distinguishes "body already past the seam" from "eye already past the seam".
     */
    private static JsonElement regionStatus() {
        var mc = Minecraft.getInstance();
        var out = new JsonObject();
        var player = mc.player;
        out.add("playerDimension", mc.level == null ? null
                : new JsonPrimitive(mc.level.dimension().location().toString()));
        var windows = PortalRegionClient.windows();
        out.addProperty("regionCount", windows.size());
        var regions = new JsonArray();
        String nearest = null;
        double nearestDistance = Double.POSITIVE_INFINITY;
        for (var entry : windows.entrySet()) {
            ResourceLocation view = entry.getKey();
            var window = entry.getValue();
            PortalRegionDefinition definition = PortalRegionClient.definition(view);
            if (definition == null) continue;
            var region = new JsonObject();
            region.addProperty("viewId", view.toString());
            region.addProperty("definitionId", definition.id().toString());
            region.addProperty("sourceDimension", definition.source().dimension().location().toString());
            region.addProperty("destinationDimension", definition.destination().dimension().location().toString());
            region.addProperty("behavior", definition.behavior().name());
            region.addProperty("sidedness", definition.sidedness().name());
            region.addProperty("bidirectional", definition.bidirectional());

            Vec3 origin = definition.source().origin();
            Vec3 normal = definition.source().normal();
            region.add("planeOrigin", vec(origin));
            region.add("planeNormal", vec(normal));
            boolean horizontal = Math.abs(normal.y) > 1 - 1e-6;
            region.addProperty("horizontal", horizontal);
            if (horizontal) region.addProperty("planeY", origin.y);

            region.addProperty("visibleSize", window.visibleSize());
            region.addProperty("warmMargin", definition.windowSettings().warmMargin());
            region.addProperty("activeCells", window.activeCells());
            region.addProperty("warmCells", window.warmCells().size());
            region.addProperty("centerU", window.centerU());
            region.addProperty("centerV", window.centerV());
            region.addProperty("warmU", window.warmU());
            region.addProperty("warmV", window.warmV());
            region.addProperty("visibleRectangles", window.rectangles().size());
            region.addProperty("strips", definition.shape().strips().size());

            ChunkPos streamCenter = PortalRegionClient.streamCenter(view, null);
            if (streamCenter == null) region.add("streamCenterChunk", null);
            else {
                var chunk = new JsonObject();
                chunk.addProperty("x", streamCenter.x);
                chunk.addProperty("z", streamCenter.z);
                region.add("streamCenterChunk", chunk);
            }
            var diagnostics = SkyesightClientChunkRequester.diagnostics(view);
            region.addProperty("watchedChunks", diagnostics.lastRequestedChunks());
            region.addProperty("pendingChunks", diagnostics.pendingChunks());
            region.addProperty("hasDemand", SkyesightClientChunkRequester.hasDemand(view));

            var registered = SkyesightPortalRegistry.get(view);
            region.addProperty("generation", registered == null ? -1L : registered.generation());
            region.addProperty("renderEnabled", registered != null && registered.renderEnabled());
            region.addProperty("terrainChunkRadius",
                    registered == null ? -1 : registered.renderSettings().terrainChunkRadius());

            if (player != null) {
                double eye = definition.source().local(player.getEyePosition()).z;
                double feet = definition.source().local(player.position()).z;
                region.addProperty("eyeSignedDistance", eye);
                region.addProperty("feetSignedDistance", feet);
                region.addProperty("eyeSide", eye >= 0 ? 1 : -1);
                region.addProperty("feetSide", feet >= 0 ? 1 : -1);
                // A straddling player has feet and eye on opposite sides of the exact plane.
                region.addProperty("straddling", eye * feet < 0);
                region.addProperty("eyeInsideShape", definition.containsWorld(player.getEyePosition()));
                if (Math.abs(eye) < nearestDistance) {
                    nearestDistance = Math.abs(eye);
                    nearest = view.toString();
                }
            }
            regions.add(region);
        }
        out.add("regions", regions);
        out.add("nearest", nearest == null ? null : new JsonPrimitive(nearest));
        out.addProperty("nearestEyeDistance", nearestDistance);
        if (player != null) {
            out.add("eyePosition", vec(player.getEyePosition()));
            out.add("feetPosition", vec(player.position()));
            out.addProperty("onGround", player.onGround());
            out.addProperty("feetBlock", BlockPos.containing(player.position()).toShortString());
        }
        return out;
    }

    /** Every registered portal view, so region and finite-portal renderers can be compared in one call. */
    private static JsonElement viewStatus() {
        var out = new JsonObject();
        var views = new JsonArray();
        for (var view : SkyesightPortalRegistry.all()) {
            var entry = new JsonObject();
            entry.addProperty("id", view.id().toString());
            entry.addProperty("sourceDimension", view.sourceDimension().toString());
            entry.addProperty("targetDimension", view.targetDimension().toString());
            entry.addProperty("sourceTag", view.sourceTag());
            entry.addProperty("groupId", view.groupId());
            entry.addProperty("generation", view.generation());
            entry.addProperty("renderEnabled", view.renderEnabled());
            entry.addProperty("active", view.active());
            entry.addProperty("crossDimension", view.isCrossDimension());
            entry.addProperty("terrainChunkRadius", view.renderSettings().terrainChunkRadius());
            entry.addProperty("entityChunkRadius", view.renderSettings().entityChunkRadius());
            entry.add("sourceCenter", vec(view.source().center()));
            entry.add("targetCenter", vec(view.target().center()));
            entry.addProperty("width", view.source().width());
            entry.addProperty("height", view.source().height());
            views.add(entry);
        }
        out.addProperty("viewCount", views.size());
        out.add("views", views);
        return out;
    }

    /** Server-side warmup scheduler counters: the same numbers {@code /skyesightwarmupstatus} prints. */
    private static JsonObject warmupStatus(JsonObject params) {
        var out = new JsonObject();
        var server = ServerLifecycleHooks.getCurrentServer();
        if (server == null) {
            out.add("raw", null);
            return out;
        }
        String status = SkyesightServerChunkLoader.status();
        out.addProperty("raw", status);
        for (String token : status.split(" ")) {
            int split = token.indexOf('=');
            if (split <= 0) continue;
            String key = token.substring(0, split);
            String value = token.substring(split + 1);
            try {
                out.addProperty(key, Long.parseLong(value));
            } catch (NumberFormatException ignored) {
                out.addProperty(key, value);
            }
        }
        out.addProperty("serverTickCount", server.getTickCount());
        // Which chunks the server believes it must forward destination block updates for. A block change
        // inside one of these chunks should reach the matching secondary world; one outside never will.
        out.addProperty("blockUpdatePacketsForwarded",
                com.skyeshade.skyesight.server.SkyesightSecondaryChunkWatchRegion.blockUpdatePacketsForwarded());
        var watches = new JsonArray();
        com.skyeshade.skyesight.server.SkyesightServerViewTracker.forEachWatch((playerId, watch) -> {
            var entry = new JsonObject();
            entry.addProperty("viewId", watch.viewId().toString());
            entry.addProperty("generation", watch.generation());
            entry.addProperty("dimension", watch.dimension().location().toString());
            entry.addProperty("centerChunkX", watch.centerChunkX());
            entry.addProperty("centerChunkZ", watch.centerChunkZ());
            entry.addProperty("radius", watch.radius());
            entry.addProperty("watchedChunks", watch.chunks().size());
            entry.addProperty("containsOriginChunk",
                    watch.chunks().contains(new net.minecraft.world.level.ChunkPos(0, 0)));
            watches.add(entry);
        });
        out.add("serverWatches", watches);
        // Exercise the exact lookup the block-update broadcaster performs, so a mismatch between "the
        // watch set contains this chunk" and "the broadcaster finds a watcher" is visible directly.
        if (params != null && params.has("probeChunkX")) {
            var probeDimension = net.minecraft.resources.ResourceKey.create(
                    net.minecraft.core.registries.Registries.DIMENSION,
                    ResourceLocation.parse(params.has("probeDimension")
                            ? params.get("probeDimension").getAsString() : "minecraft:the_nether"));
            var probeChunk = new net.minecraft.world.level.ChunkPos(
                    params.get("probeChunkX").getAsInt(), params.get("probeChunkZ").getAsInt());
            out.addProperty("viewsWatchingProbe",
                    com.skyeshade.skyesight.server.SkyesightServerViewTracker
                            .viewsWatching(probeDimension, probeChunk).size());
            out.addProperty("probeDimensionResolved", probeDimension.location().toString());
        }
        return out;
    }

    /** Client-side pending demand per view: what the server scheduler is currently being asked to satisfy. */
    private static JsonObject clientDemand() {
        var out = new JsonObject();
        var demand = new JsonArray();
        int pending = 0;
        for (var view : PortalRegionClient.windows().keySet()) {
            var diagnostics = SkyesightClientChunkRequester.diagnostics(view);
            var entry = new JsonObject();
            entry.addProperty("viewId", view.toString());
            entry.addProperty("watchedChunks", diagnostics.lastRequestedChunks());
            entry.addProperty("pendingChunks", diagnostics.pendingChunks());
            pending += diagnostics.pendingChunks();
            demand.add(entry);
        }
        out.addProperty("clientPendingChunks", pending);
        out.add("clientDemand", demand);
        return out;
    }

    private static JsonObject merge(JsonObject first, JsonObject second) {
        for (var entry : second.entrySet()) first.add(entry.getKey(), entry.getValue());
        return first;
    }

    private static JsonObject vec(Vec3 v) {
        var out = new JsonObject();
        out.addProperty("x", v.x);
        out.addProperty("y", v.y);
        out.addProperty("z", v.z);
        return out;
    }
}
