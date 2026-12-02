package com.skyeshade.skyesight.client.render.entity;

import com.mojang.blaze3d.vertex.PoseStack;
import com.skyeshade.skyesight.client.render.slice.EntityClipContext;
import com.skyeshade.skyesight.api.*;
import com.skyeshade.skyesight.client.portal.PortalInteractionClient;
import com.skyeshade.skyesight.client.transition.TraversalPortalClient;
import com.skyeshade.skyesight.client.world.SkyesightVisualWorldManager;
import com.skyeshade.skyesight.mixin.client.EntityRenderDispatcherAccessor;
import com.skyeshade.skyesight.network.SkyesightTraversalPayload;
import com.skyeshade.skyesight.portal.*;
import com.skyeshade.skyesight.Skyesight;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.*;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.joml.*;

import java.util.*;

/**
 * Render-only projection of one authoritative entity. No entity pose or level is mutated.
 */
@EventBusSubscriber(modid = Skyesight.MODID, value = Dist.CLIENT)
public final class PortalEntitySplicing {
    private static final double SPLICE_REACH = 128;
    private static boolean drawing;

    /** Local identity is never rendered from a delayed network sample, including stale old-dimension samples. */
    public static PortalRenderableEntity localPose(PortalRenderableEntity candidate, ResourceKey<Level> dimension) {
        var player = Minecraft.getInstance().player;
        if (player == null || candidate.entity() == null || !candidate.entity().getUUID().equals(player.getUUID())) return candidate;
        if (!player.level().dimension().equals(dimension)) return null;
        return new PortalRenderableEntity(player, dimension, "local-live", null, null, true, false, -1);
    }

    /**
     * Spatial description of a draw. The entity is the live pose source, not a frozen model snapshot.
     */
    public record Split(Entity entity, SkyesightPortalRaycast.Link portal, Vec3 position, int side) {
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

    public static Split intersection(Entity e, float tick, SkyesightPortalRaycast.Link link) {
        if (e.isRemoved() || e.isSpectator() || e.isPassenger() || e.isVehicle()) return null;
        Vec3 p = position(e, tick);
        AABB bounds = featureBounds(e, tick);
        AABB local = PortalCollisionMath.map(bounds, v -> PortalTraversalMath.local(link.source(), v));
        if (local.minZ >= -1e-6 || local.maxZ <= 1e-6 || !overlapsAperture(link, local)) return null;
        // Which side an entity belongs to decides which half stays in this world and which is drawn
        // through the portal. A finite aperture is one an entity stands beside, so its position is a good
        // proxy. A region plane is one an entity stands *on*: feet past the plane, body short of it, which
        // makes the feet the wrong side and hides both halves. The eye is the same choice the region
        // collision path already makes for exactly this reason.
        Vec3 owner = link.aperture() instanceof PortalRegionAperture ? p.add(0, e.getEyeHeight(), 0) : p;
        int side = PortalTraversalMath.local(link.source(), owner).z >= 0 ? 1 : -1;
        if (!link.sidedness().allows(side)) return null;
        return new Split(e, link, p, side);
    }

    static boolean overlapsAperture(SkyesightPortalRaycast.Link link, AABB local) {
        // A region opening is its strip set, not the endpoint rectangle: that endpoint is only a 64x64
        // stand-in centred on the region origin, so the rectangle fallback would both miss entities far
        // along the plane and invent an opening where the shape has none.
        if (link.aperture() instanceof PortalRegionAperture region)
            return !region.definition().shape()
                    .intersecting(local.minX, local.minY, local.maxX, local.maxY).isEmpty();
        var shape = link.aperture() instanceof PortalAperture.Bound b ? b.shape() : PortalAperture.RECTANGLE;
        double w = link.source().width(), h = link.source().height();
        return shape.rectangles().stream().anyMatch(r -> local.maxX > -w / 2 + r.left() * w
                && local.minX < -w / 2 + r.right() * w && local.maxY > h / 2 - r.bottom() * h
                && local.minY < h / 2 - r.top() * h);
    }

