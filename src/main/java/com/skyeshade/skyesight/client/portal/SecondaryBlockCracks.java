package com.skyeshade.skyesight.client.portal;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.SheetedDecalTextureGenerator;
import com.mojang.blaze3d.vertex.VertexSorting;
import com.skyeshade.skyesight.client.render.SecondarySceneFrame;
import com.skyeshade.skyesight.client.world.SecondaryEntityClock;
import com.skyeshade.skyesight.client.world.SkyesightVisualWorldManager;
import com.skyeshade.skyesight.network.SkyesightPortalMiningPayload;
import com.skyeshade.skyesight.remote.SkyesightRemoteViewRegistry;
import com.skyeshade.skyesight.Skyesight;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.model.ModelBakery;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.model.data.ModelData;
import org.joml.Matrix4f;

/** Block-breaking cracks streamed from a watched world, drawn inside that world's view. */
@EventBusSubscriber(modid = Skyesight.MODID, value = Dist.CLIENT)
public final class SecondaryBlockCracks {
    private static ByteBufferBuilder overlayBuffer;
    private SecondaryBlockCracks() {}

    public static void receive(SkyesightPortalMiningPayload payload) {
        if (!SkyesightRemoteViewRegistry.accepts(payload.viewId(), payload.generation(), payload.dimension()))
            return;
        var world = SkyesightVisualWorldManager.getIfCurrent(payload.viewId(), payload.dimension());
        if (world != null && !world.isClosed()) world.destroyProgress().update(payload.breakerId(), payload.pos(),
                payload.stage(), (long) SecondaryEntityClock.tickTime());
    }

    @SubscribeEvent
    public static void logout(ClientPlayerNetworkEvent.LoggingOut event) {
        if (overlayBuffer != null) {
            overlayBuffer.close();
            overlayBuffer = null;
        }
    }

    public static void render(SecondarySceneFrame scene) {
        if (scene.visualWorld() == null) return;
        var mc = Minecraft.getInstance();
        var camera = scene.view().camera().getPosition();
        var model = RenderSystem.getModelViewStack();
        var projection = new Matrix4f(RenderSystem.getProjectionMatrix());
        var sorting = RenderSystem.getVertexSorting();
        model.pushMatrix();
        try {
            model.set(scene.view().modelViewMatrix());
            RenderSystem.applyModelViewMatrix();
            RenderSystem.setProjectionMatrix(scene.view().projectionMatrix(), VertexSorting.DISTANCE_TO_ORIGIN);
            if (overlayBuffer == null) overlayBuffer = new ByteBufferBuilder(4096);
            for (var crack : scene.visualWorld().destroyProgress().visible((long) SecondaryEntityClock.tickTime())) {
                var pos = crack.pos();
                var state = scene.level().getBlockState(pos);
                if (state.isAir() || camera.distanceToSqr(Vec3.atCenterOf(pos)) > 1024
                        || !scene.view().frustum().isVisible(new AABB(pos))) continue;
                var stack = new PoseStack();
                stack.translate(pos.getX() - camera.x, pos.getY() - camera.y, pos.getZ() - camera.z);
                // Flush this view's geometry while its projection/stencil are installed. Never enqueue
                // destination vertices into a main-world batch whose eventual draw owns other matrices.
                var material = ModelBakery.DESTROY_TYPES.get(crack.stage());
                var breaking = new BufferBuilder(overlayBuffer, material.mode(), material.format());
                var consumer = new SheetedDecalTextureGenerator(breaking, stack.last(), 1);
                mc.getBlockRenderer().renderBreakingTexture(state, pos, scene.level(), stack, consumer, ModelData.EMPTY);
                var mesh = breaking.build();
                if (mesh != null) {
                    // Match vanilla's view-offset layering. Polygon offset alone can lose the
                    // coplanar depth test against the secondary terrain backend's surface.
                    // Keep depth testing and the caller's portal stencil intact.
                    material.setupRenderState();
                    model.pushMatrix();
                    try {
                        model.scale(0.99975586f);
                        RenderSystem.applyModelViewMatrix();
                        BufferUploader.drawWithShader(mesh);
                    } finally {
                        model.popMatrix();
                        RenderSystem.applyModelViewMatrix();
                        material.clearRenderState();
                    }
                }
            }
        } finally {
            model.popMatrix();
            RenderSystem.applyModelViewMatrix();
            RenderSystem.setProjectionMatrix(projection, sorting);
        }
    }
}
