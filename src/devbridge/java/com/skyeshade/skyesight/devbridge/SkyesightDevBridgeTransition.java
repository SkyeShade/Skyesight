package com.skyeshade.skyesight.devbridge;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.skyeshade.mcdevbridge.api.DevBridgeAction;
import com.skyeshade.mcdevbridge.api.MinecraftDevBridgeApi;
import com.skyeshade.skyesight.Skyesight;
import com.skyeshade.skyesight.client.portal.PortalRegionClient;
import com.skyeshade.skyesight.client.transition.SecondaryTransition;
import com.skyeshade.skyesight.client.transition.TraversalPortalStandby;
import com.skyeshade.skyesight.client.world.SkyesightClientChunkRequester;
import com.skyeshade.skyesight.client.world.SkyesightVisualWorldManager;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.ResourceLocation;

/**
 * Dev-only view of the portal crossing lifecycle.
 * <p>
 * The point of this probe is to make the distinction the handoff actually turns on observable from outside
 * the game: chunks being <em>delivered</em> is not the same as the physical terrain renderer being able to
 * <em>draw</em> them, and the transition only completes on the latter. It reports both, plus the bounded
 * lifecycle trace, so a bad crossing can be attributed to a specific stage rather than guessed at.
 */
final class SkyesightDevBridgeTransition {
    private SkyesightDevBridgeTransition() {
    }

    static void register() {
        MinecraftDevBridgeApi.registerAction(
                ResourceLocation.fromNamespaceAndPath(Skyesight.MODID, "transition_status"),
                DevBridgeAction.sync((ctx, params) -> status(params)));
        MinecraftDevBridgeApi.registerAction(
                ResourceLocation.fromNamespaceAndPath(Skyesight.MODID, "transition_trace_clear"),
                DevBridgeAction.sync((ctx, params) -> {
                    SecondaryTransition.clearTrace();
                    var out = new JsonObject();
                    out.addProperty("cleared", true);
                    return out;
                }));
        MinecraftDevBridgeApi.registerAction(
                ResourceLocation.fromNamespaceAndPath(Skyesight.MODID, "aperture_depth_bias"),
                DevBridgeAction.sync((ctx, params) -> {
                    if (params.has("factor") || params.has("units")) {
                        com.skyeshade.skyesight.client.portal.SecondaryPortalCompositePass.apertureDepthBias(
                                params.has("factor") ? params.get("factor").getAsFloat() : 0f,
                                params.has("units") ? params.get("units").getAsFloat() : 0f);
                    }
                    var out = new JsonObject();
                    out.addProperty("factor",
                            com.skyeshade.skyesight.client.portal.SecondaryPortalCompositePass.apertureDepthBiasFactor());
                    if (params.has("clampMode")) {
                        var mode = params.get("clampMode").getAsString();
                        com.skyeshade.skyesight.client.portal.SecondaryPortalCompositePass
                                .apertureDepthClampOverride(switch (mode) {
                                    case "on" -> Boolean.TRUE;
                                    case "off" -> Boolean.FALSE;
                                    default -> null;
                                });
                    }
                    out.addProperty("units",
                            com.skyeshade.skyesight.client.portal.SecondaryPortalCompositePass.apertureDepthBiasUnits());
                    var override = com.skyeshade.skyesight.client.portal.SecondaryPortalCompositePass
                            .apertureDepthClampOverride();
                    out.addProperty("clampMode", override == null ? "auto" : override ? "on" : "off");
                    return out;
                }));
        MinecraftDevBridgeApi.registerAction(
                ResourceLocation.fromNamespaceAndPath(Skyesight.MODID, "transition_warm_bound"),
                DevBridgeAction.sync((ctx, params) -> warmBound(params)));
        MinecraftDevBridgeApi.registerAction(
                ResourceLocation.fromNamespaceAndPath(Skyesight.MODID, "transition_profile_clear"),
                DevBridgeAction.sync((ctx, params) -> {
                    SecondaryTransition.clearProfile();
                    var out = new JsonObject();
                    out.addProperty("cleared", true);
                    return out;
                }));
    }

    /** Reads or sets the warm re-render bound, so an A/B can alternate arms without restarting. */
    private static JsonElement warmBound(JsonObject params) {
        if (params.has("millis")) SecondaryTransition.warmRefreshMs(params.get("millis").getAsLong());
        var out = new JsonObject();
        out.addProperty("warmRefreshMs", SecondaryTransition.warmRefreshMs());
        return out;
    }

