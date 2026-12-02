package com.skyeshade.skyesight.client.portal;

import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexBuffer;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.blaze3d.vertex.VertexSorting;
import com.skyeshade.skyesight.client.compat.iris.SkyesightIrisCompat;
import com.skyeshade.skyesight.client.render.fog.SkyesightFogRenderer;
import com.skyeshade.skyesight.client.render.PortalCloudTerrainFrameDiagnostics;
import com.skyeshade.skyesight.client.render.SecondarySceneEnvironmentRenderer;
import com.skyeshade.skyesight.client.render.SkyesightIsolatedCloudRenderer;
import com.skyeshade.skyesight.client.render.SkyesightSecondaryRenderContext;
import com.skyeshade.skyesight.client.world.SkyesightVisualClientLevel;
import com.skyeshade.skyesight.mixin.client.CameraInvoker;
import com.skyeshade.skyesight.Skyesight;
import com.skyeshade.skyesight.SkyesightClientConfig;
import com.skyeshade.skyesight.SkyesightDebugConfig;
import net.minecraft.client.Camera;
import net.minecraft.client.CloudStatus;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.DimensionSpecialEffects;
import net.minecraft.client.renderer.FogRenderer;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL14;
import org.lwjgl.opengl.GL30;

import java.nio.ByteBuffer;
import java.nio.FloatBuffer;
import java.util.HashMap;
import java.util.Map;

public final class PortalSkyCaptureManager {
    // Working default: capture sky first and clouds second into one offscreen
    // environment texture, then the portal pass composites that texture opaquely
    // through the direct-stencil aperture. Clouds are currently background-only;
    // a later depth-aware implementation should use a separate/direct pass.
    private static final boolean ENABLE_PORTAL_CLOUD_CAPTURE = true;
    private static final boolean DISABLE_DARK_HORIZON_DURING_PORTAL_SKY_CAPTURE = true;
    private static final boolean FORCE_PORTAL_SKY_ALPHA_OPAQUE = true;
    private static final boolean USE_TERRAIN_PROJECTION_FOR_SKY_CAPTURE = true;
    private static final boolean FORCE_SKY_CAMERA_ABOVE_HORIZON = true;
    private static final boolean MATCH_VANILLA_SKY_CALLER_PRECONDITIONS = true;
    private static final boolean USE_PORTAL_E_FIXED_NETHER_FOG_FALLBACK = true;
    private static final RgbaSample PORTAL_E_FIXED_NETHER_FALLBACK_COLOR = new RgbaSample(42, 12, 9, 255);
    private static final ThreadLocal<Boolean> PORTAL_SKY_CAPTURE_ACTIVE = ThreadLocal.withInitial(() -> false);
    private static long lastCaptureSummaryLogNanos = 0L;
    private static long lastCaptureResolutionLogNanos = 0L;

    private enum PortalCloudMode {
        DISABLED,
        OFFSCREEN_VANILLA_INVOKER
    }

    private static final PortalCloudMode PORTAL_CLOUD_MODE = PortalCloudMode.OFFSCREEN_VANILLA_INVOKER;

    public enum Mode {
        MAIN_CAMERA_COPY,
        PORTAL_CAMERA_RENDER,
        // Emergency legacy fallback only; the stable path invokes vanilla LevelRenderer.renderSky into the offscreen environment target.
        PORTAL_CAMERA_CLONED
    }

    /**
     * @param screenRegion {x, y, width, height} of the main target this capture shows, pixel for pixel, or
     *                     {@code null} when it covers the whole main target
     */
    public record Capture(
            Mode mode,
            String key,
            TextureTarget target,
            int frameId,
            String summary,
            int[] screenRegion
    ) {
        public Capture(Mode mode, String key, TextureTarget target, int frameId, String summary) {
            this(mode, key, target, frameId, summary, null);
        }

        public boolean validForFrame(int frameId) {
            return this.target != null
                    && this.target.getColorTextureId() > 0
                    && this.frameId == frameId;
        }

        public int textureId() {
            return this.target == null ? -1 : this.target.getColorTextureId();
        }
    }

    private final Map<String, TextureTarget> targets = new HashMap<>();
    private final Map<String, Capture> captures = new HashMap<>();
    private final Map<String, DebugCloudReferencePattern> debugCloudReferencePatterns = new HashMap<>();
    private final SkyesightIsolatedCloudRenderer isolatedCloudRenderer = new SkyesightIsolatedCloudRenderer();

