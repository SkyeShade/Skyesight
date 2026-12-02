package com.skyeshade.skyesight.api.client;

import net.minecraft.resources.ResourceLocation;

import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;

/**
 * Picks, on each client, the real texture behind a texture aperture. Use it when the server can't name the texture
 * because it lives in client resources: the server registers {@code PortalAperture.texture(key)} with any key in
 * your namespace, and your resolver turns that key into a texture path here. Returning null, or not registering a
 * resolver, uses the key itself as the texture.
 * <pre>{@code SkyesightApertureTextures.register("mymod", key -> MyVariants.maskFor(key));}</pre>
 * Register once during client setup.
 */
public final class SkyesightApertureTextures {
    private static final Map<String, Function<ResourceLocation, ResourceLocation>> RESOLVERS = new ConcurrentHashMap<>();

    private SkyesightApertureTextures() {
    }

    /** Resolves every aperture texture key in {@code namespace}. A second call for the same namespace replaces the first. */
    public static void register(String namespace, Function<ResourceLocation, ResourceLocation> resolver) {
        RESOLVERS.put(Objects.requireNonNull(namespace), Objects.requireNonNull(resolver));
    }

    /** The texture to load for {@code key}. */
    public static ResourceLocation resolve(ResourceLocation key) {
        var resolver = RESOLVERS.get(key.getNamespace());
        if (resolver == null) return key;
        try {
            var texture = resolver.apply(key);
            return texture == null ? key : texture;
        } catch (RuntimeException e) {
            return key;
        }
    }
}
