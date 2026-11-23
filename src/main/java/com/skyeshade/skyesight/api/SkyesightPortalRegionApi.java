package com.skyeshade.skyesight.api;

import com.skyeshade.skyesight.server.portal.PortalRegionManager;
import net.minecraft.server.MinecraftServer;
import net.minecraft.resources.ResourceLocation;

/**
 * Server-side registration of portal regions: large planar windows, such as a floor that shows another
 * dimension below it. Call on the server thread. Like pairs, regions last for the server session only, so register
 * yours again on every server start. Registering loads no chunks; each client streams what its window needs.
 */
public final class SkyesightPortalRegionApi {
    private SkyesightPortalRegionApi() {}
    /** Adds the region, or replaces the one with the same id. Both frame dimensions must exist. */
    public static void register(MinecraftServer server, PortalRegionDefinition definition) { PortalRegionManager.put(server,definition); }
    /** Same as {@link #register}. */
    public static void update(MinecraftServer server, PortalRegionDefinition definition) { register(server,definition); }
    /** Removes the region and closes its views on every client. Unknown ids are ignored. */
    public static void remove(MinecraftServer server, ResourceLocation id) { PortalRegionManager.remove(server,id); }
    /** The region registered under {@code id} this session, or null. */
    public static PortalRegionDefinition get(MinecraftServer server, ResourceLocation id) { return PortalRegionManager.get(server,id).orElse(null); }
}
