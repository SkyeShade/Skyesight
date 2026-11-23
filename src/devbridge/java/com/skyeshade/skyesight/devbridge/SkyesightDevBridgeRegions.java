package com.skyeshade.skyesight.devbridge;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.skyeshade.mcdevbridge.api.ActionException;
import com.skyeshade.mcdevbridge.api.DevBridgeAction;
import com.skyeshade.mcdevbridge.api.MinecraftDevBridgeApi;
import com.skyeshade.skyesight.Skyesight;
import com.skyeshade.skyesight.api.PortalRegionDefinition;
import com.skyeshade.skyesight.api.PortalRegionFrame;
import com.skyeshade.skyesight.api.PortalRegionShape;
import com.skyeshade.skyesight.api.PortalRegionWindowSettings;
import com.skyeshade.skyesight.api.PortalSidedness;
import com.skyeshade.skyesight.api.SkyesightPortalRegionApi;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.server.ServerLifecycleHooks;
import org.joml.Quaternionf;

import java.util.ArrayList;

/**
 * Dev-only deterministic PortalRegion fixtures for MinecraftDevBridge.
 * <p>
 * {@code /skyesightregion horizontal} can only build a single strip centred on the operator, which is not enough
 * to exercise the indexed multi-strip paths or an exact, chosen grid seam. This action builds the same canonical
 * horizontal geometry (U=X, V=Z, normal=-Y, half-turn destination frame, so the through-portal transform is a
 * pure translation) from explicit numbers instead, and lives in the dev-only source set so no debug command or
 * production entry point is added to the mod.
 */
final class SkyesightDevBridgeRegions {
    private static final String DEFAULT_ID = "skyesight:bridge_test_region";

    private SkyesightDevBridgeRegions() {
    }

    static void register() {
        MinecraftDevBridgeApi.registerAction(
                ResourceLocation.fromNamespaceAndPath(Skyesight.MODID, "define_test_region"),
                (ctx, params) -> ctx.onServer(() -> define(params)));
        MinecraftDevBridgeApi.registerAction(
                ResourceLocation.fromNamespaceAndPath(Skyesight.MODID, "define_test_portal_pair"),
                (ctx, params) -> ctx.onServer(() -> definePair(params)));
    }

    /**
     * A finite portal pair from explicit coordinates, for regressing finite-portal rendering alongside the
     * region work without simulating item uses at exactly the right blocks.
     */
    private static JsonElement definePair(JsonObject params) {
        var server = ServerLifecycleHooks.getCurrentServer();
        if (server == null) throw new ActionException("no_server", "no integrated server is running");
        var owner = java.util.UUID.nameUUIDFromBytes(
                string(params, "pair", "skyesight-bridge-pair").getBytes(java.nio.charset.StandardCharsets.UTF_8));
        if (params.has("remove") && params.get("remove").getAsBoolean()) {
            com.skyeshade.skyesight.api.SkyesightPortalApi.remove(server, owner);
            var removed = new JsonObject();
            removed.addProperty("removed", owner.toString());
            return removed;
        }
        var a = endpoint(params, "a", server);
        var b = endpoint(params, "b", server);
        com.skyeshade.skyesight.server.portal.PortalPairManager.registerPair(server, owner, a, b,
                com.skyeshade.skyesight.api.PortalPairSettings.defaults()
                        .withEntitySplicing(params.has("entitySplicing") && params.get("entitySplicing").getAsBoolean())
                        .withInteraction(interaction(params)));
        var out = new JsonObject();
        out.addProperty("pair", owner.toString());
        out.addProperty("aDimension", a.dimension().location().toString());
        out.addProperty("bDimension", b.dimension().location().toString());
        out.add("aCenter", vec(a.center()));
        out.add("bCenter", vec(b.center()));
        out.addProperty("width", a.width());
        out.addProperty("height", a.height());
        return out;
    }