    /** Distribution of a cost series. Percentiles rather than a mean, because the complaint is spikes. */
    private static JsonObject distribution(java.util.List<Double> samples) {
        var out = new JsonObject();
        out.addProperty("count", samples.size());
        if (samples.isEmpty()) return out;
        var sorted = new java.util.ArrayList<>(samples);
        java.util.Collections.sort(sorted);
        double total = 0;
        int over16 = 0, over33 = 0, over50 = 0;
        for (double v : sorted) {
            total += v;
            if (v > 16.7) over16++;
            if (v > 33.3) over33++;
            if (v > 50) over50++;
        }
        out.addProperty("avgMs", round(total / sorted.size()));
        out.addProperty("p50Ms", round(percentile(sorted, .50)));
        out.addProperty("p95Ms", round(percentile(sorted, .95)));
        out.addProperty("p99Ms", round(percentile(sorted, .99)));
        out.addProperty("maxMs", round(sorted.get(sorted.size() - 1)));
        out.addProperty("over16_7", over16);
        out.addProperty("over33_3", over33);
        out.addProperty("over50", over50);
        return out;
    }

    private static double percentile(java.util.List<Double> sorted, double q) {
        return sorted.get(Math.min(sorted.size() - 1, Math.max(0, (int) Math.ceil(q * sorted.size()) - 1)));
    }

    private static double round(double v) {
        return Math.round(v * 1000.0) / 1000.0;
    }

    /**
     * Presentation cost split by mode. WARM renders are speculative re-captures of a scene that is not on
     * screen, so any time they cost is pure overhead; LIVE renders are the frames actually being shown.
     */
    private static JsonObject profile() {
        var log = SecondaryTransition.profileLog();
        var out = new JsonObject();
        out.addProperty("samples", log.size());
        for (var mode : new String[] {"WARM", "LIVE"}) {
            var of = log.stream().filter(r -> r.mode().equals(mode)).toList();
            var entry = distribution(of.stream().map(SecondaryTransition.RenderProfile::totalMs).toList());
            entry.addProperty("poseMoved", of.stream().filter(SecondaryTransition.RenderProfile::poseMoved).count());
            var phases = new JsonObject();
            phases.addProperty("targetMs", mean(of.stream().map(SecondaryTransition.RenderProfile::targetMs).toList()));
            phases.addProperty("cameraMs", mean(of.stream().map(SecondaryTransition.RenderProfile::cameraMs).toList()));
            phases.addProperty("backgroundMs", mean(of.stream().map(SecondaryTransition.RenderProfile::backgroundMs).toList()));
            phases.addProperty("contentsMs", mean(of.stream().map(SecondaryTransition.RenderProfile::contentsMs).toList()));
            phases.addProperty("portalMs", mean(of.stream().map(SecondaryTransition.RenderProfile::portalMs).toList()));
            phases.addProperty("opaqueMs", mean(of.stream().map(SecondaryTransition.RenderProfile::opaqueMs).toList()));
            phases.addProperty("coverageMs", mean(of.stream().map(SecondaryTransition.RenderProfile::coverageMs).toList()));
            entry.add("meanPhases", phases);
            // Means hide the thing being hunted. The worst sample says which phase the spike was in, and
            // the opening samples say whether it is simply the first presented frame paying setup costs.
            of.stream().max(java.util.Comparator.comparingDouble(SecondaryTransition.RenderProfile::totalMs))
                    .ifPresent(worst -> entry.add("worst", sample(worst)));
            var first = new JsonArray();
            of.stream().limit(8).forEach(r -> first.add(sample(r)));
            entry.add("first", first);
            out.add(mode, entry);
        }
        out.add("frames", distribution(SecondaryTransition.frameLog()));
        return out;
    }

    private static JsonObject sample(SecondaryTransition.RenderProfile r) {
        var out = new JsonObject();
        out.addProperty("millisAt", r.millisAt());
        out.addProperty("totalMs", round(r.totalMs()));
        out.addProperty("targetMs", round(r.targetMs()));
        out.addProperty("cameraMs", round(r.cameraMs()));
        out.addProperty("backgroundMs", round(r.backgroundMs()));
        out.addProperty("contentsMs", round(r.contentsMs()));
        out.addProperty("portalMs", round(r.portalMs()));
        out.addProperty("opaqueMs", round(r.opaqueMs()));
        out.addProperty("coverageMs", round(r.coverageMs()));
        out.addProperty("poseMoved", r.poseMoved());
        return out;
    }

    private static double mean(java.util.List<Double> samples) {
        if (samples.isEmpty()) return 0;
        double total = 0;
        for (double v : samples) total += v;
        return round(total / samples.size());
    }

