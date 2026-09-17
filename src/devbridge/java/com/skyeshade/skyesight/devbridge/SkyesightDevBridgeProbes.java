package com.skyeshade.skyesight.devbridge;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.skyeshade.mcdevbridge.api.ActionException;
import com.skyeshade.mcdevbridge.api.DevBridgeAction;
import com.skyeshade.mcdevbridge.api.MinecraftDevBridgeApi;
import com.skyeshade.skyesight.Skyesight;
import com.skyeshade.skyesight.client.portal.PortalRegionClient;
import com.skyeshade.skyesight.client.world.SkyesightVisualWorldManager;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.chunk.EmptyLevelChunk;

/**
 * Dev-only read of the client's secondary (through-portal) world.
 * <p>
 * Client-side collision prediction and portal rendering both read the secondary visual level rather than the
 * server level, so when the two disagree the player is held up by terrain that only the client believes in.
 * There is no other way to observe that level from outside the game, which is why this probe exists.
 */
final class SkyesightDevBridgeProbes {
    private SkyesightDevBridgeProbes() {
    }

    static void register() {
        MinecraftDevBridgeApi.registerAction(
                ResourceLocation.fromNamespaceAndPath(Skyesight.MODID, "secondary_block"),
                DevBridgeAction.sync((ctx, params) -> read(params)));
        MinecraftDevBridgeApi.registerAction(
                ResourceLocation.fromNamespaceAndPath(Skyesight.MODID, "portal_pick"),
                DevBridgeAction.sync((ctx, params) -> pick()));
    }

    /**
     * What Skyesight's one-hop portal raycast is currently pointing at.
     * <p>
     * {@code mc.hitResult} is deliberately forced to a miss while a portal pick is active, so the bridge's
     * built-in {@code target} action cannot see through-portal aim. This exposes the real pick instead.
     */
    private static JsonElement pick() {
        var out = new JsonObject();
        var ray = com.skyeshade.skyesight.client.portal.PortalInteractionClient.pick();
        if (ray == null) {
            out.addProperty("picked", false);
            return out;
        }
        out.addProperty("picked", true);
        out.addProperty("end", ray.end().name());
        out.addProperty("dimension", ray.dimension().location().toString());
        out.addProperty("distance", ray.distance());
        out.addProperty("hops", ray.chain().size());
        if (!ray.chain().isEmpty()) {
            var step = ray.chain().getFirst();
            out.addProperty("portal", step.portal().toString());
            out.addProperty("sourceDimension", step.source().location().toString());
            out.addProperty("targetDimension", step.target().location().toString());
            var i = new JsonObject();
            i.addProperty("x", step.intersection().x);
            i.addProperty("y", step.intersection().y);
            i.addProperty("z", step.intersection().z);
            out.add("intersection", i);
        }
        var hit = ray.hit();
        if (hit instanceof net.minecraft.world.phys.BlockHitResult block) {
            out.addProperty("hitType", "block");
            out.addProperty("blockPos", block.getBlockPos().toShortString());
            out.addProperty("face", block.getDirection().getName());
            out.addProperty("inside", block.isInside());
            var adjacent = block.getBlockPos().relative(block.getDirection());
            out.addProperty("adjacentCell", adjacent.toShortString());
        } else if (hit instanceof net.minecraft.world.phys.EntityHitResult entity) {
            out.addProperty("hitType", "entity");
            out.addProperty("entity", entity.getEntity().getType().toString());
        } else {
            out.addProperty("hitType", hit == null ? "none" : hit.getType().name());
        }
        return out;
    }

    private static boolean sourceIsPlayerLevel(ResourceLocation view) {
        var level = net.minecraft.client.Minecraft.getInstance().level;
        var definition = PortalRegionClient.definition(view);
        return level != null && definition != null && definition.source().dimension().equals(level.dimension());
    }

    private static JsonElement read(com.google.gson.JsonObject params) {
        // Default to the window whose source side is the level the player is actually standing in,
        // so the probe reads the destination the player is currently looking through.
        ResourceLocation view = params.has("view")
                ? ResourceLocation.parse(params.get("view").getAsString())
                : PortalRegionClient.windows().keySet().stream()
                        .filter(SkyesightDevBridgeProbes::sourceIsPlayerLevel)
                        .findFirst()
                        .or(() -> PortalRegionClient.windows().keySet().stream().findFirst())
                        .orElse(null);
        if (view == null) throw new ActionException("no_region", "no active portal region window");
        var world = SkyesightVisualWorldManager.get(view);
        var out = new JsonObject();
        out.addProperty("view", view.toString());
        if (world == null) {
            out.add("secondaryLevel", null);
            return out;
        }
        var level = world.level();
        out.addProperty("environmentReady", world.environmentReady());
        out.addProperty("secondaryDimension", level.dimension().location().toString());

        int x = params.get("x").getAsInt();
        int z = params.get("z").getAsInt();
        int fromY = params.get("fromY").getAsInt();
        int toY = params.has("toY") ? params.get("toY").getAsInt() : fromY;
        if (Math.abs((long) toY - fromY) > 64) throw new ActionException("bad_request", "at most 65 Y levels");

        var chunk = level.getChunkSource().getChunk(x >> 4, z >> 4, false);
        out.addProperty("chunkLoaded", chunk != null);
        out.addProperty("chunkEmpty", chunk instanceof EmptyLevelChunk);
        var column = new JsonArray();
        int step = toY >= fromY ? 1 : -1;
        for (int y = fromY; step > 0 ? y <= toY : y >= toY; y += step) {
            var entry = new JsonObject();
            var pos = new BlockPos(x, y, z);
            var state = level.getBlockState(pos);
            entry.addProperty("y", y);
            entry.addProperty("block", net.minecraft.core.registries.BuiltInRegistries.BLOCK
                    .getKey(state.getBlock()).toString());
            entry.addProperty("air", state.isAir());
            entry.addProperty("collisionEmpty", state.getCollisionShape(level, pos).isEmpty());
            column.add(entry);
        }
        out.add("column", column);
        return out;
    }
}
