package com.skyeshade.skyesight.client.transition;

import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.skyeshade.skyesight.api.RegisteredPortalView;
import com.skyeshade.skyesight.api.SkyesightPortalApi;
import com.skyeshade.skyesight.api.SkyesightTransition;
import com.skyeshade.skyesight.client.portal.PortalDirectStencilRenderer;
import com.skyeshade.skyesight.client.render.*;
import com.skyeshade.skyesight.client.view.SkyesightInternalCamera;
import com.skyeshade.skyesight.client.world.SkyesightVisualWorldManager;
import com.skyeshade.skyesight.mixin.client.GameRendererSetupInvoker;
import com.skyeshade.skyesight.mixin.client.GameRendererStateAccessor;
import com.skyeshade.skyesight.portal.PortalTraversalMath;
import com.skyeshade.skyesight.Skyesight;
import net.minecraft.client.gui.screens.ReceivingLevelScreen;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.Util;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.CollisionGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL30;

import java.util.function.BooleanSupplier;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/** Bounded secondary-scene presentation; never promotes a level or transfers chunk ownership. */
public final class SecondaryTransition implements SkyesightTransition {
    private static SecondaryTransition active;
    private static SecondaryTransition successor;
    private static boolean capturing;
    private final ResourceLocation viewId;
    private final ResourceKey<Level> source;
    private final BooleanSupplier validView;
    private final Object connection;
    private Status status = Status.PREPARING;
    private Destination destination;
    // Gameplay arrival validation is player-eye based, independently of F5 camera offset.
    private Vec3 expectedArrivalEye;
    private TextureTarget image;
    private long deadline = Util.getMillis() + 10_000;
    private boolean authoritative, renderedDestination;
    private boolean awaitingDestinationPosition;
    private long presentationStarted;
    private boolean live;
    private SecondarySceneFrame retainedScene;
    private final Map<Object, Runnable> deferredCloses = new IdentityHashMap<>();
    private RegisteredPortalView portal;
    private long lastPresentNanos;
    private double worstFrameMs;
    private int liveFrames;
    private static long frameStart;
    private static long previousFrameStart, frameInterval;
    private static double normalFrameNanos = 16_666_667;
    private final double stableFrameBudget = Math.max(16_666_667, normalFrameNanos * 1.5);
    private static boolean presentedThisFrame;
    private boolean chunksReported;
    private ReceivingLevelScreen suppressedLoadingScreen;
    private final Map<Long, LevelChunk> collisionChunks = new HashMap<>();
    private Set<BlockPos> visibleTerrain = Set.of();
    private int coverageReadyFrames;
    private boolean physicalFrameObserved;
    private boolean validatePhysicalPortals;
    private Set<BlockPos> previousPhysicalCoverage = Set.of();
    private int lastMissingCoverage = -1;
    /**
     * Minimum interval between speculative warm re-renders, defaulting to one client tick: the
     * granularity at which the destination world can actually change. Overridable so the cost of the
     * bound can be measured against no bound at all on the same build; 0 refreshes every frame.
     */
    private static long warmRefreshMs = Long.getLong("skyesight.warmRefreshMs", 50);
    private Vec3 warmPosition;
    private Quaternionf warmRotation;
    private long warmCapturedAt;
    public static CollisionGetter collisionView(Level level, Entity entity) {
        var t = active;
        var mc = Minecraft.getInstance();
        if (t == null || !t.presenting() || !t.live || !t.authoritative || entity != mc.player
                || level != mc.level || !level.dimension().equals(t.destination.dimension()) || t.collisionChunks.isEmpty()) return level;
        return new SecondaryCollisionView(mc.level, t.collisionChunks);
    }
    public static void frameStarted() {
        frameStart = System.nanoTime();
        frameInterval = previousFrameStart == 0 ? 0 : frameStart - previousFrameStart;
        previousFrameStart = frameStart;
        if (frameInterval > 0 && frameInterval < 2_000_000_000L) synchronized (FRAMES) {
            FRAMES.addLast(frameInterval / 1_000_000.0);
            while (FRAMES.size() > FRAME_LIMIT) FRAMES.removeFirst();
        }
        if ((active == null || !active.presenting()) && frameInterval > 0 && frameInterval < 250_000_000)
            normalFrameNanos += (frameInterval - normalFrameNanos) * .05;
        presentedThisFrame = false;
        if (active != null) {
            if (!active.physicalFrameObserved) active.coverageReadyFrames = 0;
            active.physicalFrameObserved = false;
            active.renderedDestination = false;
        }
    }
    public static boolean shouldRenderPhysical() {
        var t = active;
        if (t == null || !t.presenting() || !t.live) return true;
        if (t.expired() || !t.validView.getAsBoolean()) {
            if (active == t) t.finish(Status.FALLBACK);
            return true;
        }
        var mc = Minecraft.getInstance();
        if (!t.authoritative || mc.player == null || mc.level == null || !mc.level.dimension().equals(t.destination.dimension())) return false;
        var center = mc.player.chunkPosition();
        for (int x = -1; x <= 1; x++) for (int z = -1; z <= 1; z++)
            if (SecondaryCollisionView.received(mc.level, center.x + x, center.z + z) == null) return false;
        return true;
    }
    /** One lifecycle moment of a crossing. Kept in a small ring so dev tooling can read the timeline. */
    public record TraceEntry(String event, long millis, String level, String viewId, String status) {}

    private static final java.util.ArrayDeque<TraceEntry> TRACE = new java.util.ArrayDeque<>();
    private static final int TRACE_LIMIT = 128;

