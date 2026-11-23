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
 * Portal rendering reads the secondary visual level rather than the server level, and there is no other way
 * to observe that level from outside the game, which is why this probe exists.
 */
final class SkyesightDevBridgeProbes {
    private SkyesightDevBridgeProbes() {
    }

    static void register() {
        MinecraftDevBridgeApi.registerAction(
                ResourceLocation.fromNamespaceAndPath(Skyesight.MODID, "secondary_block"),
                DevBridgeAction.sync((ctx, params) -> read(params)));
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