    /**
     * Intercepts world draws within bounded feature reach of a gameplay aperture.
     */
    public static boolean source(EntityRenderDispatcher dispatcher, Entity entity, double x, double y, double z,
                                 float yaw, float tick, PoseStack pose, MultiBufferSource output, int light) {
        if (drawing || entity.isRemoved() || dispatcher.camera == null) return false;
        // Inventory/GUI renderers also call the dispatcher. They do not use world-relative coordinates.
        if (position(entity, tick).subtract(dispatcher.camera.getPosition()).distanceToSqr(new Vec3(x, y, z)) > 1e-6)
            return false;
        var renderLevel = ((EntityRenderDispatcherAccessor) dispatcher).skyesight$getLevel();
        if (renderLevel == null) return false;
        for (var link : TraversalPortalClient.interactionLinks(renderLevel.dimension())) {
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
    static List<List<Vector4f>> aperturePlanes(SkyesightPortalRaycast.Link reverse, int side, Vec3 camera,
                                               PoseStack pose, AABB localBounds) {
        var endpoint = reverse.source();
        var regions = new ArrayList<List<Vector4f>>();
        if (reverse.aperture() instanceof PortalRegionAperture region) {
            // Region strips are already expressed in the local U/V of the endpoint, so each strip closes
            // into exactly the same five half-spaces a finite aperture rectangle does. Only the strips this
            // entity can touch are consulted, through the same indexed lookup collision uses, so the cost
            // does not grow with region length.
            if (localBounds == null) return regions;
            for (var strip : region.definition().shape()
                    .intersecting(localBounds.minX, localBounds.minY, localBounds.maxX, localBounds.maxY))
                regions.add(opening(endpoint, side, camera, pose,
                        strip.minU(), strip.maxU(), strip.minV(), strip.maxV()));
            return regions;
        }
        // A one-sided endpoint sits on a surface, with nothing behind it but that surface. The whole part of an entity
        // past the plane goes through then, even where it is wider or taller than the opening (a horse's head
        // through a 1x2 portal), so clip at the plane only: hidden behind the entrance, whole out of the exit.
        if (reverse.sidedness() == com.skyeshade.skyesight.api.PortalSidedness.FRONT_ONLY) {
            regions.add(List.of(plane(endpoint, side, camera, pose.last().pose())));
            return regions;
        }
        var shape = reverse.aperture() instanceof PortalAperture.Bound b ? b.shape() : PortalAperture.RECTANGLE;
        double w = endpoint.width(), h = endpoint.height();
        for (var rect : shape.rectangles())
            regions.add(opening(endpoint, side, camera, pose,
                    -w / 2 + rect.left() * w, -w / 2 + rect.right() * w,
                    h / 2 - rect.bottom() * h, h / 2 - rect.top() * h));
        return regions;
    }

    /** Entity feature bounds expressed in the local frame of one endpoint. */
    private static AABB localBounds(Entity e, float tick, PortalEndpoint endpoint) {
        return PortalCollisionMath.map(featureBounds(e, tick), v -> PortalTraversalMath.local(endpoint, v));
    }

    /**
     * The link pointing back into the world being rendered. A finite pair derives it from the traversal
     * pair id; the two directions of a region are independent views, and every region link already names
     * its opposite view as the id of its target endpoint.
     */
    private static SkyesightPortalRaycast.Link forwardLink(SkyesightPortalRaycast.Link reverse) {
        ResourceLocation id = reverse.aperture() instanceof PortalRegionAperture
                ? ResourceLocation.tryParse(reverse.target().id())
                : SkyesightTraversalPayload.pairedPortalId(reverse.id());
        if (id == null) return null;
        for (var link : TraversalPortalClient.interactionLinks(reverse.target().dimension()))
            if (link.id().equals(id)) return link;
        return null;
    }

    /**
     * Finite portals are bounded by distance to the aperture itself. A region plane is unbounded along
     * U/V, so only perpendicular distance can bound the work; the reach is the same either way.
     */
    private static boolean withinSpliceReach(SkyesightPortalRaycast.Link link, Vec3 camera) {
        if (link.aperture() instanceof PortalRegionAperture)
            return java.lang.Math.abs(PortalTraversalMath.local(link.source(), camera).z) <= SPLICE_REACH;
        return camera.distanceToSqr(link.source().center()) <= SPLICE_REACH * SPLICE_REACH;
    }

    @SubscribeEvent
    public static void afterEntities(RenderLevelStageEvent event) {
        var mc = Minecraft.getInstance();
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_ENTITIES || mc.level == null || event.getPoseStack() == null)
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
        if (drawing) return;
        var mc = Minecraft.getInstance();
        var dispatcher = mc.getEntityRenderDispatcher();
        var buffer = mc.renderBuffers().bufferSource();
        Set<UUID> rendered = new HashSet<>();
        for (var reverse : TraversalPortalClient.splicingLinks(destination.dimension())) {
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
                    && PortalInteractionClient.loaded(physical, reverse.target().center().add(-2, -2, -2), reverse.target().center().add(2, 2, 2))) {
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
                // Suppress only this entry portal's generated duplicate, never native geometry
                // or a duplicate generated by another portal observed through this view.
                if (entity == mc.player && PortalEntityDrawRole.TRANSFORMED.suppressEntrySelf(true,
                        TraversalPortalClient.suppressEntrySelf(viewId), viewId, forward.id(),
                        PortalEntityRenderContextScope.nestedObserver())) continue;
                var split = intersection(entity, tick, forward);
                if (split == null) continue;
                Vec3 target = PortalTraversalMath.position(forward.source(), forward.target(), split.position);
                var rotation = PortalTraversalMath.rotation(forward.source().rotation(), forward.target().rotation());
                // The clip planes live on the endpoint in the world being drawn, so the entity bounds must
                // be carried through the portal transform before being expressed locally there.
                var regions = aperturePlanes(reverse, split.side, camera.getPosition(), pose,
                        PortalCollisionMath.map(
                                PortalCollisionMath.transform(featureBounds(entity, tick), forward.source(), forward.target()),
                                v -> PortalTraversalMath.local(reverse.source(), v)));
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

