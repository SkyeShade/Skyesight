package com.skyeshade.skyesight.client.render.entity;

import com.mojang.blaze3d.vertex.PoseStack;
import com.skyeshade.skyesight.client.render.slice.EntityClipContext;
import com.skyeshade.skyesight.api.*;
import com.skyeshade.skyesight.client.world.SkyesightVisualWorldManager;
import com.skyeshade.skyesight.mixin.client.EntityRenderDispatcherAccessor;
import com.skyeshade.skyesight.api.internal.PortalTraversalMath;
import com.skyeshade.skyesight.Skyesight;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.chunk.EmptyLevelChunk;
import net.minecraft.world.phys.*;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.joml.*;

import java.util.*;

/**
 * Render-only projection of one authoritative entity through a pair or region with entity splicing on. The
 * part of an entity past an opening's plane is cut out where it really is and drawn coming out of the paired
 * opening instead. No entity pose or level is mutated, and nothing crosses.
 */
@EventBusSubscriber(modid = Skyesight.MODID, value = Dist.CLIENT)
public final class PortalEntitySplicing {
    private static final double SPLICE_REACH = 128;
    /** How far past a one-sided opening's rectangle a spliced entity still shows. */
    private static final double FRONT_ONLY_SLACK = .25;
    private static boolean drawing;

    /**
     * Spatial description of a draw. The entity is the live pose source, not a frozen model snapshot.
     */
    public record Split(Entity entity, PortalSpliceLink portal, Vec3 position, int side) {
        public SkyesightClipPlane sourcePlane() {
            return new SkyesightClipPlane(portal.source().center(), PortalTraversalMath.normal(portal.source()).scale(side));
        }

        public SkyesightClipPlane destinationPlane() {
            return new SkyesightClipPlane(portal.target().center(), PortalTraversalMath.normal(portal.target()).scale(side));
        }

        public Vec3 transformedPosition() {
            return PortalTraversalMath.position(portal.source(), portal.target(), position);
        }

        public Quaternionf transformRotation() {
            return PortalTraversalMath.rotation(portal.source().rotation(), portal.target().rotation());
        }
    }

    public static Vec3 position(Entity e, float tick) {
        return new Vec3(Mth.lerp(tick, e.xOld, e.getX()), Mth.lerp(tick, e.yOld, e.getY()), Mth.lerp(tick, e.zOld, e.getZ()));
    }

    /**
     * Arms, tools, capes and wings extend beyond the collision box. This is only a broad phase; actual
     * vertices are cut against the aperture, never enlarged.
     */
    static AABB featureBounds(Entity e, float tick) {
        Vec3 p = position(e, tick);
        double reach = e instanceof LivingEntity living ? 1.5 * living.getScale() : .25;
        return e.getBoundingBox().move(p.subtract(e.position())).inflate(reach);
    }

    /**
     * The collision box with a little room for swinging arms and capes. One-sided portals decide splicing on
     * this instead of {@link #featureBounds}: their opening sits on a wall, so the generous reach would catch
     * anyone standing beside it whose body brushes the plane.
     */
    static AABB spliceBounds(Entity e, float tick) {
        Vec3 p = position(e, tick);
        double margin = e instanceof LivingEntity living ? .3 * living.getScale() : .1;
        return e.getBoundingBox().move(p.subtract(e.position())).inflate(margin);
    }

    public static Split intersection(Entity e, float tick, PortalSpliceLink link) {
        if (e.isRemoved() || e.isSpectator() || e.isPassenger() || e.isVehicle()) return null;
        Vec3 p = position(e, tick);
        AABB bounds = link.region() == null && link.sidedness() == com.skyeshade.skyesight.api.PortalSidedness.FRONT_ONLY
                ? spliceBounds(e, tick) : featureBounds(e, tick);
        AABB local = map(bounds, v -> PortalTraversalMath.local(link.source(), v));
        if (local.minZ >= -1e-6 || local.maxZ <= 1e-6 || !overlapsAperture(link, local)) return null;
        // Which side an entity belongs to decides which half stays in this world and which is drawn
        // through the portal. A finite aperture is one an entity stands beside, so its position is a good
        // proxy. A region plane is one an entity stands *on*: feet past the plane, body short of it, which
        // makes the feet the wrong side and hides both halves. The eye is the same choice the region
        // collision path already makes for exactly this reason.
        Vec3 owner = link.region() != null ? p.add(0, e.getEyeHeight(), 0) : p;
        int side = PortalTraversalMath.local(link.source(), owner).z >= 0 ? 1 : -1;
        if (!link.sidedness().allows(side)) return null;
        return new Split(e, link, p, side);
    }