    private static JsonElement status(JsonObject params) {
        var mc = Minecraft.getInstance();
        var out = new JsonObject();

        var snapshot = SecondaryTransition.snapshot();
        var handoff = new JsonObject();
        handoff.addProperty("present", snapshot.present());
        handoff.addProperty("viewId", snapshot.viewId());
        handoff.addProperty("status", snapshot.status());
        handoff.addProperty("live", snapshot.live());
        handoff.addProperty("authoritative", snapshot.authoritative());
        handoff.addProperty("awaitingDestinationPosition", snapshot.awaitingDestinationPosition());
        handoff.addProperty("renderedDestination", snapshot.renderedDestination());
        handoff.addProperty("validatePhysicalPortals", snapshot.validatePhysicalPortals());
        handoff.addProperty("coverageReadyFrames", snapshot.coverageReadyFrames());
        handoff.addProperty("missingCoverage", snapshot.missingCoverage());
        handoff.addProperty("visibleTerrainSections", snapshot.visibleTerrainSections());
        handoff.addProperty("collisionChunks", snapshot.collisionChunks());
        handoff.addProperty("liveFrames", snapshot.liveFrames());
        handoff.addProperty("worstFrameMs", snapshot.worstFrameMs());
        handoff.addProperty("presentationAgeMs", snapshot.presentationAgeMs());
        handoff.addProperty("deadlineInMs", snapshot.deadlineInMs());
        handoff.addProperty("sourceDimension", snapshot.sourceDimension());
        handoff.addProperty("destinationDimension", snapshot.destinationDimension());
        handoff.addProperty("successorViewId", snapshot.successorViewId());
        handoff.addProperty("successorStatus", snapshot.successorStatus());
        handoff.addProperty("normalFrameMs", snapshot.normalFrameMs());
        handoff.addProperty("lastFrameIntervalMs", snapshot.lastFrameIntervalMs());
        handoff.addProperty("concealingLoadingScreen", snapshot.concealingLoadingScreen());
        out.add("handoff", handoff);

        // A crossing is only smooth if a transition is already prepared for it; that state lives in the
        // client traversal driver, not in the presentation the transition itself owns.
        var prepared = new JsonObject();
        prepared.addProperty("viewId", com.skyeshade.skyesight.client.transition.TraversalPortalClient.preparedView());
        prepared.addProperty("status", com.skyeshade.skyesight.client.transition.TraversalPortalClient.preparedStatus());
        prepared.addProperty("guardedView", com.skyeshade.skyesight.client.transition.TraversalPortalClient.guardedView());
        prepared.addProperty("awaitingArrivalEye", com.skyeshade.skyesight.client.transition.TraversalPortalClient.awaitingArrivalEye());
        out.add("prepared", prepared);

        // Renderer-ready, as distinct from terrain-delivered.
        var renderer = new JsonObject();
        if (mc.level != null && mc.player != null) {
            renderer.addProperty("dimension", mc.level.dimension().location().toString());
            renderer.addProperty("renderedSections", mc.levelRenderer.countRenderedSections());
            renderer.addProperty("hasRenderedAllSections", mc.levelRenderer.hasRenderedAllSections());
            renderer.addProperty("playerSectionCompiled",
                    mc.levelRenderer.isSectionCompiled(mc.player.blockPosition()));
            renderer.addProperty("screen", mc.screen == null ? null : mc.screen.getClass().getSimpleName());
        }
        out.add("renderer", renderer);

        // Standby leases: what a reverse crossing would be able to reuse rather than cold-start.
        var standby = new JsonArray();
        TraversalPortalStandby.leases().forEach((id, remaining) -> {
            var entry = new JsonObject();
            entry.addProperty("viewId", id.toString());
            entry.addProperty("remainingMs", remaining);
            standby.add(entry);
        });
        out.add("standby", standby);

        // Visual worlds: environment metadata and how much terrain each has actually meshed.
        var worlds = new JsonArray();
        SkyesightVisualWorldManager.forEachWorld((id, world) -> {
            var entry = new JsonObject();
            entry.addProperty("viewId", id.toString());
            entry.addProperty("dimension", world.dimension().location().toString());
            entry.addProperty("environmentReady", world.environmentReady());
            entry.addProperty("closed", world.isClosed());
            entry.addProperty("visibleChunkCount", world.visibleChunkCount());
            entry.addProperty("terrainBackend", world.terrainBackendName());
            entry.addProperty("entities", world.entityStore().size());
            var diagnostics = SkyesightClientChunkRequester.diagnostics(id);
            entry.addProperty("watchedChunks", diagnostics.lastRequestedChunks());
            entry.addProperty("pendingChunks", diagnostics.pendingChunks());
            worlds.add(entry);
        });
        out.add("visualWorlds", worlds);
        out.addProperty("visualWorldCount", SkyesightVisualWorldManager.count());
        out.addProperty("regionWindows", PortalRegionClient.windows().size());
        out.add("profile", profile());

        if (!params.has("trace") || params.get("trace").getAsBoolean()) {
            var trace = new JsonArray();
            for (var entry : SecondaryTransition.traceLog()) {
                var row = new JsonObject();
                row.addProperty("event", entry.event());
                row.addProperty("millis", entry.millis());
                row.addProperty("level", entry.level());
                row.addProperty("viewId", entry.viewId());
                row.addProperty("status", entry.status());
                trace.add(row);
            }
            out.add("trace", trace);
        }
        return out;
    }
}
