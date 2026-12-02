package com.skyeshade.skyesight.mixin.client;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.skyeshade.skyesight.client.render.fog.BiomeColorSampleCache;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.util.CubicSampler;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Lets repeated sky colour blends during the portal stages come from {@link BiomeColorSampleCache}. */
@Mixin(ClientLevel.class)
public abstract class ClientLevelSkyColorSampleCacheMixin {
    @WrapOperation(method = "getSkyColor", require = 0, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/util/CubicSampler;gaussianSampleVec3(Lnet/minecraft/world/phys/Vec3;Lnet/minecraft/util/CubicSampler$Vec3Fetcher;)Lnet/minecraft/world/phys/Vec3;"))
    private Vec3 skyesight$cachedSkyBlend(Vec3 position, CubicSampler.Vec3Fetcher fetcher, Operation<Vec3> original) {
        // The sky blend is of biome colours alone; time of day and weather are applied after it.
        return BiomeColorSampleCache.sample(this, BiomeColorSampleCache.SKY, position, 0.0F,
                () -> original.call(position, fetcher));
    }
}