    static boolean overlapsAperture(PortalSpliceLink link, AABB local) {
        // A region opening is its strip set, not the endpoint rectangle: that endpoint is only a 64x64
        // stand-in centred on the region origin, so the rectangle fallback would both miss entities far
        // along the plane and invent an opening where the shape has none.
        if (link.region() != null)
            return !link.region().shape().intersecting(local.minX, local.minY, local.maxX, local.maxY).isEmpty();
        var shape = link.aperture();
        double w = link.source().width(), h = link.source().height();
        return shape.rectangles().stream().anyMatch(r -> local.maxX > -w / 2 + r.left() * w
                && local.minX < -w / 2 + r.right() * w && local.maxY > h / 2 - r.bottom() * h
                && local.minY < h / 2 - r.top() * h);
    }

    /**
     * Intercepts world draws within bounded feature reach of a splicing aperture.
     */
    public static boolean source(EntityRenderDispatcher dispatcher, Entity entity, double x, double y, double z,
                                 float yaw, float tick, PoseStack pose, MultiBufferSource output, int light) {
        if (drawing || !PortalSpliceLinks.any() || entity.isRemoved() || dispatcher.camera == null) return false;
        // Inventory/GUI renderers also call the dispatcher. They do not use world-relative coordinates.
        if (position(entity, tick).subtract(dispatcher.camera.getPosition()).distanceToSqr(new Vec3(x, y, z)) > 1e-6)
            return false;
        var renderLevel = ((EntityRenderDispatcherAccessor) dispatcher).skyesight$getLevel();
        if (renderLevel == null) return false;
        for (var link : PortalSpliceLinks.entering(renderLevel.dimension())) {
            var split = intersection(entity, tick, link);
            if (split == null) continue;
            var removedRegions = aperturePlanes(link, -split.side, dispatcher.camera.getPosition(), pose,
                    localBounds(entity, tick, link.source()));
            drawing = true;
            try (var clipped = EntityClipContext.regions(output, removedRegions, false)) {
                dispatcher.render(entity, x, y, z, yaw, tick, pose, clipped.buffers(), light);
            } finally {
                drawing = false;
            }
            return true;
        }
        return false;
    }

    /**
     * Convert a world-space keep-positive plane into the coordinates written by this PoseStack.
     */
    private static Vector4f plane(PortalEndpoint endpoint, int side, Vec3 camera, Matrix4f vertexTransform) {
        Vec3 normal = PortalTraversalMath.normal(endpoint).scale(side);
        return EntityClipContext.vertexPlane(new SkyesightClipPlane(endpoint.center(), normal), ClipSide.POSITIVE, camera, vertexTransform);
    }

    private static Vector4f localPlane(PortalEndpoint endpoint, Vec3 n, double offset, Vec3 camera, Matrix4f pose) {
        Vec3 normal = PortalTraversalMath.rotate(n, endpoint.rotation());
        return new Matrix4f(pose).invert().transpose().transform(new Vector4f((float) normal.x, (float) normal.y, (float) normal.z,
                (float) (normal.dot(camera.subtract(endpoint.center())) + offset)));
    }

    /** One opening: the portal plane plus the four local U/V bounds that close it into a convex region. */
    private static List<Vector4f> opening(PortalEndpoint endpoint, int side, Vec3 eye, PoseStack pose,
                                          double left, double right, double bottom, double top) {
        var vertices = pose.last().pose();
        return List.of(plane(endpoint, side, eye, vertices),
                localPlane(endpoint, new Vec3(1, 0, 0), -left, eye, vertices),
                localPlane(endpoint, new Vec3(-1, 0, 0), right, eye, vertices),
                localPlane(endpoint, new Vec3(0, 1, 0), -bottom, eye, vertices),
                localPlane(endpoint, new Vec3(0, -1, 0), top, eye, vertices));
    }

