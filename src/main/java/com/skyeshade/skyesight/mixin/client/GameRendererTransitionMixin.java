package com.skyeshade.skyesight.mixin.client;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.skyeshade.skyesight.client.transition.SecondaryTransition;
import com.skyeshade.skyesight.client.transition.TraversalPortalClient;
import net.minecraft.client.Camera;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.LightTexture;
import org.joml.Matrix4f;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

@Mixin(GameRenderer.class)
public abstract class GameRendererTransitionMixin {
    @Unique private boolean skyesight$physicalRendered;
    @Unique private int skyesight$handLight;
    // The hand is lit from the physical level at the eye. Around a region seam the eye is routinely
    // somewhere that level has no light for: past its build limit just before the swap, and in a chunk
    // that has not arrived just after it. Both read as light 0, so the hand flashed dark on every
    // crossing. Keep the last light it really had until the level can answer again.
    @WrapOperation(method = "renderItemInHand", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/entity/EntityRenderDispatcher;getPackedLightCoords(Lnet/minecraft/world/entity/Entity;F)I"))
    private int skyesight$handLight(net.minecraft.client.renderer.entity.EntityRenderDispatcher dispatcher,
            net.minecraft.world.entity.Entity entity, float partialTick, Operation<Integer> original) {
        if (!com.skyeshade.skyesight.client.portal.PortalRegionClient.windows().isEmpty()) {
            var pos = net.minecraft.core.BlockPos.containing(entity.getLightProbePosition(partialTick));
            var level = entity.level();
            if (level.isOutsideBuildHeight(pos) || !level.hasChunk(pos.getX() >> 4, pos.getZ() >> 4)
                    || SecondaryTransition.concealsLoadingScreen()) return skyesight$handLight;
        }
        return skyesight$handLight = original.call(dispatcher, entity, partialTick);
    }
    @Inject(method = "render", at = @At("HEAD"))
    private void skyesight$frameStart(CallbackInfo ci) {
        TraversalPortalClient.beforePresentation();
        SecondaryTransition.frameStarted();
    }
    @WrapOperation(method = "renderLevel", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/LevelRenderer;renderLevel(Lnet/minecraft/client/DeltaTracker;ZLnet/minecraft/client/Camera;Lnet/minecraft/client/renderer/GameRenderer;Lnet/minecraft/client/renderer/LightTexture;Lorg/joml/Matrix4f;Lorg/joml/Matrix4f;)V"))
    private void skyesight$worldPresentation(LevelRenderer renderer, DeltaTracker timer, boolean outline,
            Camera camera, GameRenderer gameRenderer, LightTexture light, Matrix4f model, Matrix4f projection,
            Operation<Void> original) {
        TraversalPortalClient.beforeWorld(camera);
        skyesight$physicalRendered = SecondaryTransition.shouldRenderPhysical();
        if (skyesight$physicalRendered) {
            original.call(renderer, timer, outline, camera, gameRenderer, light, model, projection);
        }
    }
    @Inject(method = "renderLevel", at = @At(value = "INVOKE", target = "Lnet/neoforged/neoforge/client/ClientHooks;dispatchRenderStage(Lnet/neoforged/neoforge/client/event/RenderLevelStageEvent$Stage;Lnet/minecraft/client/renderer/LevelRenderer;Lcom/mojang/blaze3d/vertex/PoseStack;Lorg/joml/Matrix4f;Lorg/joml/Matrix4f;ILnet/minecraft/client/Camera;Lnet/minecraft/client/renderer/culling/Frustum;)V", shift = At.Shift.AFTER))
    private void skyesight$presentWorld(CallbackInfo ci) {
        if (skyesight$physicalRendered) SecondaryTransition.afterWorldFrame();
        // Replace only world color. GameRenderer still renders the normal hand, overlays and GUI.
        // Under an Iris shader pack this runs after the pack's composite; draw the scene in vanilla.
        try (var ignored = com.skyeshade.skyesight.client.compat.iris.SkyesightIrisCompat.useVanillaPipeline()) {
            SecondaryTransition.present();
        }
    }
}