    /**
     * Cost of one secondary-scene render, split by phase, tagged WARM (re-captured while the crossing is
     * only prepared, so the image is not on screen) or LIVE (blitted this frame).
     * <p>
     * The distinction matters: a LIVE render has to track the camera and is inherently per-frame, whereas a
     * WARM render is speculative, so the two must be judged against different budgets rather than pooled.
     * {@code poseMoved} says whether this render could even produce a different image than the previous one.
     */
    public record RenderProfile(String mode, long millisAt, double totalMs, double targetMs, double cameraMs,
            double backgroundMs, double contentsMs, double portalMs, double opaqueMs, double coverageMs,
            boolean poseMoved) {}

    private static final java.util.ArrayDeque<RenderProfile> PROFILES = new java.util.ArrayDeque<>();
    private static final int PROFILE_LIMIT = 512;
    // Per mode: WARM and LIVE renders interleave during a crossing, and a shared previous pose would
    // report both as moving simply because they alternate between two different poses.
    private static final Vec3[] lastRenderPosition = new Vec3[2];
    private static final Quaternionf[] lastRenderRotation = new Quaternionf[2];

    public static List<RenderProfile> profileLog() {
        synchronized (PROFILES) { return List.copyOf(PROFILES); }
    }

    public static void clearProfile() {
        synchronized (PROFILES) { PROFILES.clear(); }
        synchronized (FRAMES) { FRAMES.clear(); }
    }

    /** Wall-clock interval between client frames, so presentation cost can be read against frame cost. */
    private static final java.util.ArrayDeque<Double> FRAMES = new java.util.ArrayDeque<>();
    private static final int FRAME_LIMIT = 2048;

    public static List<Double> frameLog() {
        synchronized (FRAMES) { return List.copyOf(FRAMES); }
    }

    /**
     * Records a lifecycle moment. Recording is unconditional and bounded because the timeline is only
     * useful if it is already there when a bad crossing is noticed; the log line stays behind the flag so
     * normal runs are not spammed.
     */
    public static void trace(String event) {
        trace(event, active);
    }

    private static void trace(String event, SecondaryTransition t) {
        var mc = Minecraft.getInstance();
        var entry = new TraceEntry(event, Util.getMillis(),
                mc.level == null ? null : mc.level.dimension().location().toString(),
                t == null ? null : t.viewId.toString(),
                t == null ? null : t.status.name());
        synchronized (TRACE) {
            TRACE.addLast(entry);
            while (TRACE.size() > TRACE_LIMIT) TRACE.removeFirst();
        }
        if (Boolean.getBoolean("skyesight.debugTraversal"))
            Skyesight.LOGGER.info("[LiveTimeline] event={} time={} level={} view={} status={}",
                    event, entry.millis(), entry.level(), entry.viewId(), entry.status());
    }

    public static long warmRefreshMs() { return warmRefreshMs; }

    public static void warmRefreshMs(long millis) { warmRefreshMs = Math.max(0, millis); }

    public static List<TraceEntry> traceLog() {
        synchronized (TRACE) { return List.copyOf(TRACE); }
    }

    public static void clearTrace() {
        synchronized (TRACE) { TRACE.clear(); }
    }

    /**
     * Read-only view of the handoff state machine, so the distinction between "chunks delivered" and
     * "the physical renderer can actually draw this frame" is observable from outside the game.
     */
    public record Snapshot(boolean present, String viewId, String status, boolean live, boolean authoritative,
                           boolean awaitingDestinationPosition, boolean renderedDestination,
                           boolean validatePhysicalPortals, int coverageReadyFrames, int missingCoverage,
                           int visibleTerrainSections, int collisionChunks, int liveFrames, double worstFrameMs,
                           long presentationAgeMs, long deadlineInMs, String sourceDimension,
                           String destinationDimension, String successorViewId, String successorStatus,
                           double normalFrameMs, double lastFrameIntervalMs, boolean concealingLoadingScreen) {}

    public static Snapshot snapshot() {
        var t = active;
        if (t == null) return new Snapshot(false, null, null, false, false, false, false, false,
                0, -1, 0, 0, 0, 0, 0, 0, null, null,
                successor == null ? null : successor.viewId.toString(),
                successor == null ? null : successor.status.name(),
                normalFrameNanos / 1_000_000.0, frameInterval / 1_000_000.0, false);
        return new Snapshot(true, t.viewId.toString(), t.status.name(), t.live, t.authoritative,
                t.awaitingDestinationPosition, t.renderedDestination, t.validatePhysicalPortals,
                t.coverageReadyFrames, t.lastMissingCoverage, t.visibleTerrain.size(), t.collisionChunks.size(),
                t.liveFrames, t.worstFrameMs,
                t.presentationStarted == 0 ? 0 : Util.getMillis() - t.presentationStarted,
                t.deadline - Util.getMillis(),
                t.source == null ? null : t.source.location().toString(),
                t.destination == null ? null : t.destination.dimension().location().toString(),
                successor == null ? null : successor.viewId.toString(),
                successor == null ? null : successor.status.name(),
                normalFrameNanos / 1_000_000.0, frameInterval / 1_000_000.0, concealsLoadingScreen());
    }
    public static void tickRetained() {
        var t = active;
        var scene = t == null ? null : t.retainedScene;
        if (t != null && t.presenting() && t.live && scene != null && !Minecraft.getInstance().isPaused()) {
            var world = scene.visualWorld();
            if (world != null && !world.isClosed()
                    && SkyesightVisualWorldManager.get(t.viewId) != world) world.tick(t.viewId);
        }
    }

