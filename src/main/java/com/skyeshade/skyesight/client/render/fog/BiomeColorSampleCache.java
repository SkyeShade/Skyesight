package com.skyeshade.skyesight.client.render.fog;

import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.world.phys.Vec3;

import java.util.HashMap;
import java.util.Map;
import java.util.function.Supplier;

/**
 * Remembers the biome colour blends (CubicSampler, 216 biome lookups each) behind ClientLevel.getSkyColor and
 * FogRenderer.setupColor while the portal stages run. Each view sets up fog for its own camera and then restores the
 * main camera's several times a frame, always from the same positions, so most blends repeat. A blend depends only
 * on the level, the sample position and (for fog) the partial tick, none of which change within one stage, and the
 * cache is emptied when the stage ends.
 */
public final class BiomeColorSampleCache {
    public static final int SKY = 1;
    public static final int FOG = 2;

    private static final Map<Key, Vec3> SAMPLES = new HashMap<>();
    private static int depth;

    private BiomeColorSampleCache() {}

    public static void begin() {
        if (depth++ == 0) {
            SAMPLES.clear();
        }
    }

    public static void end() {
        if (depth > 0 && --depth == 0) {
            SAMPLES.clear();
        }
    }

    public static Vec3 sample(Object level, int kind, Vec3 position, float partialTick, Supplier<Vec3> blend) {
        if (depth == 0 || level == null || position == null || !RenderSystem.isOnRenderThread()) {
            return blend.get();
        }
        Key key = new Key(level, kind, position.x, position.y, position.z, partialTick);
        Vec3 cached = SAMPLES.get(key);
        if (cached == null) {
            cached = blend.get();
            SAMPLES.put(key, cached);
        }
        return cached;
    }

    private record Key(Object level, int kind, double x, double y, double z, float partialTick) {}
}
