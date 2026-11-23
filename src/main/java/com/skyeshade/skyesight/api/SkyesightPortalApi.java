package com.skyeshade.skyesight.api;

import com.skyeshade.skyesight.network.SkyesightPortalPairPayload;
import com.skyeshade.skyesight.server.portal.PortalPairManager;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;

import java.util.Objects;
import java.util.UUID;

/**
 * Server-side registration of portal pairs. A pair is two endpoints that look into each other; every client sees
 * them as windows, and nothing crosses.
 * <p>
 * Call everything on the server thread. Registrations last for the server session only: keep your definitions in
 * your own saved data and register them again when the server starts.
 */
public final class SkyesightPortalApi {
    private SkyesightPortalApi() {
    }

    /**
     * Adds the pair, or replaces the pair with the same id. Registering an unchanged definition does nothing, so it's
     * fine to call this on every load. Both endpoint dimensions must exist on this server.
     */
    public static void register(MinecraftServer server, PortalDefinition definition) {
        Objects.requireNonNull(definition);
        requireServerThread(server);
        if (server.getLevel(definition.endpointA().dimension()) == null || server.getLevel(definition.endpointB().dimension()) == null)
            throw new IllegalArgumentException("Missing portal dimension");
        PortalPairManager.registerPair(server, definition.id(), definition.endpointA(), definition.endpointB(), definition.settings());
    }

    /** Same as {@link #register}; reads better when you're changing a pair that already exists. */
    public static void update(MinecraftServer server, PortalDefinition definition) {
        register(server, definition);
    }

    /** The pair registered under {@code id} this session, or null. */
    public static PortalDefinition get(MinecraftServer server, UUID id) {
        requireServerThread(server);
        return PortalPairManager.definition(id);
    }

    /** Removes the pair and closes its views on every client. Unknown ids are ignored. */
    public static void remove(MinecraftServer server, UUID id) {
        requireServerThread(server);
        PortalPairManager.removePair(server, id);
    }

    /**
     * The view id of one direction of a pair: {@code fromA} is the view you see when looking into endpoint A. Stable
     * across updates of the same pair, so you can key client-side state on it.
     */
    public static ResourceLocation portalDirectionId(UUID pairId, boolean fromA) {
        return ResourceLocation.parse(SkyesightPortalPairPayload.portalId(pairId, fromA));
    }

    private static void requireServerThread(MinecraftServer server) {
        if (!server.isSameThread()) throw new IllegalStateException("Portal pairs are managed on the server thread");
    }
}