    public static boolean renderingPrimaryPresentation() { return capturing && active != null && active.live && active.presenting(); }
    public static boolean warmingPhysicalTerrain() {
        var t = active;
        return t != null && t.presenting() && t.live && !capturing && !t.validatePhysicalPortals;
    }
    private boolean presenting() { return status == Status.PRESENTING || status == Status.PREDICTING; }
    public static boolean deferClose(Object resource, Runnable close) {
        var t = active;
        if (t == null || !t.presenting() || !t.live || t.retainedScene == null) return false;
        var world = t.retainedScene.visualWorld();
        if (resource != t.retainedScene.context() && resource != world
                && (world == null || resource != world.particles())) return false;
        t.deferredCloses.put(resource, close);
        return true;
    }
    /** A region window may leave the physical dimension while its scene still owns presentation. */
    public static boolean retainsView(ResourceLocation id) {
        return active!=null && active.viewId.equals(id) && active.presenting();
    }
    public static boolean concealsLoadingScreen() {
        return active != null && active.status == Status.PRESENTING && active.live && active.retainedScene != null
                && active.image != null && active.validView.getAsBoolean() && !active.expired();
    }
    public static boolean suppressLoadingScreen(ReceivingLevelScreen screen) {
        if (!concealsLoadingScreen()) return false;
        active.suppressedLoadingScreen = screen;
        return true;
    }
    @Override public boolean beginLive() {
        RenderSystem.assertOnRenderThread();
        if (status == Status.PREDICTING) {
            if (expired() || !validView.getAsBoolean()) {
                if (active == this) finish(Status.FALLBACK);
                return false;
            }
            status = Status.PRESENTING; deadline = Util.getMillis() + 10_000;
            trace("beginLiveFromPrediction");
            return true;
        }
        live = true;
        return begin();
    }
    @Override public boolean predictCrossing() {
        live = true;
        if (!begin()) return false;
        status = Status.PREDICTING;
        deadline = Util.getMillis() + 750;
        trace("predictCrossing");
        return true;
    }

    private SecondaryTransition(ResourceLocation id, BooleanSupplier validView) {
        var mc = Minecraft.getInstance();
        this.viewId = Objects.requireNonNull(id);
        this.validView = validView;
        this.source = mc.level == null ? null : mc.level.dimension();
        this.connection = mc.getConnection();
        this.portal = SkyesightPortalApi.getPortal(id.toString());
    }
    public static SkyesightTransition prepare(ResourceLocation id, BooleanSupplier validView) {
        RenderSystem.assertOnRenderThread();
        boolean retainPresentation = canPrepareSuccessor();
        if (successor != null) successor.close();
        if (active != null && !retainPresentation) active.close();
        var prepared = new SecondaryTransition(id, validView);
        if (retainPresentation) successor = prepared;
        else active = prepared;
        if (prepared.source == null || !validView.getAsBoolean()) prepared.finish(Status.FALLBACK);
        trace(retainPresentation ? "prepareSuccessor:" + id : "prepare:" + id);
        return prepared;
    }
    public static boolean canPrepareSuccessor() {
        return active != null && active.presenting() && active.authoritative && !active.awaitingDestinationPosition;
    }
    public static boolean preparingSuccessor() { return successor != null && successor.status == Status.PREPARING; }
    public static void closeAll() {
        if (successor != null) successor.close();
        if (active != null) active.close();
    }
    /** Explicit deletion overrides presentation retention, including an unselected predecessor. */
    public static void invalidate(ResourceLocation id) {
        if (successor != null && successor.viewId.equals(id)) successor.close();
        if (active != null && active.viewId.equals(id)) active.close();
    }
    @Override public Status status() { return status; }
    @Override public Destination destination() { return destination; }
    @Override public boolean begin() {
        RenderSystem.assertOnRenderThread();
        if (status != Status.READY || expired()) return false;
        var mc = Minecraft.getInstance();
        if (!validView.getAsBoolean() || mc.level == null || !mc.level.dimension().equals(source)) {
            finish(Status.FALLBACK); return false;
        }
        if (live && portal != null && mc.player != null) {
            // Walking backwards can leave the aperture outside the frustum, so its last captured
            // camera may be several blocks old. The warmed scene is still valid; refresh its pose.
            var camera = ((GameRendererStateAccessor) mc.gameRenderer).skyesight$getMainCameraField();
            var rotation = PortalTraversalMath.rotation(portal.source().rotation(), portal.target().rotation());
            expectedArrivalEye = PortalTraversalMath.position(portal.source(), portal.target(), mc.player.getEyePosition());
            destination = new Destination(portal.target().dimension(),
                    PortalTraversalMath.position(portal.source(), portal.target(), camera.getPosition()),
                    rotation.mul(new Quaternionf(camera.rotation())), destination.projection());
        }
        if (active != this) {
            if (active != null) active.finish(Status.COMPLETE);
            active = this;
            if (successor == this) successor = null;
        }
        status = Status.PRESENTING;
        if (live && retainedScene != null) {
            var center = new ChunkPos(BlockPos.containing(destination.eyePosition()));
            for (int x = -1; x <= 1; x++) for (int z = -1; z <= 1; z++) {
                var chunk = SecondaryCollisionView.received(retainedScene.level(), center.x + x, center.z + z);
                if (chunk != null) collisionChunks.put(chunk.getPos().toLong(), chunk);
            }
        }
        presentationStarted = Util.getMillis();
        deadline = Util.getMillis() + 10_000; // Failure bound, never a completion criterion.
        trace(live ? "beginLivePresentation" : "beginPresentation");
        Skyesight.LOGGER.debug("Transition begin view={} eye={} rotation={} projection={}", viewId,
                destination.eyePosition(), destination.rotation(), destination.projection());
        return true;
    }
    @Override public void close() {
        RenderSystem.assertOnRenderThread();
        if (status == Status.PREPARING || status == Status.READY || presenting()) finish(Status.CANCELLED);
    }
    private void finish(Status result) {
        trace("finish:" + result);
        if (presentationStarted != 0 && Boolean.getBoolean("skyesight.debugTraversal"))
            Skyesight.LOGGER.info("[Traversal] handoff={} durationMs={} view={}", result, Util.getMillis() - presentationStarted, viewId);
        status = result;
        if (image != null) { image.destroyBuffers(); image = null; }
        if (active == this) active = null;
        if (successor == this) successor = null;
        retainedScene = null;
        collisionChunks.clear();
        visibleTerrain = Set.of();
        previousPhysicalCoverage = Set.of();
        var releases = List.copyOf(deferredCloses.values()); deferredCloses.clear();
        for (var release : releases) {
            try { release.run(); }
            catch (RuntimeException failure) { Skyesight.LOGGER.warn("Unable to release transition resource view={}", viewId, failure); }
        }
        var mc = Minecraft.getInstance();
        if (result != Status.COMPLETE && suppressedLoadingScreen != null && mc.screen == null
                && mc.getConnection() == connection && mc.level != null) mc.setScreen(suppressedLoadingScreen);
        suppressedLoadingScreen = null;
        if (presentationStarted != 0 && Boolean.getBoolean("skyesight.debugTraversal"))
            Skyesight.LOGGER.info("[LiveTransition] result={} liveFrames={} worstPresentationIntervalMs={}", result, liveFrames, worstFrameMs);
    }
    private boolean expired() {
        if (Util.getMillis() > deadline || Minecraft.getInstance().getConnection() != connection) {
            finish(Status.FALLBACK);
            return true;
        }
        return false;
    }

