package com.skyeshade.skyesight.client.transition;

import com.skyeshade.skyesight.api.*;
import com.skyeshade.skyesight.api.client.*;
import com.skyeshade.skyesight.client.portal.PortalDirectStencilRenderer;
import com.skyeshade.skyesight.client.portal.PortalInteractionClient;
import com.skyeshade.skyesight.client.render.entity.PortalEntitySplicing;
import com.skyeshade.skyesight.client.render.PlayerPerspectiveViews;
import com.skyeshade.skyesight.client.render.RecursivePortalRenderer;
import com.skyeshade.skyesight.mixin.common.LivingEntityAnimationAccessor;
import com.skyeshade.skyesight.network.SkyesightTraversalPayload;
import com.skyeshade.skyesight.portal.PortalCollisions;
import com.skyeshade.skyesight.portal.PortalCrossingState;
import com.skyeshade.skyesight.portal.PortalTraversalMath;
import com.skyeshade.skyesight.Skyesight;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.Util;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;

import java.util.*;
import java.util.ArrayList;
import java.util.List;

@EventBusSubscriber(modid = Skyesight.MODID, value = Dist.CLIENT)
public final class TraversalPortalClient {
    private static final Map<UUID, Long> REVISIONS = new HashMap<>();
    private static final Map<UUID, PortalPairSettings> DEFINITIONS = new HashMap<>();
    private static boolean gameplay(UUID id) { var s=DEFINITIONS.get(id); return s != null && s.behavior()==PortalBehavior.TRAVERSABLE; }
    private static SkyesightTransition prepared;
    private static String selected;
    private static long lastSequence;
    private record Motion(ResourceKey<Level> dimension,
                          Vec3 position, Vec3 velocity,
                          long deadline, Object connection, boolean onGround, float fallDistance,
                          Pose pose, float headYaw, float bodyYaw,
                          float walkDist, float walkDistO, float bob, float oBob, boolean sprinting,
                          Vec3 previousOffset, Vec3 oldOffset,
                          float previousYaw, float previousPitch, FirstPersonState firstPerson) {}
    private record FirstPersonState(float xBob, float xBobO, float yBob, float yBobO,
                                    int attackTicks, float attack, float oldAttack, int swingTime,
                                    boolean swinging, InteractionHand hand) {
        static FirstPersonState capture(RegisteredPortalView portal, LocalPlayer player) {
            return new FirstPersonState(player.xBob, player.xBobO, transformedYaw(portal, player.yBob),
                    transformedYaw(portal, player.yBobO),
                    ((LivingEntityAnimationAccessor) player).skyesight$getAttackStrengthTicker(),
                    player.attackAnim, player.oAttackAnim, player.swingTime, player.swinging, player.swingingArm);
        }
        void restore(LocalPlayer player) {
            player.xBob = xBob; player.xBobO = xBobO;
            player.yBob = player.getYRot() + Mth.wrapDegrees(yBob - player.getYRot());
            player.yBobO = player.yBob + Mth.wrapDegrees(yBobO - player.yBob);
            ((LivingEntityAnimationAccessor) player).skyesight$setAttackStrengthTicker(attackTicks);
            player.attackAnim = attack; player.oAttackAnim = oldAttack; player.swingTime = swingTime;
            player.swinging = swinging; player.swingingArm = hand;
        }
    }
    private static Motion motion;
    private static PortalCrossingState eyeSide = new PortalCrossingState();
    private static double predictedSourceSide;
    private static String guardedPortal;
    private static PortalEndpoint guardedExit;
    private static boolean awaitingArrivalEye;
    private static int arrivalSide;
    private static long arrivalDeadline;
    private TraversalPortalClient() {}
    public static PortalSidedness sides(RegisteredPortalView portal) {
        var regionSides = com.skyeshade.skyesight.client.portal.PortalRegionClient.sides(portal.id());
        if (regionSides != null) return regionSides;
        for (var entry : DEFINITIONS.entrySet()) {
            for (boolean fromA : new boolean[]{true, false})
                if (portal.id().toString().equals(SkyesightTraversalPayload.portalId(entry.getKey(), fromA)))
                    return entry.getValue().sides(fromA);
        }
        return portal.renderBackface() ? PortalSidedness.BOTH : PortalSidedness.FRONT_ONLY;
    }
    /** Server-defined traversal links only; render-only camera/portal registrations confer no gameplay authority. */
    public static List<SkyesightPortalRaycast.Link> interactionLinks(ResourceKey<Level> dimension) {
        return links(dimension, false);
    }
    /** Exit-only endpoint geometry is still needed to render the other endpoint's projected half. */
    public static List<SkyesightPortalRaycast.Link> splicingLinks(ResourceKey<Level> dimension) {
        return links(dimension, true);
    }
    private static List<SkyesightPortalRaycast.Link> links(ResourceKey<Level> dimension, boolean includeExits) {
        var result = new ArrayList<SkyesightPortalRaycast.Link>();
        REVISIONS.forEach((owner, revision) -> {
            if (!gameplay(owner)) return;
            for (boolean fromA : new boolean[]{true, false}) {
                if (!includeExits && !DEFINITIONS.get(owner).directionality().allows(fromA)) continue;
                var portal = SkyesightPortalApi.getPortal(SkyesightTraversalPayload.portalId(owner, fromA));
                if (portal != null && (portal.active() || includeExits) && portal.source().dimension().equals(dimension))
                    result.add(new SkyesightPortalRaycast.Link(portal.id(), revision, portal.source(), portal.target(), portal.renderBackface(), (fromA ? DEFINITIONS.get(owner).apertureA() : DEFINITIONS.get(owner).apertureB()).bind(portal.source()), DEFINITIONS.get(owner).sides(fromA)));
            }
        });
        result.addAll(com.skyeshade.skyesight.client.portal.PortalRegionClient.links(dimension)); return List.copyOf(result);
    }
    public static void installCollisionAccess() {
        PortalCollisions.clientAccess(new PortalCollisions.ClientAccess() {
            public Iterable<SkyesightPortalRaycast.Link> links(Level source) { return interactionLinks(source.dimension()); }
            public Level destination(SkyesightPortalRaycast.Link link) { return PortalInteractionClient.destination(link); }
            public Level physical() { return Minecraft.getInstance().level; }
            public boolean loaded(Level level,AABB box) {
                return level instanceof ClientLevel client && PortalInteractionClient.loaded(client,
                        new Vec3(box.minX,box.minY,box.minZ),new Vec3(box.maxX,box.maxY,box.maxZ));
            }
        });
    }
    /** A texture aperture draws through its texture when this client has it, and through its grid otherwise. */
    private static PortalStencilMask stencil(PortalAperture aperture) {
        if (aperture.texture() != null) {
            var mask = PortalStencilMask.alphaBinary(SkyesightApertureTextures.resolve(aperture.texture()));
            if (com.skyeshade.skyesight.client.portal.PortalStencilMaskCache.get(mask) != null) return mask;
        }
        return PortalStencilMask.aperture(aperture);
    }
    public static void receive(SkyesightTraversalPayload message) { installCollisionAccess(); UUID owner = message.owner();
        String a = SkyesightTraversalPayload.portalId(owner, true), b = SkyesightTraversalPayload.portalId(owner, false);
        if (message.action() == SkyesightTraversalPayload.DEFINE) {
            if (message.revision() <= REVISIONS.getOrDefault(owner, -1L)) return;
            // A prepared frame captures endpoint transforms. Never carry it across a definition revision.
            if (a.equals(selected) || b.equals(selected)) cancel();
            if (a.equals(guardedPortal) || b.equals(guardedPortal)) {
                guardedPortal = null; guardedExit = null; awaitingArrivalEye = false;
            }
            TraversalPortalStandby.remove(a); TraversalPortalStandby.remove(b);
            var settings = message.settings();
            DEFINITIONS.put(owner,settings);
            SkyesightPortalApi.registerPortalPair(a, message.a(), b, message.b(),
                    settings.renderA().withStencilMask(stencil(settings.apertureA())),
                    settings.renderB().withStencilMask(stencil(settings.apertureB())),
                    true,settings.directionality().allows(false),settings.sourceTag(),true,settings.renderBackface());
            PlayerPerspectiveViews.remove(a);
            PlayerPerspectiveViews.remove(b);
            if (gameplay(owner)) {
                PlayerPerspectiveViews.register(a);
                PlayerPerspectiveViews.register(b);
            }
            REVISIONS.put(owner, message.revision());
        } else if (message.action() == SkyesightTraversalPayload.REMOVE) {
            if (message.revision() < REVISIONS.getOrDefault(owner, -1L)) return;
            // Keep a tombstone even if REMOVE precedes DEFINE. An old definition cannot revive it.
            REVISIONS.put(owner, message.revision());
            DEFINITIONS.remove(owner);
            TraversalPortalStandby.remove(a); TraversalPortalStandby.remove(b);
            SkyesightPortalApi.removePortalPair(a, b);
            PlayerPerspectiveViews.remove(a);
            PlayerPerspectiveViews.remove(b);
            if (a.equals(selected) || b.equals(selected)) cancel();
            if (a.equals(guardedPortal) || b.equals(guardedPortal)) {
                guardedPortal = null; guardedExit = null; awaitingArrivalEye = false; motion = null;
            }
        } else if (Objects.equals(REVISIONS.get(owner), message.revision()) && DEFINITIONS.containsKey(owner)) {
            if (message.action() == SkyesightTraversalPayload.BEGIN && message.sequence() > lastSequence) {
                lastSequence = message.sequence();
                beginTraversal(message.fromA() ? a : b, message.fromA() ? b : a, message.destinationFeet(), message.sequence());
            }
        }
    }
    /** Shared ordered handoff for finite portals and region views. */
    /**
     * Dev-tooling view of the crossing preparation that has not yet become the active presentation.
     * A reverse crossing is only smooth if a transition is already prepared for it, and that state lives
     * here rather than in SecondaryTransition, which only knows about the presentation it owns.
     */
    public static String preparedView() { return selected; }

