package com.skyeshade.skyesight.client.compat.sodium;

import net.neoforged.fml.ModList;

public final class SkyesightSodiumCompat {
    public static final String SODIUM_MOD_ID = "sodium";

    private SkyesightSodiumCompat() {}

    /**
     * True on Sodium 0.8+, where createTerrainRenderList returns a boolean and needs its own hook.
     * Reads the class file instead of loading it, so it is safe from the mixin plugin.
     */
    public static boolean isSodium08(ClassLoader loader) {
        return loader.getResource("net/caffeinemc/mods/sodium/client/render/chunk/lists/OcclusionSectionCollector.class") != null;
    }

    public static boolean isLoaded() {
        return ModList.get().isLoaded(SODIUM_MOD_ID);
    }
}