    /** A prepared reverse view can become ready before its aperture enters the frustum. */
    public static void captureStandby(SecondarySceneFrame scene) {
        // Bootstrap a newly selected reverse transition without waiting for stencil visibility.
        // Once a real portal frame is ready, never overwrite its pose with the standby pose.
        if (successor != null && successor.status == Status.PREPARING
                || active != null && active.status == Status.PREPARING) capture(scene);
    }
    /** Called only after the selected shared scene has successfully rendered. */
    public static void capture(SecondarySceneFrame original) {
        var transition = successor != null && successor.viewId.equals(original.viewId()) ? successor : active;
        if (capturing || transition == null || (transition.status != Status.PREPARING && transition.status != Status.READY)
                || !transition.viewId.equals(original.viewId()) || transition.expired()) return;
        var mc = Minecraft.getInstance();
        var center = new ChunkPos(BlockPos.containing(original.view().camera().getPosition()));
        if (!transition.validView.getAsBoolean() || !original.options().terrain()
                || SecondaryCollisionView.received(original.level(), center.x, center.z) == null) return;
        for(int x=-1;x<=1;x++) for(int z=-1;z<=1;z++)
            if(SecondaryCollisionView.received(original.level(),center.x+x,center.z+z)==null) return;
        if ((original.visualWorld() != null ? original.visualWorld().visibleChunkCount() == 0
                : !SecondarySodiumTerrainPass.hasRenderedTerrain(original.context(), original.level()))
                && !emptyRegionView(original.viewId(), original.level(), original.view().camera(), original.view().frustum())) return;
        transition.retainedScene = original;
        var position = original.view().camera().getPosition();
        var rotation = new Quaternionf(original.view().camera().rotation());
        // A warm capture is speculative: the image is not on screen until a crossing begins, and a
        // standing player's capture pose does not move at all, so re-rendering it on every frame redraws
        // the whole destination scene to produce a bit-identical image. Refresh it only when it could
        // differ. Retaining the scene reference itself stays unconditional, so the live path always
        // renders from the newest frame regardless of when the image was last refreshed.
        if (transition.status == Status.READY && !transition.warmRefreshDue(position, rotation)) {
            transition.deadline = Util.getMillis() + 10_000;
            return;
        }
        transition.warmPosition = position;
        transition.warmRotation = rotation;
        transition.warmCapturedAt = Util.getMillis();
        render(transition, original, position, rotation, original.partialTick());
    }

    /**
     * Whether the warm image could have changed since it was last taken.
     * <p>
     * Any pose change forces a refresh immediately. Otherwise the bound is one client tick, which is the
     * granularity at which the destination world itself can change: block updates, sky and weather, and
     * entity positions all advance on ticks, so an image at most one tick old cannot show anything the
     * world did not contain. Sub-tick interpolation is not preserved, which is invisible here because a
     * live crossing re-renders from the physical camera on every presented frame anyway, and a non-live
     * concealment blits a single still frame over a loading screen.
     */
    private boolean warmRefreshDue(Vec3 position, Quaternionf rotation) {
        if (warmPosition == null || warmRotation == null) return true;
        if (Util.getMillis() - warmCapturedAt >= warmRefreshMs) return true;
        // Exact pose equality would defeat the tick bound entirely while the camera moves, which is
        // precisely when the saving is worth having. The bound used instead is half a block and two
        // degrees: comfortably inside the two blocks and five degrees that afterWorldFrame already
        // accepts between a blitted warm image and the physical camera behind it, so a warm image held
        // for up to a tick can never be further from the truth than the handoff itself tolerates.
        return warmPosition.distanceToSqr(position) > .25
                || Math.abs(rotation.dot(warmRotation)) < Math.cos(Math.toRadians(2) / 2);
    }