    public Capture captureMainCameraCopy(Minecraft minecraft, RenderLevelStageEvent event) {
        var mainTarget = minecraft.getMainRenderTarget();
        if (mainTarget == null || mainTarget.frameBufferId <= 0 || mainTarget.width <= 0 || mainTarget.height <= 0) {
            Capture capture = invalid(Mode.MAIN_CAMERA_COPY, "main", event.getRenderTick(), "invalid main target");
            this.captures.put("main", capture);
            return capture;
        }

        int framebufferBefore = GL30.glGetInteger(GL30.GL_FRAMEBUFFER_BINDING);
        int readFramebufferBefore = GL30.glGetInteger(GL30.GL_READ_FRAMEBUFFER_BINDING);
        int drawFramebufferBefore = GL30.glGetInteger(GL30.GL_DRAW_FRAMEBUFFER_BINDING);
        int[] viewportBefore = viewport();

        try {
            TextureTarget target = getOrCreate("main", mainTarget.width, mainTarget.height);
            GL30.glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, mainTarget.frameBufferId);
            GL30.glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, target.frameBufferId);
            GL30.glBlitFramebuffer(
                    0,
                    0,
                    mainTarget.width,
                    mainTarget.height,
                    0,
                    0,
                    target.width,
                    target.height,
                    GL11.GL_COLOR_BUFFER_BIT,
                    GL11.GL_NEAREST
            );
            Capture capture = new Capture(
                    Mode.MAIN_CAMERA_COPY,
                    "main",
                    target,
                    event.getRenderTick(),
                    "main-copy tex=" + target.getColorTextureId() + " size=" + target.width + "x" + target.height + " gl=" + drainGlErrors()
            );
            this.captures.put("main", capture);
            return capture;
        } catch (RuntimeException exception) {
            Capture capture = invalid(Mode.MAIN_CAMERA_COPY, "main", event.getRenderTick(), exception.getClass().getSimpleName() + ": " + exception.getMessage());
            this.captures.put("main", capture);
            return capture;
        } finally {
            GL30.glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, readFramebufferBefore);
            GL30.glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, drawFramebufferBefore);
            GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, framebufferBefore);
            RenderSystem.viewport(viewportBefore[0], viewportBefore[1], viewportBefore[2], viewportBefore[3]);
        }
    }



    public Capture capturePortalCameraSky(
            Minecraft minecraft,
            RenderLevelStageEvent event,
            String key,
            ClientLevel targetLevel,
            String targetLevelSource,
            Camera camera,
            Quaternionf cameraRotation,
            Matrix4f terrainProjection,
            String terrainProjectionSummary,
            double terrainFov,
            int targetWidth,
            int targetHeight
    ) {
        return capturePortalCameraSky(
                minecraft,
                event,
                key,
                targetLevel,
                targetLevelSource,
                camera,
                cameraRotation,
                terrainProjection,
                terrainProjectionSummary,
                terrainFov,
                targetWidth,
                targetHeight,
                null, minecraft.options.getEffectiveRenderDistance(), null
        );
    }

    Capture capturePortalCameraSky(
            Minecraft minecraft,
            RenderLevelStageEvent event,
            String key,
            ClientLevel targetLevel,
            String targetLevelSource,
            Camera camera,
            Quaternionf cameraRotation,
            Matrix4f terrainProjection,
            String terrainProjectionSummary,
            double terrainFov,
            int targetWidth,
            int targetHeight,
            ResourceLocation diagnosticViewId, int renderDistanceChunks,
            int[] apertureRect
    ) {
        ClientLevel level = targetLevel;
        var mainTarget = minecraft.getMainRenderTarget();
        if (level == null || (level instanceof SkyesightVisualClientLevel visual
                && visual.skyesightLastEnvironmentUpdateMillis() == 0)
                || mainTarget == null || mainTarget.width <= 0 || mainTarget.height <= 0) {
            Capture capture = invalid(Mode.PORTAL_CAMERA_RENDER, key, event.getRenderTick(), "invalid level/main target");
            this.captures.put(key, capture);
            return capture;
        }
        int captureWidth = targetWidth <= 0 ? mainTarget.width : targetWidth;
        int captureHeight = targetHeight <= 0 ? mainTarget.height : targetHeight;
        // The capture is read back only through the view's stencil, which lies inside its aperture's screen
        // rectangle. So only a region around that rectangle is drawn, into a target of the region's size, with the
        // projection narrowed to it: each pixel gets exactly what the full-size capture had there.
        int[] screenRegion = null;
        if (apertureRect != null && captureWidth == mainTarget.width && captureHeight == mainTarget.height) {
            screenRegion = captureRegion(apertureRect, captureWidth, captureHeight, this.targets.get(key));
            captureWidth = screenRegion[2];
            captureHeight = screenRegion[3];
        }

        int framebufferBefore = GL30.glGetInteger(GL30.GL_FRAMEBUFFER_BINDING);
        int readFramebufferBefore = GL30.glGetInteger(GL30.GL_READ_FRAMEBUFFER_BINDING);
        int drawFramebufferBefore = GL30.glGetInteger(GL30.GL_DRAW_FRAMEBUFFER_BINDING);
        int[] viewportBefore = viewport();
        Matrix4f previousProjection = new Matrix4f(RenderSystem.getProjectionMatrix());
        VertexSorting previousSorting = RenderSystem.getVertexSorting();
        var modelViewStack = RenderSystem.getModelViewStack();
        modelViewStack.pushMatrix();
        boolean depthTestBefore = GL11.glIsEnabled(GL11.GL_DEPTH_TEST);
        boolean blendBefore = GL11.glIsEnabled(GL11.GL_BLEND);
        int blendSrcRgbBefore = GL11.glGetInteger(GL14.GL_BLEND_SRC_RGB);
        int blendDstRgbBefore = GL11.glGetInteger(GL14.GL_BLEND_DST_RGB);
        int blendSrcAlphaBefore = GL11.glGetInteger(GL14.GL_BLEND_SRC_ALPHA);
        int blendDstAlphaBefore = GL11.glGetInteger(GL14.GL_BLEND_DST_ALPHA);
        boolean cullBefore = GL11.glIsEnabled(GL11.GL_CULL_FACE);
        boolean depthMaskBefore = GL11.glGetBoolean(GL11.GL_DEPTH_WRITEMASK);
        boolean[] colorMaskBefore = colorMask();
        float[] shaderColorBefore = RenderSystem.getShaderColor().clone();
        ShaderInstance shaderBefore = RenderSystem.getShader();
        int texture0Before = RenderSystem.getShaderTexture(0);
        RgbaSample fogColorBeforeCapture = currentClearColor();
        RgbaSample clearColorBeforeCapture = fogColorBeforeCapture;
        Vec3 cameraPositionBeforeCapture = null;
        boolean cameraPositionAdjustedForSky = false;

        try {
            TextureTarget target = getOrCreate(key, captureWidth, captureHeight);
            // Capture starts after the physical dimension's sky hook. Its blend factors
            // are not necessarily vanilla's, even when blending itself is disabled.
            RenderSystem.defaultBlendFunc();
            target.bindWrite(true);
            RenderSystem.viewport(0, 0, target.width, target.height);
            RenderSystem.colorMask(true, true, true, true);
            RenderSystem.depthMask(true);
            RenderSystem.disableBlend();
            RenderSystem.enableDepthTest();
            RenderSystem.enableCull();
            RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, 1.0F);

            float partialTick = event.getPartialTick().getGameTimeDeltaPartialTick(true);
            double fallbackFov = minecraft.options.fov().get();
            Matrix4f fallbackProjection = minecraft.gameRenderer.getProjectionMatrix(fallbackFov);
            Matrix4f projection = USE_TERRAIN_PROJECTION_FOR_SKY_CAPTURE && terrainProjection != null
                    ? new Matrix4f(terrainProjection)
                    : fallbackProjection;
            if (screenRegion != null) {
                projection = PortalApertureScreenBounds.cropToPixels(projection, screenRegion,
                        mainTarget.width, mainTarget.height);
            }
            Matrix4f frustum = new Matrix4f().rotation(new Quaternionf(cameraRotation).conjugate());
            Vec3 truePortalCameraPosition = camera.getPosition();
            cameraPositionBeforeCapture = truePortalCameraPosition;
            double originalCameraY = truePortalCameraPosition.y();
            double horizon = level.getLevelData().getHorizonHeight(level);
            boolean originalBelowHorizon = originalCameraY - horizon < 0.0D;
            boolean cameraYAdjusted = false;
            double effectiveCameraY = originalCameraY;
            if (FORCE_SKY_CAMERA_ABOVE_HORIZON && originalBelowHorizon) {
                effectiveCameraY = SecondarySceneEnvironmentRenderer.skyPosition(level, truePortalCameraPosition).y;
                ((CameraInvoker) camera).skyesight$setPosition(new Vec3(
                        truePortalCameraPosition.x(),
                        effectiveCameraY,
                        truePortalCameraPosition.z()
                ));
                cameraYAdjusted = true;
                cameraPositionAdjustedForSky = true;
            }
            String dimension = String.valueOf(level.dimension().location());
            String skyType = level.effects().skyType().name();
            boolean normalSkyType = level.effects().skyType() == DimensionSpecialEffects.SkyType.NORMAL;
            boolean targetIsPhysicalLevel = level == minecraft.level;
            boolean portalENetherTarget = "E".equals(key) && level.dimension() == Level.NETHER;
            boolean disableTargetFogSetup = portalENetherTarget && USE_PORTAL_E_FIXED_NETHER_FOG_FALLBACK;
            String targetFogMode = "TARGET_LEVEL_FOG_SETUP";
            RgbaSample vanillaCallerClearColor;
            if (disableTargetFogSetup) {
                targetFogMode = "FIXED_NETHER_FALLBACK";
                vanillaCallerClearColor = PORTAL_E_FIXED_NETHER_FALLBACK_COLOR;
            } else if (MATCH_VANILLA_SKY_CALLER_PRECONDITIONS) {
                vanillaCallerClearColor = setupVanillaCallerClearState(minecraft, level, camera, partialTick, renderDistanceChunks);
            } else {
                targetFogMode = "MATCH_VANILLA_CALLER_DISABLED";
                Vec3 skyColor = level.getSkyColor(camera.getPosition(), partialTick);
                vanillaCallerClearColor = RgbaSample.fromUnit(skyColor.x(), skyColor.y(), skyColor.z(), 1.0D);
            }
            RgbaSample selectedBaseColor = vanillaCallerClearColor;
            String clearColorSource = disableTargetFogSetup ? "fixedNetherFallback" : "vanillaCallerFogClearColor";
            target.setClearColor(selectedBaseColor.redFloat(), selectedBaseColor.greenFloat(), selectedBaseColor.blueFloat(), 1.0F);
            target.clear(Minecraft.ON_OSX);
            target.bindWrite(true);
            RenderSystem.viewport(0, 0, target.width, target.height);

            modelViewStack.identity();
            RenderSystem.applyModelViewMatrix();
            RenderSystem.setProjectionMatrix(projection, VertexSorting.DISTANCE_TO_ORIGIN);
            PORTAL_SKY_CAPTURE_ACTIVE.set(true);
            String skippedVanillaSkyReason = "-";
            String renderer;
            String skyRenderer;
            if (targetIsPhysicalLevel && normalSkyType) {
                renderer = renderVanillaSkyCapture(minecraft, level, camera, frustum, projection, partialTick, renderDistanceChunks);
                skyRenderer = renderer.startsWith("clonedFallbackAfterVanillaFailure")
                        ? "clonedTargetLevel"
                        : "vanillaLevelRenderer";
            } else {
                renderer = renderClonedTargetLevelSkyCapture(minecraft, level, camera, frustum, projection, partialTick, renderDistanceChunks);
                skyRenderer = "clonedTargetLevel";
                skippedVanillaSkyReason = targetIsPhysicalLevel
                        ? "skyType " + skyType + " is not NORMAL"
                        : "target level differs from physical LevelRenderer level";
            }
            PORTAL_SKY_CAPTURE_ACTIVE.set(false);
            if (cameraYAdjusted) {
                ((CameraInvoker) camera).skyesight$setPosition(truePortalCameraPosition);
                cameraPositionAdjustedForSky = false;
            }
            // Vanilla switches from sky fog to terrain fog before its cloud pass.
            SkyesightFogRenderer.setupForPlayerTerrain(
                    level, camera, partialTick, renderDistanceChunks);
            // The portal environment texture contains sky first, then first-pass clouds.
            // Clouds are background-only here and may appear behind all portal terrain;
            // depth-aware clouds would need a later separate/direct pass.
            CloudCaptureResult cloudResult = capturePortalClouds(
                    key,
                    minecraft,
                    level,
                    target,
                    truePortalCameraPosition,
                    camera,
                    frustum,
                    projection,
                    partialTick,
                    targetIsPhysicalLevel,
                    "vanillaLevelRenderer".equals(renderer),
                    event.getRenderTick()
            );
            if (cloudResult.succeeded()) {
                renderDebugCloudReferences(
                        key,
                        level,
                        target,
                        truePortalCameraPosition,
                        cameraRotation,
                        frustum,
                        projection
                );
            }
            boolean alphaFixApplied = forceCaptureAlphaOpaque(target);
            boolean vanillaInvokerUsed = "vanillaLevelRenderer".equals(renderer);
            boolean clonedFallbackUsed = renderer.startsWith("clonedFallbackAfterVanillaFailure");
            String glError = drainGlErrors();
            GL30.glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, readFramebufferBefore);
            GL30.glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, drawFramebufferBefore);
            GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, framebufferBefore);
            RenderSystem.viewport(viewportBefore[0], viewportBefore[1], viewportBefore[2], viewportBefore[3]);
            FogRestoreResult fogRestoreResult = restoreMainWorldFogState(minecraft, event, partialTick, key, fogColorBeforeCapture);
            String summary = "portal=" + key
                    + " captureMode=PORTAL_CAMERA_RENDER"
                    + " targetDimension=" + dimension
                    + " targetLevelSource=" + emptyDash(targetLevelSource)
                    + " renderer=" + renderer
                    + " skyRenderer=" + skyRenderer
                    + " skyType=" + skyType
                    + " targetFogMode=" + targetFogMode
                    + " usedVanillaInvoker=" + yesNo(vanillaInvokerUsed)
                    + " skippedVanillaSkyReason=" + skippedVanillaSkyReason
                    + " fallbackUsed=" + yesNo(clonedFallbackUsed)
                    + " alphaFixApplied=" + yesNo(alphaFixApplied)
                    + " clearColorSource=" + clearColorSource
                    + " fogRestored=" + yesNo(fogRestoreResult.fogRestored())
                    + " cloudsEnabled=" + yesNo(cloudResult.cloudsEnabled())
                    + " cloudStatus=" + cloudResult.cloudStatus()
                    + " cloudRenderSucceeded=" + yesNo(cloudResult.succeeded())
                    + " cloudSkippedReason=" + cloudResult.skippedReason()
                    + " tex=" + target.getColorTextureId()
                    + " size=" + target.width + "x" + target.height
                    + " glError=" + glError;
            logCaptureSummaryThrottled(summary);
            logCaptureResolutionThrottled(mainTarget.width, mainTarget.height, target.width, target.height);

            Capture capture = new Capture(
                    Mode.PORTAL_CAMERA_RENDER,
                    key,
                    target,
                    event.getRenderTick(),
                    summary,
                    screenRegion
            );
            if (diagnosticViewId != null && targetIsPhysicalLevel && cloudResult.succeeded()) {
                PortalCloudTerrainFrameDiagnostics.recordCloudFrame(
                        diagnosticViewId,
                        event.getRenderTick(),
                        truePortalCameraPosition,
                        cameraRotation,
                        frustum,
                        projection,
                        cloudResult.cloudTicks(),
                        truePortalCameraPosition,
                        target.frameBufferId,
                        capture.frameId()
                );
            }
            this.captures.put(key, capture);
            return capture;
        } catch (RuntimeException exception) {
            Capture capture = invalid(Mode.PORTAL_CAMERA_RENDER, key, event.getRenderTick(), exception.getClass().getSimpleName() + ": " + exception.getMessage());
            this.captures.put(key, capture);
            return capture;
        } finally {
            PORTAL_SKY_CAPTURE_ACTIVE.set(false);
            if (cameraPositionAdjustedForSky && cameraPositionBeforeCapture != null) {
                ((CameraInvoker) camera).skyesight$setPosition(cameraPositionBeforeCapture);
            }
            modelViewStack.popMatrix();
            RenderSystem.applyModelViewMatrix();
            RenderSystem.setProjectionMatrix(previousProjection, previousSorting);
            GL30.glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, readFramebufferBefore);
            GL30.glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, drawFramebufferBefore);
            GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, framebufferBefore);
            RenderSystem.viewport(viewportBefore[0], viewportBefore[1], viewportBefore[2], viewportBefore[3]);
            if (shaderBefore != null) {
                RenderSystem.setShader(() -> shaderBefore);
            }
            RenderSystem.setShaderTexture(0, texture0Before);
            RenderSystem.setShaderColor(
                    shaderColorBefore[0],
                    shaderColorBefore[1],
                    shaderColorBefore[2],
                    shaderColorBefore[3]
            );
            setClearColor(clearColorBeforeCapture);
            RenderSystem.depthMask(depthMaskBefore);
            RenderSystem.colorMask(colorMaskBefore[0], colorMaskBefore[1], colorMaskBefore[2], colorMaskBefore[3]);
            setEnabled(GL11.GL_DEPTH_TEST, depthTestBefore);
            RenderSystem.blendFuncSeparate(blendSrcRgbBefore, blendDstRgbBefore,
                    blendSrcAlphaBefore, blendDstAlphaBefore);
            setEnabled(GL11.GL_BLEND, blendBefore);
            setEnabled(GL11.GL_CULL_FACE, cullBefore);
        }
    }

    private static String renderVanillaSkyCapture(Minecraft minecraft, ClientLevel level, Camera camera,
            Matrix4f frustum, Matrix4f projection, float partialTick, int renderDistanceChunks) {
        return SecondarySceneEnvironmentRenderer.renderSky(
                minecraft, level, camera, frustum, projection, partialTick, renderDistanceChunks, true);
    }

    private static String renderClonedTargetLevelSkyCapture(Minecraft minecraft, ClientLevel level, Camera camera,
            Matrix4f frustum, Matrix4f projection, float partialTick, int renderDistanceChunks) {
        return SecondarySceneEnvironmentRenderer.renderSky(
                minecraft, level, camera, frustum, projection, partialTick, renderDistanceChunks, false);
    }
    private CloudCaptureResult capturePortalClouds(
            String cacheKey,
            Minecraft minecraft,
            ClientLevel level,
            TextureTarget target,
            Vec3 truePortalCameraPosition,
            Camera cloudCamera,
            Matrix4f frustum,
            Matrix4f projection,
            float partialTick,
            boolean targetIsPhysicalLevel,
            boolean vanillaSkyCaptureSucceeded,
            int renderFrame
    ) {
        CloudStatus cloudStatus = minecraft.options.getCloudsType();
        boolean shaderPackActive = SkyesightIrisCompat.isShaderPackInUse();

        if (!ENABLE_PORTAL_CLOUD_CAPTURE) {
            return CloudCaptureResult.skipped(cloudStatus, "portal clouds disabled");
        }
        if (PORTAL_CLOUD_MODE == PortalCloudMode.DISABLED) {
            return CloudCaptureResult.skipped(cloudStatus, "cloud mode disabled");
        }
        if (cloudStatus == CloudStatus.OFF) {
            return CloudCaptureResult.skipped(cloudStatus, "minecraft clouds off");
        }
        // renderClouds invokes DimensionSpecialEffects before testing vanilla cloud height.

        if (target == null || target.frameBufferId <= 0) {
            return CloudCaptureResult.skipped(cloudStatus, "sky capture target unavailable");
        }
        if (shaderPackActive) {
            return CloudCaptureResult.skipped(cloudStatus, "shaderpack active");
        }

        // Sodium's cloud replacement reads getMainCamera(), ignoring vanilla's XYZ
        // arguments. Scope both the camera and output for that same destination draw.
        try (var cloudScope = SkyesightSecondaryRenderContext.push(
                target, cloudCamera, minecraft.getMainRenderTarget())) {
            target.bindWrite(true);
            RenderSystem.viewport(0, 0, target.width, target.height);
            RenderSystem.colorMask(true, true, true, true);
            RenderSystem.enableDepthTest();
            RenderSystem.depthMask(true);
            RenderSystem.disableBlend();
            RenderSystem.enableCull();
            RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, 1.0F);
            RenderSystem.setProjectionMatrix(projection, VertexSorting.DISTANCE_TO_ORIGIN);
            var modelViewStack = RenderSystem.getModelViewStack();
            modelViewStack.identity();
            RenderSystem.applyModelViewMatrix();
            FogRenderer.levelFogColor();

            PoseStack poseStack = new PoseStack();
            SkyesightIsolatedCloudRenderer.RenderResult renderResult =
                    SecondarySceneEnvironmentRenderer.renderClouds(
                            this.isolatedCloudRenderer, cacheKey, minecraft, level, frustum, projection,
                            truePortalCameraPosition, partialTick, renderFrame, target.frameBufferId);
            return CloudCaptureResult.succeeded(
                    cloudStatus,
                    renderResult.ticks()
            );
        } catch (RuntimeException exception) {
            return CloudCaptureResult.failed(
                    cloudStatus,
                    exception.getClass().getSimpleName() + ": " + exception.getMessage()
            );
        } finally {
            RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, 1.0F);
        }
    }

    private static RgbaSample setupVanillaCallerClearState(Minecraft minecraft, ClientLevel level, Camera camera,
            float partialTick, int radius) {
        float[] color = SecondarySceneEnvironmentRenderer.prepareBackground(
                minecraft, level, camera, partialTick, radius);
        return RgbaSample.fromUnit(color[0], color[1], color[2], 1);
    }
    private static FogRestoreResult restoreMainWorldFogState(
            Minecraft minecraft,
            RenderLevelStageEvent event,
            float partialTick,
            String portalKey,
            RgbaSample fogColorBeforeCapture
    ) {
        if (minecraft.level == null || event.getCamera() == null) {
            return new FogRestoreResult(false);
        }

        try {
            FogRenderer.setupColor(
                    event.getCamera(),
                    partialTick,
                    minecraft.level,
                    minecraft.options.getEffectiveRenderDistance(),
                    minecraft.gameRenderer.getDarkenWorldAmount(partialTick)
            );
            FogRenderer.levelFogColor();
            RgbaSample restoredColor = currentClearColor();
            boolean leakDetected = "E".equals(portalKey)
                    && fogColorBeforeCapture != null
                    && restoredColor.rgbDistance(fogColorBeforeCapture) > 12;
            return new FogRestoreResult(!leakDetected);
        } catch (RuntimeException exception) {
            return new FogRestoreResult(false);
        }
    }

    private static RgbaSample currentClearColor() {
        FloatBuffer buffer = BufferUtils.createFloatBuffer(4);
        GL11.glGetFloatv(GL11.GL_COLOR_CLEAR_VALUE, buffer);
        return RgbaSample.fromUnit(buffer.get(0), buffer.get(1), buffer.get(2), buffer.get(3));
    }

    private static void setClearColor(RgbaSample color) {
        if (color != null) {
            RenderSystem.clearColor(color.redFloat(), color.greenFloat(), color.blueFloat(), color.alpha / 255.0F);
        }
    }

    public Capture capture(String key) {
        return this.captures.get(key);
    }

    public static boolean skipDarkHorizonForCurrentCapture() {
        return DISABLE_DARK_HORIZON_DURING_PORTAL_SKY_CAPTURE && PORTAL_SKY_CAPTURE_ACTIVE.get();
    }

    public static boolean onDarkHorizonDrawAttempt() {
        return skipDarkHorizonForCurrentCapture();
    }

    public static boolean onSkyBufferDrawAttempt() {
        return false;
    }

    public static void onSkyBufferDrawn() {
    }

    private static boolean forceCaptureAlphaOpaque(TextureTarget target) {
        if (!FORCE_PORTAL_SKY_ALPHA_OPAQUE || target == null || target.frameBufferId <= 0) {
            return false;
        }

        target.bindWrite(true);
        RenderSystem.viewport(0, 0, target.width, target.height);
        RenderSystem.colorMask(false, false, false, true);
        RenderSystem.disableBlend();
        RenderSystem.disableDepthTest();
        RenderSystem.depthMask(false);
        RenderSystem.disableCull();
        RenderSystem.setShader(GameRenderer::getPositionColorShader);
        RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, 1.0F);

        Matrix4f overlayProjection = new Matrix4f().setOrtho(
                0.0F,
                target.width,
                target.height,
                0.0F,
                -1.0F,
                1.0F
        );
        RenderSystem.setProjectionMatrix(overlayProjection, VertexSorting.ORTHOGRAPHIC_Z);
        var modelViewStack = RenderSystem.getModelViewStack();
        modelViewStack.identity();
        RenderSystem.applyModelViewMatrix();

        Matrix4f matrix = new Matrix4f();
        var buffer = Tesselator.getInstance().begin(
                VertexFormat.Mode.QUADS,
                DefaultVertexFormat.POSITION_COLOR
        );
        buffer.addVertex(matrix, 0.0F, target.height, 0.0F).setColor(255, 255, 255, 255);
        buffer.addVertex(matrix, target.width, target.height, 0.0F).setColor(255, 255, 255, 255);
        buffer.addVertex(matrix, target.width, 0.0F, 0.0F).setColor(255, 255, 255, 255);
        buffer.addVertex(matrix, 0.0F, 0.0F, 0.0F).setColor(255, 255, 255, 255);
        BufferUploader.drawWithShader(buffer.buildOrThrow());

        RenderSystem.colorMask(true, true, true, true);
        RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, 1.0F);
        return true;
    }

    private static void logCaptureSummaryThrottled(String summary) {
        if (!SkyesightDebugConfig.VERBOSE_RENDER) {
            return;
        }
        long now = System.nanoTime();
        if (now - lastCaptureSummaryLogNanos > 2_000_000_000L) {
            lastCaptureSummaryLogNanos = now;
            Skyesight.LOGGER.info("[Skyesight] Portal sky capture summary {}", summary);
        }
    }

    private void renderDebugCloudReferences(
            String key,
            ClientLevel level,
            TextureTarget target,
            Vec3 cameraPosition,
            Quaternionf cameraRotation,
            Matrix4f frustum,
            Matrix4f projection
    ) {
        if (!SkyesightDebugConfig.SKY_CAPTURE_AUDIT || key == null || level == null || target == null) {
            return;
        }
        float cloudHeight = level.effects().getCloudHeight();
        if (!Float.isFinite(cloudHeight)) {
            return;
        }

        DebugCloudReferencePattern pattern = this.debugCloudReferencePatterns.computeIfAbsent(
                key,
                ignored -> createDebugCloudReferencePattern(cameraPosition, cameraRotation, cloudHeight + 2.0D)
        );

        boolean depthTestBefore = GL11.glIsEnabled(GL11.GL_DEPTH_TEST);
        boolean blendBefore = GL11.glIsEnabled(GL11.GL_BLEND);
        boolean cullBefore = GL11.glIsEnabled(GL11.GL_CULL_FACE);
        boolean depthMaskBefore = GL11.glGetBoolean(GL11.GL_DEPTH_WRITEMASK);
        float lineWidthBefore = RenderSystem.getShaderLineWidth();
        float[] shaderColorBefore = RenderSystem.getShaderColor().clone();
        ShaderInstance shaderBefore = RenderSystem.getShader();

        try {
            target.bindWrite(true);
            RenderSystem.viewport(0, 0, target.width, target.height);
            RenderSystem.disableDepthTest();
            RenderSystem.depthMask(false);
            RenderSystem.disableBlend();
            RenderSystem.disableCull();
            RenderSystem.lineWidth(4.0F);
            RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, 1.0F);

            PoseStack poseStack = new PoseStack();
            poseStack.mulPose(frustum);
            Matrix4f modelView = poseStack.last().pose();
            BufferBuilder builder = Tesselator.getInstance().begin(
                    VertexFormat.Mode.DEBUG_LINES,
                    DefaultVertexFormat.POSITION_COLOR
            );
            addDebugReference(builder, pattern.center(), cameraPosition, 255, 64, 255);
            addDebugReference(builder, pattern.left(), cameraPosition, 64, 255, 64);
            addDebugReference(builder, pattern.right(), cameraPosition, 64, 192, 255);

            try (VertexBuffer vertexBuffer = new VertexBuffer(VertexBuffer.Usage.STATIC)) {
                vertexBuffer.bind();
                vertexBuffer.upload(builder.buildOrThrow());
                vertexBuffer.bind();
                vertexBuffer.drawWithShader(modelView, projection, GameRenderer.getPositionColorShader());
            } finally {
                VertexBuffer.unbind();
            }
        } finally {
            setEnabled(GL11.GL_DEPTH_TEST, depthTestBefore);
            setEnabled(GL11.GL_BLEND, blendBefore);
            setEnabled(GL11.GL_CULL_FACE, cullBefore);
            RenderSystem.depthMask(depthMaskBefore);
            RenderSystem.lineWidth(lineWidthBefore);
            RenderSystem.setShaderColor(
                    shaderColorBefore[0],
                    shaderColorBefore[1],
                    shaderColorBefore[2],
                    shaderColorBefore[3]
            );
            if (shaderBefore != null) {
                RenderSystem.setShader(() -> shaderBefore);
            }
        }
    }

    private static DebugCloudReferencePattern createDebugCloudReferencePattern(
            Vec3 cameraPosition,
            Quaternionf cameraRotation,
            double cloudY
    ) {
        Vector3f rotatedForward = new Vector3f(0.0F, 0.0F, -1.0F)
                .rotate(new Quaternionf(cameraRotation));
        Vec3 forward = new Vec3(rotatedForward.x(), 0.0D, rotatedForward.z());
        if (forward.lengthSqr() < 1.0E-8D) {
            forward = new Vec3(1.0D, 0.0D, 0.0D);
        } else {
            forward = forward.normalize();
        }
        Vec3 right = forward.cross(new Vec3(0.0D, 1.0D, 0.0D)).normalize();
        Vec3 center = new Vec3(
                cameraPosition.x() + forward.x() * 128.0D,
                cloudY,
                cameraPosition.z() + forward.z() * 128.0D
        );
        DebugCloudReferencePattern pattern = new DebugCloudReferencePattern(
                center,
                center.subtract(right.scale(40.0D)),
                center.add(right.scale(40.0D))
        );
        Skyesight.LOGGER.info(
                "[Skyesight] CLOUD_REFERENCE_INIT center={} left={} right={}",
                pattern.center(),
                pattern.left(),
                pattern.right()
        );
        return pattern;
    }

    private static void addDebugReference(
            BufferBuilder builder,
            Vec3 worldPosition,
            Vec3 cameraPosition,
            int red,
            int green,
            int blue
    ) {
        Vec3 relative = worldPosition.subtract(cameraPosition);
        addDebugLine(builder, relative.add(-6.0D, 0.0D, 0.0D), relative.add(6.0D, 0.0D, 0.0D), red, green, blue);
        addDebugLine(builder, relative.add(0.0D, 0.0D, -6.0D), relative.add(0.0D, 0.0D, 6.0D), red, green, blue);
        addDebugLine(builder, relative.add(0.0D, -12.0D, 0.0D), relative.add(0.0D, 12.0D, 0.0D), red, green, blue);
    }

    private static void addDebugLine(
            BufferBuilder builder,
            Vec3 from,
            Vec3 to,
            int red,
            int green,
            int blue
    ) {
        builder.addVertex((float) from.x(), (float) from.y(), (float) from.z()).setColor(red, green, blue, 255);
        builder.addVertex((float) to.x(), (float) to.y(), (float) to.z()).setColor(red, green, blue, 255);
    }

    private static void logCaptureResolutionThrottled(
            int mainFramebufferWidth,
            int mainFramebufferHeight,
            int skyCaptureWidth,
            int skyCaptureHeight
    ) {
        if (!SkyesightDebugConfig.SKY_CAPTURE_AUDIT) {
            return;
        }
        long now = System.nanoTime();
        if (now - lastCaptureResolutionLogNanos > 2_000_000_000L) {
            lastCaptureResolutionLogNanos = now;
            Skyesight.LOGGER.info(
                    "[Skyesight] SKY_CAPTURE_RESOLUTION mainFramebuffer={}x{} skyCapture={}x{} boundsScalingEnabled={}",
                    mainFramebufferWidth,
                    mainFramebufferHeight,
                    skyCaptureWidth,
                    skyCaptureHeight,
                    SkyesightClientConfig.enableBoundsScaledPortalResolution()
            );
        }
    }

    private static String yesNo(boolean value) {
        return value ? "yes" : "no";
    }

    private static String emptyDash(String value) {
        return value == null || value.isBlank() ? "-" : value;
    }

    private record FogRestoreResult(boolean fogRestored) {}

    private record DebugCloudReferencePattern(Vec3 center, Vec3 left, Vec3 right) {}

    private record CloudCaptureResult(
            boolean cloudsEnabled,
            String cloudStatus,
            boolean succeeded,
            String skippedReason,
            int cloudTicks
    ) {
        private static CloudCaptureResult skipped(
                CloudStatus cloudStatus,
                String reason
        ) {
            return new CloudCaptureResult(
                    false,
                    cloudStatus.name(),
                    false,
                    reason,
                    -1
            );
        }

        private static CloudCaptureResult succeeded(
                CloudStatus cloudStatus,
                int cloudTicks
        ) {
            return new CloudCaptureResult(
                    true,
                    cloudStatus.name(),
                    true,
                    "-",
                    cloudTicks
            );
        }

        private static CloudCaptureResult failed(
                CloudStatus cloudStatus,
                String reason
        ) {
            return new CloudCaptureResult(
                    true,
                    cloudStatus.name(),
                    false,
                    reason,
                    -1
            );
        }
    }

    private record RgbaSample(int red, int green, int blue, int alpha) {
        private static RgbaSample fromUnit(double red, double green, double blue, double alpha) {
            return new RgbaSample(toByte(red), toByte(green), toByte(blue), toByte(alpha));
        }

        private float redFloat() {
            return this.red / 255.0F;
        }

        private float greenFloat() {
            return this.green / 255.0F;
        }

        private float blueFloat() {
            return this.blue / 255.0F;
        }

        private int rgbDistance(RgbaSample other) {
            if (other == null) {
                return -1;
            }
            return Math.abs(this.red - other.red)
                    + Math.abs(this.green - other.green)
                    + Math.abs(this.blue - other.blue);
        }

        private static int toByte(double value) {
            return Mth.clamp((int) Math.round(value * 255.0D), 0, 255);
        }

        @Override
        public String toString() {
            return "(" + this.red + "," + this.green + "," + this.blue + "," + this.alpha + ")";
        }
    }

    public void close() {
        for (TextureTarget target : this.targets.values()) {
            target.destroyBuffers();
        }
        this.targets.clear();
        this.captures.clear();
        this.debugCloudReferencePatterns.clear();
        this.isolatedCloudRenderer.close();
    }

    public void removeCloudState(String key) {
        this.isolatedCloudRenderer.remove(key);
        var target = this.targets.remove(key);
        if (target != null) target.destroyBuffers();
        this.captures.remove(key);
        this.debugCloudReferencePatterns.remove(key);
    }

    private static final int CAPTURE_REGION_STEP = 32;

    /**
     * The main-target region {x, y, width, height} to capture for an aperture rectangle: the rectangle grown to
     * whole steps of {@link #CAPTURE_REGION_STEP} pixels, or to the target the key already has when that still fits
     * and is not much larger, so the target is not reallocated every frame as the rectangle moves. Kept on screen.
     */
    private static int[] captureRegion(int[] rect, int mainWidth, int mainHeight, TextureTarget current) {
        int width = Math.min(mainWidth, Math.max(CAPTURE_REGION_STEP, roundUp(rect[2], CAPTURE_REGION_STEP)));
        int height = Math.min(mainHeight, Math.max(CAPTURE_REGION_STEP, roundUp(rect[3], CAPTURE_REGION_STEP)));
        if (current != null && current.width >= width && current.height >= height
                && current.width <= mainWidth && current.height <= mainHeight
                && (long) current.width * current.height <= 4L * width * height) {
            width = current.width;
            height = current.height;
        }
        int x = Math.max(0, Math.min(rect[0], mainWidth - width));
        int y = Math.max(0, Math.min(rect[1], mainHeight - height));
        return new int[] {x, y, width, height};
    }

    private static int roundUp(int value, int step) {
        return (value + step - 1) / step * step;
    }

    private TextureTarget getOrCreate(String key, int width, int height) {
        TextureTarget target = this.targets.get(key);
        if (target == null) {
            target = new TextureTarget(width, height, true, Minecraft.ON_OSX);
            this.targets.put(key, target);
        } else if (target.width != width || target.height != height) {
            target.resize(width, height, Minecraft.ON_OSX);
        }
        return target;
    }

    private static Capture invalid(Mode mode, String key, int frameId, String reason) {
        return new Capture(mode, key, null, frameId, "invalid " + reason);
    }

    private static int[] viewport() {
        int[] viewport = new int[4];
        GL11.glGetIntegerv(GL11.GL_VIEWPORT, viewport);
        return viewport;
    }

    private static boolean[] colorMask() {
        ByteBuffer buffer = BufferUtils.createByteBuffer(4);
        GL11.glGetBooleanv(GL11.GL_COLOR_WRITEMASK, buffer);
        return new boolean[] {
                buffer.get(0) != 0,
                buffer.get(1) != 0,
                buffer.get(2) != 0,
                buffer.get(3) != 0
        };
    }

    private static void setEnabled(int cap, boolean enabled) {
        if (enabled) {
            GL11.glEnable(cap);
        } else {
            GL11.glDisable(cap);
        }
    }

    private static String drainGlErrors() {
        StringBuilder errors = new StringBuilder();
        for (int i = 0; i < 8; i++) {
            int error = GL11.glGetError();
            if (error == GL11.GL_NO_ERROR) {
                break;
            }
            if (!errors.isEmpty()) {
                errors.append(',');
            }
            errors.append(error);
        }
        return errors.isEmpty() ? "none" : errors.toString();
    }
}