    /**
     * @param localBounds entity feature bounds in {@code reverse.source()} local coordinates, used to pick
     *                    which region strips can matter; ignored for finite apertures.
     */
    static List<List<Vector4f>> aperturePlanes(PortalSpliceLink reverse, int side, Vec3 camera,
                                               PoseStack pose, AABB localBounds) {
        var endpoint = reverse.source();
        var regions = new ArrayList<List<Vector4f>>();
        if (reverse.region() != null) {
            // Region strips are already expressed in the local U/V of the endpoint, so each strip closes
            // into exactly the same five half-spaces a finite aperture rectangle does. Only the strips this
            // entity can touch are consulted, through the same indexed lookup collision uses, so the cost
            // does not grow with region length.
            if (localBounds == null) return regions;
            for (var strip : reverse.region().shape()
                    .intersecting(localBounds.minX, localBounds.minY, localBounds.maxX, localBounds.maxY))
                regions.add(opening(endpoint, side, camera, pose,
                        strip.minU(), strip.maxU(), strip.minV(), strip.maxV()));
            return regions;
        }
        var shape = reverse.aperture();
        double w = endpoint.width(), h = endpoint.height();
        // A one-sided endpoint sits on a surface. Clip to its whole rectangle rather than the mask's shape, with some
        // slack, so a horse's head through the narrow top of an oval comes out whole; but not at the bare plane,
        // which would also pull through whatever presses into the wall beside the opening.
        if (reverse.sidedness() == com.skyeshade.skyesight.api.PortalSidedness.FRONT_ONLY) {
            regions.add(opening(endpoint, side, camera, pose, -w / 2 - FRONT_ONLY_SLACK, w / 2 + FRONT_ONLY_SLACK,
                    -h / 2 - FRONT_ONLY_SLACK, h / 2 + FRONT_ONLY_SLACK));
            return regions;
        }
        for (var rect : shape.rectangles())
            regions.add(opening(endpoint, side, camera, pose,
                    -w / 2 + rect.left() * w, -w / 2 + rect.right() * w,
                    h / 2 - rect.bottom() * h, h / 2 - rect.top() * h));
        return regions;
    }

    /** Entity feature bounds expressed in the local frame of one endpoint. */
    private static AABB localBounds(Entity e, float tick, PortalEndpoint endpoint) {
        return map(featureBounds(e, tick), v -> PortalTraversalMath.local(endpoint, v));
    }

    /** Bounds of the eight corners of {@code box} after {@code transform}. */
    static AABB map(AABB box, java.util.function.Function<Vec3, Vec3> transform) {
        double minX = Double.POSITIVE_INFINITY, minY = minX, minZ = minX, maxX = -minX, maxY = -minX, maxZ = -minX;
        for (double x : new double[]{box.minX, box.maxX})
            for (double y : new double[]{box.minY, box.maxY})
                for (double z : new double[]{box.minZ, box.maxZ}) {
                    Vec3 p = transform.apply(new Vec3(x, y, z));
                    minX = java.lang.Math.min(minX, p.x); minY = java.lang.Math.min(minY, p.y); minZ = java.lang.Math.min(minZ, p.z);
                    maxX = java.lang.Math.max(maxX, p.x); maxY = java.lang.Math.max(maxY, p.y); maxZ = java.lang.Math.max(maxZ, p.z);
                }
        return new AABB(minX, minY, minZ, maxX, maxY, maxZ);
    }

    /** The direction pointing back into the world being rendered, i.e. the one entities poke into. */
    private static PortalSpliceLink forwardLink(PortalSpliceLink reverse) {
        for (var link : PortalSpliceLinks.entering(reverse.target().dimension()))
            if (link.id().equals(reverse.pairedId())) return link;
        return null;
    }

    private static boolean loaded(ClientLevel level, Vec3 from, Vec3 to) {
        int minX = Mth.floor(java.lang.Math.min(from.x, to.x)) >> 4, maxX = Mth.floor(java.lang.Math.max(from.x, to.x)) >> 4;
        int minZ = Mth.floor(java.lang.Math.min(from.z, to.z)) >> 4, maxZ = Mth.floor(java.lang.Math.max(from.z, to.z)) >> 4;
        for (int x = minX; x <= maxX; x++)
            for (int z = minZ; z <= maxZ; z++) {
                var chunk = level.getChunkSource().getChunk(x, z, false);
                if (chunk == null || chunk instanceof EmptyLevelChunk) return false;
            }
        return true;
    }

    /**
     * Finite portals are bounded by distance to the aperture itself. A region plane is unbounded along
     * U/V, so only perpendicular distance can bound the work; the reach is the same either way.
     */
    private static boolean withinSpliceReach(PortalSpliceLink link, Vec3 camera) {
        if (link.region() != null)
            return java.lang.Math.abs(PortalTraversalMath.local(link.source(), camera).z) <= SPLICE_REACH;
        return camera.distanceToSqr(link.source().center()) <= SPLICE_REACH * SPLICE_REACH;
    }

