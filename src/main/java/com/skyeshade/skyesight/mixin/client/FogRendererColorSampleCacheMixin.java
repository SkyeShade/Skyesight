package com.skyeshade.skyesight.mixin.client;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.skyeshade.skyesight.client.render.fog.BiomeColorSampleCache;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.FogRenderer;
import net.minecraft.util.CubicSampler;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Lets repeated fog colour blends during the portal stages come from {@link BiomeColorSampleCache}. */
@Mixin(FogRenderer.class)
public abstract class FogRendererColorSampleCacheMixin {
    @WrapOperation(method = "setupColor", require = 0, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/util/CubicSampler;gaussianSampleVec3(Lnet/minecraft/world/phys/Vec3;Lnet/minecraft/util/CubicSampler$Vec3Fetcher;)Lnet/minecraft/world/phys/Vec3;"))
    private static Vec3 skyesight$cachedFogBlend(Vec3 position, CubicSampler.Vec3Fetcher fetcher, Operation<Vec3> original,
                                                @Local(argsOnly = true) ClientLevel level,
                                                @Local(argsOnly = true, ordinal = 0) float partialTicks) {
        return BiomeColorSampleCache.sample(level, BiomeColorSampleCache.FOG, position, partialTicks,
                () -> original.call(position, fetcher));
    }
}