    private static com.skyeshade.skyesight.api.PortalEndpoint endpoint(JsonObject params, String key,
                                                                       net.minecraft.server.MinecraftServer server) {
        if (!params.has(key)) throw new ActionException("bad_request", "missing endpoint '" + key + "'");
        var o = params.getAsJsonObject(key);
        var dimension = ResourceKey.create(Registries.DIMENSION,
                ResourceLocation.parse(o.has("dimension") ? o.get("dimension").getAsString() : "minecraft:overworld"));
        if (server.getLevel(dimension) == null)
            throw new ActionException("bad_request", "unknown dimension " + dimension.location());
        var facing = net.minecraft.core.Direction.valueOf(
                (o.has("facing") ? o.get("facing").getAsString() : "north").toUpperCase(java.util.Locale.ROOT));
        return com.skyeshade.skyesight.api.PortalEndpoint.of("bridge_" + key, dimension,
                new Vec3(o.get("x").getAsDouble(), o.get("y").getAsDouble(), o.get("z").getAsDouble()), facing,
                o.has("width") ? o.get("width").getAsFloat() : 2f,
                o.has("height") ? o.get("height").getAsFloat() : 3f);
    }

    private static JsonObject vec(Vec3 v) {
        var out = new JsonObject();
        out.addProperty("x", v.x);
        out.addProperty("y", v.y);
        out.addProperty("z", v.z);
        return out;
    }