    /** Looking up through a horizontal region can legitimately contain only sky. Prove that
     * received terrain in the bounded view is empty, rather than mistaking missing meshes for sky. */
    private static boolean emptyRegionView(ResourceLocation id, net.minecraft.client.multiplayer.ClientLevel level,
            net.minecraft.client.Camera camera, net.minecraft.client.renderer.culling.Frustum frustum) {
        var region = com.skyeshade.skyesight.client.portal.PortalRegionClient.definition(id);
        if (region == null) return false;
        var center = new ChunkPos(BlockPos.containing(camera.getPosition()));
        int radius = Math.min(1, region.renderRadiusChunks());
        for (int x = center.x-radius; x <= center.x+radius; x++) for (int z = center.z-radius; z <= center.z+radius; z++) {
            if (!frustum.isVisible(new AABB(x*16.0, level.getMinBuildHeight(), z*16.0,
                    x*16.0+16, level.getMaxBuildHeight(), z*16.0+16))) continue;
            var chunk = SecondaryCollisionView.received(level, x, z);
            if (chunk == null) return false;
            for (int i=0; i<chunk.getSections().length; i++) {
                if (chunk.getSection(i).hasOnlyAir()) continue;
                int y=level.getSectionYFromSectionIndex(i)*16;
                if (frustum.isVisible(new AABB(x*16.0,y,z*16.0,x*16.0+16,y+16,z*16.0+16))) return false;
            }
        }
        return true;
    }

    private static void render(SecondaryTransition transition, SecondarySceneFrame original,
            Vec3 position, Quaternionf rotation, float partialTick) {
        var mc = Minecraft.getInstance();
        // Phase timing, read only by dev tooling. Seven nanoTime calls around a whole scene render is
        // far below the noise floor of what they measure, so leaving it unconditional costs less than
        // the risk of profiling a build that behaves differently from the one that ships.
        boolean presenting = transition.presenting();
        int mode = presenting ? 1 : 0;
        boolean poseMoved = lastRenderPosition[mode] == null || lastRenderRotation[mode] == null
                || lastRenderPosition[mode].distanceToSqr(position) > 1.0e-8
                || Math.abs(new Quaternionf(rotation).dot(lastRenderRotation[mode])) < 0.99999;
        lastRenderPosition[mode] = position;
        lastRenderRotation[mode] = new Quaternionf(rotation);
        long profileStart = System.nanoTime();
        long[] marks = new long[7];
        var saved = SecondarySceneOutputState.capture();
        capturing = true;
        try {
            int width = mc.getWindow().getWidth(), height = mc.getWindow().getHeight();
            if (transition.image == null) {
                transition.image = new TextureTarget(width, height, true, Minecraft.ON_OSX);
                if (transition.portal != null) transition.image.enableStencil();
            }
            else if (transition.image.width != width || transition.image.height != height) transition.image.resize(width, height, Minecraft.ON_OSX);
            transition.image.bindWrite(true);
            RenderSystem.disableScissor();
            GL11.glDisable(GL11.GL_STENCIL_TEST);
            marks[0] = System.nanoTime();
            var camera = new SkyesightInternalCamera();
            var perspective = mc.options.getCameraType();
            camera.minecraftCamera().setup(original.level(), mc.getCameraEntity(), !perspective.isFirstPerson(), perspective.isMirrored(), partialTick);
            camera.setPosition(position);
            camera.setRotation(rotation);
            // Handoff takes over the player's viewport, including its FOV/aspect and bob phase.
            // A CCTV feed's custom FOV must not become a one-frame zoom before the physical view.
            var physicalCamera = ((GameRendererStateAccessor) mc.gameRenderer).skyesight$getMainCameraField();
            var setup = (GameRendererSetupInvoker) mc.gameRenderer;
            var projection = mc.gameRenderer.getProjectionMatrix(setup.skyesight$getFov(physicalCamera, partialTick, true));
            var bob = new PoseStack();
            setup.skyesight$bobHurt(bob, partialTick);
            if (mc.options.bobView().get()) setup.skyesight$bobView(bob, partialTick);
            projection.mul(bob.last().pose()); // Deliberately no exit oblique clipping.
            var model = new Matrix4f().rotation(new Quaternionf(rotation).conjugate());
            var frame = new SecondaryViewFrame(camera.minecraftCamera(), transition.image, width, height,
                    projection, model, projection, SkyesightFrustumFactory.create(camera.minecraftCamera(), model, projection));
            var policy = original.options();
            int radius = PlayerPerspectiveViews.radius(original.viewId(), policy.terrainRadius());
            var options = new SecondarySceneOptions(radius, policy.entityRadius(), policy.blockEntityRadius(),
                    policy.terrain(), policy.translucent(), policy.blockEntities(), policy.entities(), policy.particles());
            frame.diagnostics().setRenderToCurrentTarget(true);
            frame.diagnostics().setCameraView(true);
            frame.diagnostics().setRenderTerrain(original.options().terrain());
            frame.diagnostics().setRenderTranslucent(original.options().translucent());
            frame.diagnostics().setEntityWatchRegionId(original.viewId());
            if (transition.portal != null) frame.diagnostics().setPortalInstanceId(original.viewId().toString());
            frame.diagnostics().setTerrainChunkRadius(radius);
            frame.diagnostics().setPortalOwnedRenderRadiusChunks(PlayerPerspectiveViews.radius(original.viewId(), original.view().diagnostics().portalOwnedRenderRadiusChunks()));
            frame.diagnostics().setSameDimPlayerLoadedReuseRadiusChunks(original.view().diagnostics().sameDimPlayerLoadedReuseRadiusChunks());
            frame.diagnostics().setReusePlayerLoadedChunksForSameDim(original.view().diagnostics().reusePlayerLoadedChunksForSameDim());
            var scene = new SecondarySceneFrame(original.viewId(), original.level(), original.visualWorld(), frame,
                    original.context(), partialTick, transition.image, () -> {}, options);
            marks[1] = System.nanoTime();
            SecondarySceneEnvironmentRenderer.renderBackground(scene, original.context().clouds());
            marks[2] = System.nanoTime();
            if (!SecondarySceneRenderer.renderContents(scene)) {
                transition.finish(Status.FALLBACK); return;
            }
            if (transition.live && transition.presenting())
                renderBehindSeam(transition, original, position, rotation, projection, partialTick, width, height);
            marks[3] = System.nanoTime();
            if (transition.portal != null && transition.presenting() && transition.authoritative)
                PortalDirectStencilRenderer.renderPrimaryPresentation(scene);
            marks[4] = System.nanoTime();
            SkyesightCameraOutput.makeOpaque(transition.image);
            marks[5] = System.nanoTime();
            if (transition.live) transition.visibleTerrain = SecondaryTerrainCoverage.visible(scene);
            marks[6] = System.nanoTime();
            transition.destination = new Destination(original.level().dimension(), camera.position(), camera.rotation(), projection);
            if (!transition.presenting()) {
                // The warm scene is re-captured every frame while READY; only the edge is a lifecycle
                // moment worth recording, otherwise the trace ring holds nothing else.
                boolean first = transition.status != Status.READY;
                transition.status = Status.READY; transition.deadline = Util.getMillis() + 10_000;
                if (first) trace("destinationSceneReady:" + transition.viewId);
            }
        } catch (RuntimeException failure) {
            transition.finish(Status.FALLBACK);
            Skyesight.LOGGER.warn("Unable to prepare transition view={}", transition.viewId, failure);
        } finally {
            capturing = false;
            saved.restore();
            long end = System.nanoTime();
            double[] phase = new double[7];
            long previous = profileStart;
            for (int i = 0; i < marks.length; i++) {
                // An unreached mark means the render bailed out early; charge that phase nothing.
                long mark = marks[i] == 0 ? previous : marks[i];
                phase[i] = (mark - previous) / 1_000_000.0;
                previous = mark;
            }
            synchronized (PROFILES) {
                PROFILES.addLast(new RenderProfile(presenting ? "LIVE" : "WARM", Util.getMillis(),
                        (end - profileStart) / 1_000_000.0, phase[0], phase[1], phase[2], phase[3],
                        phase[4], phase[5], phase[6], poseMoved));
                while (PROFILES.size() > PROFILE_LIMIT) PROFILES.removeFirst();
            }
        }
    }