    public static String preparedStatus() {
        return prepared == null ? null : prepared.status().name();
    }

    /** The direction currently suppressed as the exit of the crossing just made. */
    public static String guardedView() { return guardedPortal; }

    public static boolean awaitingArrivalEye() { return awaitingArrivalEye; }

    public static void beginTraversal(String source, String reverse, Vec3 destinationFeet, long token) {

        var mc = Minecraft.getInstance();
        var portal = SkyesightPortalApi.getPortal(source);
        if (portal != null && mc.player != null && mc.level != null
                && portal.source().dimension().equals(mc.level.dimension())) {
            guardedPortal = reverse;
            guardedExit = portal.target();
            var region=com.skyeshade.skyesight.client.portal.PortalRegionClient.definition(portal.id());
            var arrivalReference=region!=null && Math.abs(region.source().normal().y)>1-1e-6
                    ? destinationFeet.add(0,mc.player.getEyeHeight(),0) : destinationFeet;
            arrivalSide = PortalTraversalMath.local(guardedExit, arrivalReference).z >= 0 ? 1 : -1;
            awaitingArrivalEye = true;
            arrivalDeadline = Util.getMillis() + 2000;
            // Vanilla absolute position packets zero velocity. Preserve the actual local
            // motion (server player deltaMovement omits walking) across this ordered teleport.
            motion = new Motion(portal.target().dimension(), destinationFeet,
                    PortalTraversalMath.rotate(mc.player.getDeltaMovement(), PortalTraversalMath.rotation(
                            portal.source().rotation(), portal.target().rotation())),
                    Util.getMillis() + 2000, mc.getConnection(), mc.player.onGround(), mc.player.fallDistance,
                    mc.player.getPose(), transformedYaw(portal, mc.player.getYHeadRot()), transformedYaw(portal, mc.player.yBodyRot),
                    mc.player.walkDist, mc.player.walkDistO, mc.player.bob, mc.player.oBob, mc.player.isSprinting(),
                    PortalTraversalMath.rotate(new Vec3(mc.player.xo, mc.player.yo, mc.player.zo).subtract(mc.player.position()),
                            PortalTraversalMath.rotation(portal.source().rotation(), portal.target().rotation())),
                    PortalTraversalMath.rotate(new Vec3(mc.player.xOld, mc.player.yOld, mc.player.zOld).subtract(mc.player.position()),
                            PortalTraversalMath.rotation(portal.source().rotation(), portal.target().rotation())),
                    transformedYaw(portal, mc.player.yRotO), mc.player.xRotO, FirstPersonState.capture(portal, mc.player));
            if (Boolean.getBoolean("skyesight.debugTraversal")) Skyesight.LOGGER.info(
                    "[TraversalMotion] sourceFeet={} sourceEye={} predictedFeet={} requestedFeet={} velocity={} previousOffset={} ground={} fall={} pose={}",
                    mc.player.position(), mc.player.getEyePosition(), PortalTraversalMath.position(portal.source(), portal.target(), mc.player.position()),
                    destinationFeet, motion.velocity, motion.previousOffset, motion.onGround, motion.fallDistance, motion.pose);
        }
        if (portal != null && (!source.equals(selected) || prepared == null)) {
            if (SecondaryTransition.canPrepareSuccessor()) { prepared = null; selected = null; }
            else cancel();
            selected = source;
            prepared = SkyesightTransitionApi.preparePortalTransition(ResourceLocation.parse(source));
        }
        // A fast reverse packet can beat the next render/tick preparation. Bootstrap
        // from its already-hot scene before processing the following vanilla teleport.
        if (portal != null && prepared != null && prepared.status() == SkyesightTransition.Status.PREPARING)
            PortalDirectStencilRenderer.warmStandby(portal);
        boolean began = source.equals(selected) && prepared != null && prepared.beginLive();
        if (!began) cancel();
        if (Boolean.getBoolean("skyesight.debugTraversal")) Skyesight.LOGGER.info(
                "[Traversal] token={} source={} prepared={}", token, source, began);
    }
    public static void authoritativePosition() {
        var pending = motion; motion = null;
        var mc = Minecraft.getInstance();
        if (pending != null && mc.player != null && mc.level != null && mc.getConnection() == pending.connection
                && Util.getMillis() <= pending.deadline && mc.level.dimension().equals(pending.dimension)
                && mc.player.position().distanceToSqr(pending.position) < .01) {
            mc.player.setDeltaMovement(pending.velocity);
            // Respawn creates a new LocalPlayer with zero attack/equip and arm-bob phase.
            // Its zero cooldown lowers even an empty hand through ItemInHandRenderer.tick().
            pending.firstPerson.restore(mc.player);
            mc.player.setPose(pending.pose);
            var collision = SecondaryTransition.collisionView(mc.level, mc.player);
            boolean supported = pending.onGround && pending.velocity.y <= 0
                    && collision.noCollision(mc.player, mc.player.getBoundingBox())
                    && !collision.noCollision(mc.player,
                            mc.player.getBoundingBox().move(0, -1e-5, 0));
            mc.player.setOnGround(supported);
            mc.player.verticalCollision = mc.player.verticalCollisionBelow = supported;
            mc.player.fallDistance = supported ? 0 : pending.fallDistance;
            mc.player.setYHeadRot(pending.headYaw); mc.player.yHeadRotO = pending.headYaw;
            mc.player.yBodyRot = mc.player.yBodyRotO = pending.bodyYaw;
            mc.player.walkDist = pending.walkDist; mc.player.walkDistO = pending.walkDistO;
            mc.player.bob = pending.bob; mc.player.oBob = pending.oBob;
            mc.player.setSprinting(pending.sprinting);
            // Absolute teleport packets collapse both interpolation endpoints. Preserve the old
            // render interval relative to the authoritative current position, never move that position.
            var previous = mc.player.position().add(pending.previousOffset);
            var old = mc.player.position().add(pending.oldOffset);
            mc.player.xo = previous.x; mc.player.yo = previous.y; mc.player.zo = previous.z;
            mc.player.xOld = old.x; mc.player.yOld = old.y; mc.player.zOld = old.z;
            mc.player.yRotO = mc.player.getYRot() + Mth.wrapDegrees(pending.previousYaw - mc.player.getYRot());
            mc.player.xRotO = pending.previousPitch;
            if (Boolean.getBoolean("skyesight.debugTraversal")) Skyesight.LOGGER.info(
                    "[Traversal] restored local momentum={} feet={} requestedDelta={} ground={} fall={} receivedCollisionChunk={}",
                    pending.velocity, mc.player.position(), mc.player.position().subtract(pending.position), supported, mc.player.fallDistance,
                    SecondaryCollisionView.received(mc.level, mc.player.chunkPosition().x, mc.player.chunkPosition().z) != null);
        }
    }
    private static float transformedYaw(RegisteredPortalView portal, float yaw) {
        return PortalTraversalMath.yaw(PortalTraversalMath.rotate(Vec3.directionFromRotation(0, yaw),
                PortalTraversalMath.rotation(portal.source().rotation(), portal.target().rotation())));
    }
    @SubscribeEvent public static void tick(ClientTickEvent.Post event) {
        SecondaryTransition.tickRetained();
        var mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null || mc.isPaused()) return;
        for (UUID owner : REVISIONS.keySet()) {
            if (!gameplay(owner)) continue;
            String a = SkyesightTraversalPayload.portalId(owner, true), b = SkyesightTraversalPayload.portalId(owner, false);
            for (String id : new String[]{a, b}) {
                var portal = SkyesightPortalApi.getPortal(id);
                if (portal != null && portal.active() && portal.source().dimension().equals(mc.level.dimension())
                        && mc.player.position().distanceToSqr(portal.source().center()) < 256)
                    TraversalPortalStandby.touch(a, b);
            }
        }
        TraversalPortalStandby.tick();
        prepareNearest(mc);
    }
    private static void prepareNearest(Minecraft mc) {
        if (guardedExit != null && guardedExit.dimension().equals(mc.level.dimension())
                && !awaitingArrivalEye && (com.skyeshade.skyesight.client.portal.PortalRegionClient.definition(ResourceLocation.parse(guardedPortal))!=null
                ? (Math.abs(PortalTraversalMath.normal(guardedExit).y)>1-1e-6
                    ? Math.abs(PortalTraversalMath.local(guardedExit,mc.player.getEyePosition()).z)>PortalCrossingState.EXIT_PLANE
                    : PortalTraversalMath.clearedExit(guardedExit,mc.player.getBoundingBox()))
                : PortalTraversalMath.clearedExit(guardedExit, mc.player.position(), mc.player.getBbWidth()))) {
            guardedPortal = null; guardedExit = null;
        }
        if (prepared != null && (prepared.status() == SkyesightTransition.Status.PRESENTING || prepared.status() == SkyesightTransition.Status.PREDICTING)) {
            if (!SecondaryTransition.canPrepareSuccessor()) return;
            // Keep the current live presentation until a separately warmed reverse view begins.
            prepared = null; selected = null;
            eyeSide = new PortalCrossingState();
        }
        String nearest = null; double distance = 36;
        for (UUID owner : REVISIONS.keySet()) for (boolean a : new boolean[]{true, false}) {
            if (!gameplay(owner)) continue;
            String id = SkyesightTraversalPayload.portalId(owner, a);
            var portal = SkyesightPortalApi.getPortal(id);
            if (portal == null || !portal.active() || !portal.source().dimension().equals(mc.level.dimension())) continue;
            var local = PortalTraversalMath.local(portal.source(), mc.player.position());
            double d = mc.player.position().distanceToSqr(portal.source().center());
            if (d < distance && Math.abs(local.x) < 2 && Math.abs(local.y) < 3) { distance = d; nearest = id; }
        }
        for(var portal:com.skyeshade.skyesight.client.portal.PortalRegionClient.traversableViews()) {
            if(!portal.source().dimension().equals(mc.level.dimension())) continue;
            var region=com.skyeshade.skyesight.client.portal.PortalRegionClient.definition(portal.id());
            double d=Math.abs(region.source().local(mc.player.getEyePosition()).z);
            double approach=Math.min(region.activationDistance(),Math.max(12,mc.player.getDeltaMovement().length()*20));
            if(d<approach && region.containsWorld(mc.player.getEyePosition()) && !portal.id().toString().equals(guardedPortal)) {
                com.skyeshade.skyesight.client.portal.CrossDimPortalViewUpdater.requestInitialTerrainWarmup(mc,mc.gameRenderer.getMainCamera(),portal);
                if(nearest==null || d*d<distance) { nearest=portal.id().toString();distance=d*d; }
            }
        }
        if (!Objects.equals(selected, nearest)) {
            cancel();
            if (nearest != null) {
                selected = nearest; prepared = SkyesightTransitionApi.preparePortalTransition(ResourceLocation.parse(nearest));
                if (selected.equals(guardedPortal)) eyeSide.arrive(SkyesightPortalApi.getPortal(selected).source(), mc.player.position());
            }
        } else if (nearest != null && prepared != null && prepared.status() != SkyesightTransition.Status.READY
                && prepared.status() != SkyesightTransition.Status.PREPARING) {
            cancel(); // Reprepare on the following tick after a completed/fallback handoff.
        }
    }
    /** Render-frame eye sampling, independent of server feet-crossing authority. */
    public static void beforePresentation() {
        var mc = Minecraft.getInstance();
        if(mc.player!=null && mc.level!=null) com.skyeshade.skyesight.client.portal.PortalRegionClient.update();
        if (mc.player != null && mc.level != null) prepareNearest(mc);
        TraversalPortalStandby.warmFrame();
        if (selected != null && prepared != null && prepared.status() == SkyesightTransition.Status.PREPARING
                && com.skyeshade.skyesight.client.portal.PortalRegionClient.definition(ResourceLocation.parse(selected)) != null) {
            var portal = SkyesightPortalApi.getPortal(selected);
            if (portal != null) PortalDirectStencilRenderer.warmStandby(portal);
        }
    }
    /** Resolve against the Camera actually passed to LevelRenderer, before any primary world draw. */
    public static void beforeWorld(Camera camera) {
        var mc = Minecraft.getInstance();
        if (awaitingArrivalEye && (Util.getMillis() > arrivalDeadline || guardedExit == null))
            awaitingArrivalEye = false;
        if (awaitingArrivalEye && motion == null && mc.level != null && guardedExit.dimension().equals(mc.level.dimension())
                && PortalTraversalMath.local(guardedExit, camera.getPosition()).z * arrivalSide >= 0) {
            awaitingArrivalEye = false;
            if (Objects.equals(selected, guardedPortal) && mc.player != null)
                eyeSide.arrive(guardedExit, com.skyeshade.skyesight.client.portal.PortalRegionClient.definition(ResourceLocation.parse(guardedPortal))!=null
                        ? camera.getPosition() : camera.getPosition().subtract(0, mc.player.getEyeHeight(), 0));
        }
        if (prepared == null || selected == null || mc.player == null || mc.level == null
                || !mc.options.getCameraType().isFirstPerson()) return;
        if (awaitingArrivalEye && selected.equals(guardedPortal)) return;
        var portal = SkyesightPortalApi.getPortal(selected);
        if (portal == null || !portal.active() || !portal.source().dimension().equals(mc.level.dimension())) return;
        var eye = camera.getPosition();
        double distance = PortalTraversalMath.local(portal.source(), eye).z;
        int stableSide = eyeSide.stableSide();
                var gameplayLink = interactionLinks(mc.level.dimension()).stream().filter(l -> l.id().equals(portal.id())).findFirst().orElse(null);
        var region=com.skyeshade.skyesight.client.portal.PortalRegionClient.definition(portal.id());
        if(gameplayLink == null && region==null) return;
        var confirmed = region!=null ? eyeSide.update(portal.source(),eye,region::containsWorld)
                : eyeSide.update(portal.source(), eye.subtract(0, mc.player.getEyeHeight(), 0),
                point -> ((PortalAperture.Bound)gameplayLink.aperture()).shape().fitsPlayer(portal.source(),point,mc.player.getBbWidth(),mc.player.getBbHeight()));
        if (stableSide == 0 && (confirmed != null || eyeSide.hasPendingCrossing()))
            stableSide = confirmed != null ? -eyeSide.stableSide() : eyeSide.stableSide();
        if (!(region!=null?region.sidedness():gameplayLink.sidedness()).allows(stableSide)) return;
        if (prepared.status() == SkyesightTransition.Status.PREDICTING) {
            // Render interpolation can briefly revisit the source side after correction.
            // Roll back only a meaningful retreat of the actual local body, not eye jitter.
            double bodyDistance = PortalTraversalMath.local(portal.source(), region!=null && Math.abs(region.source().normal().y)>1-1e-6
                    ? mc.player.getEyePosition() : mc.player.position()).z;
            if (bodyDistance * predictedSourceSide > .1) cancel();
            return;
        }
        if (prepared.status() == SkyesightTransition.Status.READY && stableSide != 0) {
            if (confirmed != null || eyeSide.hasPendingCrossing() && distance * stableSide <= 0) {
                predictedSourceSide = stableSide;
                boolean predicted = prepared.predictCrossing();
                if (Boolean.getBoolean("skyesight.debugTraversal")) Skyesight.LOGGER.info(
                        "[LiveTransition] eyeCross time={} signedDistance={} predicted={}", Util.getMillis(), distance, predicted);
            }
        }
        // Keep the last unambiguous side across the on-plane tolerance band.
    }
    /** Identifies first-person entry context; only that portal's transformed duplicate may be hidden. */
    public static boolean suppressEntrySelf(ResourceLocation id) {
        var mc = Minecraft.getInstance();
        if (id == null || mc.player == null || !mc.options.getCameraType().isFirstPerson()) return false;
        // A region is crossed eye-first, so the body is still behind the seam when the level swaps, and
        // the direction it is then seen through is the guarded exit, not the selected candidate. Without
        // this the player looks down into their own torso until the return direction is selected again.
        boolean region = com.skyeshade.skyesight.client.portal.PortalRegionClient.definition(id) != null;
        if (!id.toString().equals(selected) && !region) return false;
        var status = prepared == null ? SkyesightTransition.Status.PREPARING : prepared.status();
        if (id.toString().equals(selected)
                && (status == SkyesightTransition.Status.PREDICTING || status == SkyesightTransition.Status.PRESENTING)) return true;
        var portal = SkyesightPortalApi.getPortal(id.toString());
        if (portal == null || !portal.active() || !portal.source().dimension().equals(mc.player.level().dimension())) return false;
        var link = interactionLinks(portal.source().dimension()).stream().filter(l -> l.id().equals(id)).findFirst().orElse(null);
        // Use exactly the existing render-feature intersection, not an eye-distance gate.
        // A selected candidate with no potentially spliced geometry is merely nearby.
        return link != null && PortalEntitySplicing.intersection(
                mc.player, mc.getTimer().getGameTimeDeltaPartialTick(false), link) != null;
    }

    /** A preserved pre-arrival interpolation sample is not a fresh reverse crossing. */
    public static boolean suppressArrivalPortal(ResourceLocation id) {
        var mc = Minecraft.getInstance();
        return awaitingArrivalEye && guardedExit != null && mc.level != null
                && guardedExit.dimension().equals(mc.level.dimension()) && id.toString().equals(guardedPortal);
    }
    private static void cancel() {
        eyeSide = new PortalCrossingState();
        if (prepared != null) prepared.close(); prepared = null; selected = null;
    }
    public static boolean retains(ResourceLocation id) {
        return SecondaryTransition.retainsView(id) || id.toString().equals(selected) && prepared!=null
                && (prepared.status()==SkyesightTransition.Status.PRESENTING || prepared.status()==SkyesightTransition.Status.PREDICTING
                || prepared.status()==SkyesightTransition.Status.READY || prepared.status()==SkyesightTransition.Status.PREPARING);
    }
    @SubscribeEvent public static void logout(ClientPlayerNetworkEvent.LoggingOut event) {
        RecursivePortalRenderer.close();
        SecondaryTransition.closeAll();
        TraversalPortalStandby.clear();
        cancel(); motion = null; guardedPortal = null; guardedExit = null;
        awaitingArrivalEye = false;
        for(UUID id : REVISIONS.keySet()) SkyesightPortalApi.removePortalPair(SkyesightTraversalPayload.portalId(id,true),SkyesightTraversalPayload.portalId(id,false));
        DEFINITIONS.clear(); REVISIONS.clear(); lastSequence = 0;
        PlayerPerspectiveViews.clear();
    }
}