    private static JsonElement define(JsonObject params) {
        var server = ServerLifecycleHooks.getCurrentServer();
        if (server == null) throw new ActionException("no_server", "no integrated server is running");
        // NOTE: the parameter is deliberately not called "id" -- the bridge protocol reserves the
        // top-level "id" member for the request id, so an action parameter of that name is rejected
        // before the handler ever runs.
        ResourceLocation id = ResourceLocation.parse(string(params, "regionId", DEFAULT_ID));
        if (params.has("remove") && params.get("remove").getAsBoolean()) {
            SkyesightPortalRegionApi.remove(server, id);
            var removed = new JsonObject();
            removed.addProperty("removed", id.toString());
            return removed;
        }

        double sourceY = required(params, "sourceY");
        double destinationY = required(params, "destinationY");
        double originX = number(params, "originX", 0);
        double originZ = number(params, "originZ", 0);
        ResourceKey<Level> sourceDimension = dimension(params, "sourceDimension", "minecraft:overworld");
        ResourceKey<Level> destinationDimension = dimension(params, "destinationDimension", "minecraft:the_nether");
        if (server.getLevel(sourceDimension) == null || server.getLevel(destinationDimension) == null)
            throw new ActionException("bad_request", "unknown dimension in " + sourceDimension + " -> " + destinationDimension);

        int strips = integer(params, "strips", 1);
        int stripLength = integer(params, "stripLength", 2048);
        int stripGap = integer(params, "stripGap", 0);
        int halfV = integer(params, "halfV", 24);
        if (strips < 1 || strips > PortalRegionShape.MAX_STRIPS)
            throw new ActionException("bad_request", "strips must be 1.." + PortalRegionShape.MAX_STRIPS);
        if (stripLength < 1 || halfV < 1 || stripGap < 0)
            throw new ActionException("bad_request", "stripLength/halfV must be positive and stripGap non-negative");

        int visibleSize = integer(params, "visibleSize", 128);
        int warmMargin = integer(params, "warmMargin", 32);
        int lookAhead = integer(params, "lookAhead", Math.min(16, Math.max(0, warmMargin - 16)));
        int hysteresis = integer(params, "hysteresis", 8);
        PortalRegionWindowSettings window;
        try {
            window = new PortalRegionWindowSettings(visibleSize, warmMargin, lookAhead, hysteresis);
        } catch (IllegalArgumentException e) {
            throw new ActionException("bad_request", e.getMessage());
        }

        // U=X, V=Z, normal=-Y; the opposed destination frame cancels the canonical half-turn, so the
        // through-portal transform is an exact translation and the two block grids stay aligned.
        var rotation = new Quaternionf().rotateX((float) Math.PI / 2);
        var source = new PortalRegionFrame(sourceDimension, new Vec3(originX, sourceY, originZ), rotation);
        var destination = new PortalRegionFrame(destinationDimension, new Vec3(originX, destinationY, originZ),
                new Quaternionf(rotation).rotateY((float) Math.PI));

        long span = (long) strips * (stripLength + stripGap) - stripGap;
        long first = -span / 2;
        var list = new ArrayList<PortalRegionShape.Strip>(strips);
        for (int i = 0; i < strips; i++) {
            long minU = first + (long) i * (stripLength + stripGap);
            list.add(new PortalRegionShape.Strip((int) minU, -halfV, (int) (minU + stripLength), halfV));
        }
        PortalRegionShape shape;
        try {
            shape = new PortalRegionShape(list);
        } catch (IllegalArgumentException e) {
            throw new ActionException("bad_request", e.getMessage());
        }

        PortalSidedness sidedness = PortalSidedness.valueOf(string(params, "sidedness", "BACK_ONLY"));
        boolean bidirectional = !params.has("bidirectional") || params.get("bidirectional").getAsBoolean();
        int renderRadius = Math.max(integer(params, "renderRadiusChunks", 8), window.minimumChunkRadius());
        int entityRadius = Math.min(integer(params, "entityRadiusChunks", 4), renderRadius);
        int simulationRadius = Math.min(integer(params, "simulationRadiusChunks", 0), entityRadius);

        PortalRegionDefinition definition;
        try {
            definition = new PortalRegionDefinition(id, source, destination, shape, sidedness, bidirectional,
                    number(params, "activationDistance", 64), renderRadius, entityRadius, simulationRadius, window,
                    params.has("entitySplicing") && params.get("entitySplicing").getAsBoolean(), interaction(params));
        } catch (IllegalArgumentException e) {
            throw new ActionException("bad_request", e.getMessage());
        }
        SkyesightPortalRegionApi.register(server, definition);

        var out = new JsonObject();
        out.addProperty("id", id.toString());
        out.addProperty("sourceDimension", sourceDimension.location().toString());
        out.addProperty("destinationDimension", destinationDimension.location().toString());
        out.addProperty("sourcePlaneY", sourceY);
        out.addProperty("destinationPlaneY", destinationY);
        out.addProperty("yOffset", destinationY - sourceY);
        out.addProperty("strips", strips);
        out.addProperty("stripLength", stripLength);
        out.addProperty("stripGap", stripGap);
        out.addProperty("spanU", span);
        out.addProperty("halfV", halfV);
        out.addProperty("sidedness", sidedness.name());
        out.addProperty("entitySplicing", definition.entitySplicing());
        out.addProperty("interaction", definition.interaction().name());
        out.addProperty("bidirectional", bidirectional);
        out.addProperty("visibleSize", visibleSize);
        out.addProperty("warmMargin", warmMargin);
        out.addProperty("renderRadiusChunks", renderRadius);
        var bounds = new JsonArray();
        bounds.add(list.getFirst().minU());
        bounds.add(list.getLast().maxU());
        out.add("uBounds", bounds);
        return out;
    }

    private static ResourceKey<Level> dimension(JsonObject params, String key, String fallback) {
        return ResourceKey.create(Registries.DIMENSION, ResourceLocation.parse(string(params, key, fallback)));
    }

    private static String string(JsonObject params, String key, String fallback) {
        return params.has(key) ? params.get(key).getAsString() : fallback;
    }

    private static int integer(JsonObject params, String key, int fallback) {
        return params.has(key) ? params.get(key).getAsInt() : fallback;
    }

    private static double number(JsonObject params, String key, double fallback) {
        return params.has(key) ? params.get(key).getAsDouble() : fallback;
    }

    private static double required(JsonObject params, String key) {
        if (!params.has(key)) throw new ActionException("bad_request", "missing required parameter '" + key + "'");
        return params.get(key).getAsDouble();
    }

    private static com.skyeshade.skyesight.api.PortalInteraction interaction(JsonObject params) {
        return params.has("interaction")
                ? com.skyeshade.skyesight.api.PortalInteraction.valueOf(params.get("interaction").getAsString().toUpperCase(java.util.Locale.ROOT))
                : com.skyeshade.skyesight.api.PortalInteraction.NONE;
    }
}