    /** +1 when the level lies wholly above this horizontal endpoint plane, -1 when wholly below, else 0. */
    private static int stackedSide(com.skyeshade.skyesight.api.PortalEndpoint endpoint, Level level) {
        if (Math.abs(PortalTraversalMath.normal(endpoint).y) < 1 - 1e-6) return 0;
        if (Math.abs(endpoint.center().y - level.getMinBuildHeight()) < 1e-6) return 1;
        if (Math.abs(endpoint.center().y - level.getMaxBuildHeight()) < 1e-6) return -1;
        return 0;
    }

    /**
     * Draws the world on the other side of a stacked seam into the live image.
     * <p>
     * The live scene is the destination alone until the aperture pass can run, and that pass needs the
     * authoritative player and an eye already past the plane. Neither holds for the frames that matter
     * most. A predicted crossing presents before the server answers, and the server's answer is decided on
     * tick positions, so it routinely lands while the interpolated eye is still short of the plane. In
     * both cases a player looking back the way they came saw the destination's empty side: a black frame
     * on every upward crossing.
     * <p>
     * Where the seam is the build limit of both dimensions, each world lies wholly on its own side of the
     * plane, so nothing needs clipping: the departed world is drawn from the same eye into the same depth
     * buffer and the two halves meet at the seam, whichever side the eye is on.
     */
    private static void renderBehindSeam(SecondaryTransition t, SecondarySceneFrame front, Vec3 position,
            Quaternionf rotation, Matrix4f projection, float partialTick, int width, int height) {
        if (t.portal == null) return;
        int frontSide = stackedSide(t.portal.target(), front.level());
        if (frontSide == 0) return;
        // Once the eye has authoritatively arrived, the ordinary aperture pass owns the far side.
        if (t.authoritative && (position.y - t.portal.target().center().y) * frontSide >= 0) return;
        RegisteredPortalView back = null;
        for (var candidate : SkyesightPortalApi.getAllPortals())
            if (!candidate.id().equals(t.viewId) && Objects.equals(candidate.groupId(), t.portal.groupId())
                    && candidate.source().dimension().equals(t.portal.target().dimension())
                    && candidate.target().dimension().equals(t.portal.source().dimension())) { back = candidate; break; }
        if (back == null) return;
        var world = SkyesightVisualWorldManager.get(back.id());
        if (world == null || world.isClosed() || !world.environmentReady()
                || stackedSide(back.target(), world.level()) != -frontSide) return;
        var mc = Minecraft.getInstance();
        var camera = new SkyesightInternalCamera();
        var perspective = mc.options.getCameraType();
        camera.minecraftCamera().setup(world.level(), mc.getCameraEntity(), !perspective.isFirstPerson(), perspective.isMirrored(), partialTick);
        camera.setPosition(PortalTraversalMath.position(back.source(), back.target(), position));
        var turned = PortalTraversalMath.rotation(back.source().rotation(), back.target().rotation()).mul(new Quaternionf(rotation));
        camera.setRotation(turned);
        var model = new Matrix4f().rotation(new Quaternionf(turned).conjugate());
        var frame = new SecondaryViewFrame(camera.minecraftCamera(), t.image, width, height,
                projection, model, projection, SkyesightFrustumFactory.create(camera.minecraftCamera(), model, projection));
        var settings = back.renderSettings();
        var region = com.skyeshade.skyesight.client.portal.PortalRegionClient.definition(back.id());
        int radius = region == null ? settings.terrainChunkRadius() : region.renderRadiusChunks();
        frame.diagnostics().setRenderToCurrentTarget(true);
        frame.diagnostics().setCameraView(true);
        frame.diagnostics().setRenderTerrain(settings.renderTerrain());
        frame.diagnostics().setRenderTranslucent(settings.renderTranslucent());
        frame.diagnostics().setEntityWatchRegionId(back.id());
        frame.diagnostics().setTerrainChunkRadius(radius);
        var options = new SecondarySceneOptions(radius, settings.entityChunkRadius(), settings.blockEntityChunkRadius(),
                settings.renderTerrain(), settings.renderTranslucent(), settings.renderBlockEntities(),
                settings.renderEntities(), settings.renderParticles());
        SecondarySceneRenderer.renderContents(new SecondarySceneFrame(back.id(), world.level(), world, frame,
                PortalDirectStencilRenderer.viewContext(back), partialTick, t.image, () -> {}, options));
    }