    @SubscribeEvent
    public static void afterEntities(RenderLevelStageEvent event) {
        var mc = Minecraft.getInstance();
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_ENTITIES || !PortalSpliceLinks.any()
                || mc.level == null || event.getPoseStack() == null)
            return;
        projections(mc.level, event.getCamera(), event.getPoseStack(), event.getPartialTick().getGameTimeDeltaPartialTick(false));
    }

    /**
     * Called inside the existing secondary stencil, and after physical destination entities.
     */
    public static void projections(ClientLevel destination, Camera camera, PoseStack pose, float tick) {
        projections(destination, camera, pose, tick, null);
    }

    public static void projections(ClientLevel destination, Camera camera, PoseStack pose, float tick, ResourceLocation viewId) {
        if (drawing || !PortalSpliceLinks.any()) return;
        var mc = Minecraft.getInstance();
        var dispatcher = mc.getEntityRenderDispatcher();
        var buffer = mc.renderBuffers().bufferSource();
        Set<UUID> rendered = new HashSet<>();
        for (var reverse : PortalSpliceLinks.exits(destination.dimension())) {
            if (!withinSpliceReach(reverse, camera.getPosition())) continue;
            var candidates = new LinkedHashMap<UUID, Entity>();
            var world = SkyesightVisualWorldManager.get(reverse.id());
            if (world != null && world.environmentReady()) for (var snapshot : world.entityStore().entities()) {
                var e = snapshot.entity();
                if (e != null && mc.player != null && e.getUUID().equals(mc.player.getUUID())) continue;
                snapshot.applyInterpolated();
                if (e != null) candidates.put(e.getUUID(), e);
            }
            if (mc.player != null && mc.player.level() instanceof ClientLevel physical && physical.dimension().equals(reverse.target().dimension())
                    && loaded(physical, reverse.target().center().add(-2, -2, -2), reverse.target().center().add(2, 2, 2))) {
                // A loaded native source owns entity lifecycle, including absence after removal.
                candidates.clear();
                for (Entity e : physical.entitiesForRendering()) candidates.put(e.getUUID(), e);
            }
            if (mc.player != null) {
                candidates.remove(mc.player.getUUID());
                if (mc.player.level().dimension().equals(reverse.target().dimension())) candidates.put(mc.player.getUUID(), mc.player);
            }
            // Recover the actual source direction, including its independently defined aperture.
            var forward = forwardLink(reverse);
            if (forward == null) continue;
            for (Entity entity : candidates.values()) {
                if (entity.isRemoved() || rendered.contains(entity.getUUID())) continue;
                // In first person the player's own projected body only ever shows up as stray pieces around the
                // camera (a head, an arm, the held item), so it isn't drawn; third person and nested views still
                // show it, like any other entity.
                if (entity == mc.player && mc.options.getCameraType().isFirstPerson()
                        && !PortalEntityRenderContextScope.nestedObserver()) continue;
                var split = intersection(entity, tick, forward);
                if (split == null) continue;
                Vec3 target = PortalTraversalMath.position(forward.source(), forward.target(), split.position);
                var rotation = PortalTraversalMath.rotation(forward.source().rotation(), forward.target().rotation());
                // The clip planes live on the endpoint in the world being drawn, so the entity bounds must
                // be carried through the portal transform before being expressed locally there.
                var regions = aperturePlanes(reverse, split.side, camera.getPosition(), pose,
                        map(featureBounds(entity, tick),
                                v -> PortalTraversalMath.local(reverse.source(),
                                        PortalTraversalMath.position(forward.source(), forward.target(), v))));
                // Only actual geometry inside the aperture survives; feature bounds are broad-phase only.
                var accessor = (EntityRenderDispatcherAccessor) dispatcher;
                boolean shadow = accessor.skyesight$getShouldRenderShadow();
                var orientation = new Quaternionf(accessor.skyesight$getCameraOrientation());
                pose.pushPose();
                PortalEntityRenderContextScope.register(entity, false, -1);
                drawing = true;
                dispatcher.setRenderShadow(false);
                dispatcher.overrideCameraOrientation(new Quaternionf(rotation).conjugate().mul(orientation));
                try (var clipped = EntityClipContext.regions(buffer, regions, true)) {
                    Vec3 relative = target.subtract(camera.getPosition());
                    pose.translate(relative.x, relative.y, relative.z);
                    pose.mulPose(rotation);
                    // An entity that hasn't fully crossed has its origin mapped behind the exit, which for a portal
                    // on a wall is inside the wall (light 0). Light the projected part from just in front of the exit.
                    Vec3 lit = target;
                    double depth = PortalTraversalMath.local(forward.target(), target).z;
                    if (depth < 0.5) lit = target.add(PortalTraversalMath.normal(forward.target()).scale(0.5 - depth));
                    int light = LevelRenderer.getLightColor(destination, BlockPos.containing(lit));
                    dispatcher.render(entity, 0, 0, 0, Mth.lerp(tick, entity.yRotO, entity.getYRot()), tick, pose, clipped.buffers(), light);
                } finally {
                    dispatcher.setRenderShadow(shadow);
                    dispatcher.overrideCameraOrientation(orientation);
                    drawing = false;
                    pose.popPose();
                }
                rendered.add(entity.getUUID());
            }
        }
        buffer.endBatch();
    }
}