    public static void incomingDimension(ResourceKey<Level> dimension) {
        trace("incomingDimension");
        if (active != null && active.presenting() && !active.destination.dimension().equals(dimension))
            active.finish(Status.FALLBACK);
        else if (active != null && active.presenting()) active.awaitingDestinationPosition = true;
    }
    public static void authoritativePosition() {
        var t = active;
        var mc = Minecraft.getInstance();
        if (t == null || !t.presenting()) return;
        if (mc.level == null || mc.player == null || !t.destination.dimension().equals(mc.level.dimension())
                || mc.player.getEyePosition().distanceToSqr(t.expectedArrivalEye == null ? t.destination.eyePosition() : t.expectedArrivalEye) > 4) {
            t.finish(Status.FALLBACK);
            return;
        }
        t.authoritative = true;
        t.awaitingDestinationPosition = false;
        trace("authoritativePosition");
    }
    public static void afterWorldFrame() {
        var t = active;
        var mc = Minecraft.getInstance();
        if (t == null || !t.presenting() || !t.authoritative || mc.level == null || mc.player == null
                || !mc.level.dimension().equals(t.destination.dimension())) return;
        // The physical frame is drawn from the same interpolated eye. Until that eye has passed the
        // plane it shows the empty side of the destination, so it cannot take over yet.
        if (TraversalPortalClient.awaitingArrivalEye()) return;
        // Consecutive readiness must be established anew after any failed physical frame.
        int previousReadyFrames = t.coverageReadyFrames;
        t.coverageReadyFrames = 0;
        t.physicalFrameObserved = true;
        var center = mc.player.chunkPosition();
        for (int x = -1; x <= 1; x++) for (int z = -1; z <= 1; z++)
            if (SecondaryCollisionView.received(mc.level, center.x + x, center.z + z) == null) return;
        if (!t.chunksReported) { t.chunksReported = true; trace("requiredChunksObserved"); }
        var camera = mc.gameRenderer.getMainCamera();
        boolean emptyRegion = false;
        if (mc.levelRenderer.countRenderedSections() == 0) {
            var model = new Matrix4f().rotation(new Quaternionf(camera.rotation()).conjugate());
            emptyRegion = emptyRegionView(t.viewId, mc.level, camera,
                    SkyesightFrustumFactory.create(camera, model, t.destination.projection()));
        }
        if (!emptyRegion && !mc.level.isOutsideBuildHeight(mc.player.blockPosition()) && !mc.levelRenderer.isSectionCompiled(mc.player.blockPosition())) return;
        if (!mc.levelRenderer.hasRenderedAllSections()) return;
        if (mc.levelRenderer.countRenderedSections() == 0 && !emptyRegion) return;
        if (!t.live && (camera.getPosition().distanceToSqr(t.destination.eyePosition()) > 4
                || Math.abs(camera.rotation().dot(t.destination.rotation())) < Math.cos(Math.toRadians(5) / 2))) {
            t.finish(Status.FALLBACK); return;
        }
        if (t.live) {
            // An empty compile queue says nothing about chunks not yet delivered or discovered.
            // Retain the complete live scene until meshes covering its current view are ready.
            // The physical graph can legitimately reject buried sections submitted by the
            // sparse visual world. Compare actual draws for graph-visible sections, and
            // require loaded chunks plus consecutive stable coverage before trusting culling.
            var model = new Matrix4f().rotation(new Quaternionf(camera.rotation()).conjugate());
            var frustum = SkyesightFrustumFactory.create(camera, model, t.destination.projection());
            int radius = Math.min(PlayerPerspectiveViews.radius(t.viewId, t.retainedScene.options().terrainRadius()), mc.options.getEffectiveRenderDistance());
            Set physicalVisible, physicalGraph;
            try { physicalVisible = SecondaryTerrainCoverage.physicalDrawn(mc.levelRenderer); physicalGraph = SecondaryTerrainCoverage.physicalVisible(mc.levelRenderer); }
            catch (RuntimeException failure) {
                Skyesight.LOGGER.warn("Unable to verify physical transition coverage view={}", t.viewId, failure);
                t.finish(Status.FALLBACK); return;
            }
            int needed = 0, missing = 0;
            for (var pos : t.visibleTerrain) {
                if (Math.abs((pos.getX() >> 4) - center.x) > radius || Math.abs((pos.getZ() >> 4) - center.z) > radius
                        || !frustum.isVisible(new AABB(pos.getX(), pos.getY(), pos.getZ(),
                                pos.getX() + 16, pos.getY() + 16, pos.getZ() + 16))) continue;
                needed++;
                var chunk = SecondaryCollisionView.received(mc.level, pos.getX() >> 4, pos.getZ() >> 4);
                if (chunk == null || physicalGraph.contains(pos) && !physicalVisible.contains(pos)
                        && !chunk.getSection(chunk.getSectionIndex(pos.getY())).hasOnlyAir()) {
                    missing++;
                }
            }
            if (missing != t.lastMissingCoverage && Boolean.getBoolean("skyesight.debugTraversal"))
                Skyesight.LOGGER.info("[TransitionCoverage] required={} missing={} physicalSections={}", needed, missing, mc.levelRenderer.countRenderedSections());
            t.lastMissingCoverage = missing;
            boolean stableCoverage = true;
            for (var pos : t.previousPhysicalCoverage) {
                // Camera motion may legitimately remove a section from the current view.
                // Only disappearance from a still-visible region is a coverage regression.
                if (physicalGraph.contains(pos) && !physicalVisible.contains(pos)
                        && frustum.isVisible(new AABB(pos.getX(), pos.getY(), pos.getZ(),
                                pos.getX() + 16, pos.getY() + 16, pos.getZ() + 16))) {
                    var chunk = SecondaryCollisionView.received(mc.level, pos.getX() >> 4, pos.getZ() >> 4);
                    if (chunk == null || !chunk.getSection(chunk.getSectionIndex(pos.getY())).hasOnlyAir()) {
                        stableCoverage = false;
                        break;
                    }
                }
            }
            t.previousPhysicalCoverage = physicalVisible;
            boolean stableTiming = frameInterval <= t.stableFrameBudget
                    && System.nanoTime() - frameStart <= t.stableFrameBudget;
            t.coverageReadyFrames = missing == 0 && stableCoverage && stableTiming ? previousReadyFrames + 1 : 0;
            // The second completed frame observes render-list updates following mesh uploads.
            if (t.coverageReadyFrames < 2) return;
            if (!t.validatePhysicalPortals) {
                // Do not initialize reverse portal renderers in a covered near-plane frame.
                // Re-enable normal portal passes and validate two complete frames before exposure.
                t.validatePhysicalPortals = true;
                t.coverageReadyFrames = 0;
                return;
            }
            // Live presentation consumes this same vanilla camera, including F5 offset,
            // front-view rotation, eye-height smoothing and camera collision.
            var expected = ((GameRendererStateAccessor) mc.gameRenderer).skyesight$getMainCameraField();
            if (camera.getPosition().distanceToSqr(expected.getPosition()) > .0025
                    || Math.abs(camera.rotation().dot(expected.rotation())) < Math.cos(Math.toRadians(.5) / 2)) {
                t.coverageReadyFrames = 0;
                return;
            }
        }
        t.renderedDestination = true;
        trace("matchingPhysicalFrame");
    }
    /** Replaces world color before GameRenderer's normal hand and GUI composition. */
    public static void present() {
        if (presentedThisFrame) return;
        var t = active;
        if (t == null || t.status == Status.COMPLETE || t.status == Status.CANCELLED || t.status == Status.FALLBACK || t.expired()) return;
        if (!t.presenting()) return;
        presentedThisFrame = true;
        var mc = Minecraft.getInstance();
        if (mc.level != null && !mc.level.dimension().equals(t.source) && !mc.level.dimension().equals(t.destination.dimension())) {
            t.finish(Status.FALLBACK); return;
        }
        if (mc.screen != null && !(mc.screen instanceof ReceivingLevelScreen)) { t.finish(Status.FALLBACK); return; }
        long now = System.nanoTime();
        if (t.lastPresentNanos != 0) t.worstFrameMs = Math.max(t.worstFrameMs, (now - t.lastPresentNanos) / 1_000_000.0);
        t.lastPresentNanos = now;
        t.worstFrameMs = Math.max(t.worstFrameMs, (now - frameStart) / 1_000_000.0);
        if (t.renderedDestination && mc.screen == null) {
            Skyesight.LOGGER.debug("Transition complete view={} eye={} rotation={}", t.viewId,
                    mc.gameRenderer.getMainCamera().getPosition(), mc.gameRenderer.getMainCamera().rotation());
            t.finish(Status.COMPLETE); return;
        }
        if (t.live && t.retainedScene != null && mc.player != null) {
            if (!t.validView.getAsBoolean() || t.retainedScene.visualWorld() != null && t.retainedScene.visualWorld().isClosed()) {
                t.finish(Status.FALLBACK); return;
            }
            float partialTick = mc.getTimer().getGameTimeDeltaPartialTick(true);
            var camera = ((GameRendererStateAccessor) mc.gameRenderer).skyesight$getMainCameraField();
            var position = camera.getPosition();
            var rotation = new Quaternionf(camera.rotation());
            if (!t.authoritative && t.awaitingDestinationPosition) {
                // Respawn may be processed a frame before the position packet. The new
                // LocalPlayer is at its default spawn, not another source movement sample.
                position = t.destination.eyePosition(); rotation = t.destination.rotation();
            } else if (!t.authoritative && t.portal != null) {
                position = PortalTraversalMath.position(t.portal.source(), t.portal.target(), position);
                rotation = PortalTraversalMath.rotation(t.portal.source().rotation(), t.portal.target().rotation()).mul(rotation);
            } else if (!t.authoritative) {
                position = t.destination.eyePosition(); rotation = t.destination.rotation();
            }
            render(t, t.retainedScene, position, rotation, partialTick);
            if (active != t || t.image == null) return;
            t.liveFrames++;
        }
        int read = GL11.glGetInteger(GL30.GL_READ_FRAMEBUFFER_BINDING);
        int draw = GL11.glGetInteger(GL30.GL_DRAW_FRAMEBUFFER_BINDING);
        boolean scissor = GL11.glIsEnabled(GL11.GL_SCISSOR_TEST);
        try {
            GL11.glDisable(GL11.GL_SCISSOR_TEST);
            GL30.glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, t.image.frameBufferId);
            GL30.glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, mc.getMainRenderTarget().frameBufferId);
            GL30.glBlitFramebuffer(0, 0, t.image.width, t.image.height, 0, 0, mc.getMainRenderTarget().width,
                    mc.getMainRenderTarget().height, GL11.GL_COLOR_BUFFER_BIT, GL11.GL_LINEAR);
        } finally {
            GL30.glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, read);
            GL30.glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, draw);
            if (scissor) GL11.glEnable(GL11.GL_SCISSOR_TEST);
        }
    }
}
